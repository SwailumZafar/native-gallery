package com.example.nativegallery.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.AtomicFile
import android.util.Size as AndroidSize
import androidx.exifinterface.media.ExifInterface
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Rect as CvRect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.objdetect.FaceDetectorYN
import org.opencv.objdetect.FaceRecognizerSF
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

data class PersonGroup(val id: String, val thumbnail: Uri, val photos: List<MediaItem>)
internal data class IndexedFace(val key: String, val vector: FloatArray)
internal data class IndexedPhoto(val fingerprint: String, val faces: List<IndexedFace>)
internal data class DetectedFacesForIndexing(
    val privateBoxes: List<NormalizedFaceBox>,
    val peopleFaces: List<IndexedFace>
)

internal fun faceSimilarity(a: FloatArray, b: FloatArray): Float {
    if (a.size != b.size || a.isEmpty()) return -1f
    var aa = 0.0
    var bb = 0.0
    var dot = 0.0
    for (i in a.indices) {
        val av = a[i].toDouble()
        val bv = b[i].toDouble()
        aa += av * av
        bb += bv * bv
        dot += av * bv
    }
    if (aa == 0.0 || bb == 0.0) return -1f
    return (dot / sqrt(aa * bb)).toFloat()
}

internal fun normalizeFaceVector(vector: FloatArray): FloatArray {
    var sumSq = 0.0
    for (v in vector) sumSq += v.toDouble() * v
    val norm = sqrt(sumSq).toFloat()
    if (norm > 0f && norm.isFinite()) {
        val inv = 1f / norm
        return FloatArray(vector.size) { vector[it] * inv }
    }
    return FloatArray(vector.size)
}

internal fun normalizedFaceSimilarity(a: FloatArray, b: FloatArray): Float {
    if (a.size != b.size || a.isEmpty()) return -1f
    var score = 0f
    for (i in a.indices) score += a[i] * b[i]
    return score
}

private class CachedGroupMeta(
    val id: String,
    val coverName: String,
    val photoIds: Array<String>,
    val revisions: Array<String>
)

private class PeopleDirectoryState {
    val mutex = Mutex()
    var initialized: Boolean = false
    val fingerprintsById = HashMap<String, String>()
    val facePhotoIds = HashSet<String>()
    val clusterIndex = FaceClusterIndex()
    val coverQualities = ConcurrentHashMap<String, Float>()
    var lastGroupsJsonSavedAt: Long = 0L

    @Volatile
    var cachedGroupMetas: List<CachedGroupMeta>? = null

    @Volatile
    var diskGroupsLastModified: Long = -1L

    @Volatile
    var diskGroupsLength: Long = -1L

    @Volatile
    var hasInMemoryPendingJson: Boolean = false

    fun reset() {
        initialized = false
        fingerprintsById.clear()
        facePhotoIds.clear()
        clusterIndex.clear()
        coverQualities.clear()
        lastGroupsJsonSavedAt = 0L
        cachedGroupMetas = null
        diskGroupsLastModified = -1L
        diskGroupsLength = -1L
        hasInMemoryPendingJson = false
    }
}

private class FaceDetectionScratch {
    val padded640 = Mat(640, 640, CvType.CV_8UC3, Scalar(0.0, 0.0, 0.0))
    val faces = Mat()
    val aligned = Mat()
    val feature = Mat()
    val rgb = Mat()
    var rowFloatBuffer = FloatArray(16)
    var vectorBuffer = FloatArray(128)
    var cropBitmap: Bitmap? = null
    var lastDetector: FaceDetectorYN? = null
    var lastInputWidth: Int = 0
    var lastInputHeight: Int = 0

    fun ensureDetectorInputSize(detector: FaceDetectorYN, width: Int, height: Int, fixedSize: Size) {
        if (lastDetector === detector && lastInputWidth == width && lastInputHeight == height) {
            return
        }
        if (width == 640 && height == 640) {
            detector.setInputSize(fixedSize)
        } else {
            detector.setInputSize(Size(width.toDouble(), height.toDouble()))
        }
        lastDetector = detector
        lastInputWidth = width
        lastInputHeight = height
    }

    fun ensureCropBitmap(cols: Int, rows: Int): Bitmap {
        val current = cropBitmap
        if (current != null && !current.isRecycled && current.width == cols && current.height == rows) {
            return current
        }
        current?.recycle()
        return Bitmap.createBitmap(cols, rows, Bitmap.Config.ARGB_8888).also { cropBitmap = it }
    }

    fun release() {
        padded640.release()
        faces.release()
        aligned.release()
        feature.release()
        rgb.release()
        cropBitmap?.recycle()
        cropBitmap = null
    }
}

/** Offline face embeddings and crops stay in app-private, backup-excluded storage. */
class PeopleRepository(context: Context) {
    private val context = context.applicationContext
    private val directory = File(this.context.noBackupFilesDir, "people-v1").apply { mkdirs() }
    private val index = AtomicFile(File(directory, "index.json"))
    private val groupCache = AtomicFile(File(directory, "groups.json"))
    private val state = stateForDirectory(directory)
    private val database by lazy { PeopleDatabase(this.context, File(directory, "index.db").absolutePath) }
    private val preferences = this.context.getSharedPreferences("people", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = preferences.getBoolean("enabled", false)
        set(value) {
            preferences.edit().putBoolean("enabled", value).apply()
        }

    var minimumPhotos: Int
        get() = preferences.getInt("minimum_photos", 2).coerceAtLeast(1)
        set(value) { preferences.edit().putInt("minimum_photos", value.coerceAtLeast(1)).apply() }

    internal fun personNames(): Map<String, String> = preferences.all.entries.mapNotNull { (key, value) ->
        (value as? String)?.takeIf { key.startsWith("name:person:") && it.isNotBlank() }
            ?.let { key.removePrefix("name:") to it }
    }.toMap()

    internal suspend fun namePerson(id: String, name: String) = withContext(Dispatchers.IO) {
        require(id.startsWith("person:"))
        val label = name.trim().take(60)
        val edit = preferences.edit()
        if (label.isEmpty()) edit.remove("name:$id") else edit.putString("name:$id", label)
        check(edit.commit()) { "Could not save this name. Try again." }
    }

    suspend fun clear() = state.mutex.withLock {
        withContext(Dispatchers.IO) {
            index.delete()
            groupCache.delete()
            database.writableDatabase.delete("photos", null, null)
            directory.listFiles()?.filter { it.extension == "jpg" }?.forEach { it.delete() }
            state.reset()
            val edit = preferences.edit()
            preferences.all.keys.filter { it.startsWith("name:person:") }.forEach(edit::remove)
            edit.apply()
        }
    }

    /**
     * Browsing reads either the volatile in-memory membership cache (populated incrementally during
     * scans) or the lightweight `groups.json` metadata without blocking on background writes or
     * touching `index.db` / ML inference.
     */
    suspend fun cachedGroups(media: List<MediaItem>, minimumPhotos: Int = this.minimumPhotos): List<PersonGroup> = withContext(Dispatchers.IO) {
        if (preferences.getInt("group_policy_version", 0) < FaceClusterIndex.POLICY_VERSION && File(directory, "index.db").isFile) {
            state.mutex.withLock {
                if (preferences.getInt("group_policy_version", 0) < FaceClusterIndex.POLICY_VERSION) {
                    // Reuse saved vectors once; no original-photo decoding or model inference.
                    migrateLegacyIfNeeded()
                    val allowed = media.filterNot { it.isVideo }.associateBy { it.id }
                    rebuildStateFromDbLocked(allowed, pruneOrphans = false)
                    updateInMemoryGroups(buildSnapshot(allowed), persistJson = true)
                }
            }
        }
        val file = groupCache.baseFile
        val exists = file.isFile
        val diskMtime = if (exists) file.lastModified() else -1L
        val diskLength = if (exists) file.length() else -1L
        val metas = state.cachedGroupMetas?.takeIf {
            state.hasInMemoryPendingJson ||
                (diskMtime == state.diskGroupsLastModified && diskLength == state.diskGroupsLength)
        } ?: readGroupsMetaFromDisk(diskMtime, diskLength)

        if (metas.isEmpty() || media.isEmpty()) return@withContext emptyList()
        val byId = HashMap<String, MediaItem>(media.size * 2)
        for (item in media) byId[item.id] = item

        val resolved = ArrayList<PersonGroup>(metas.size)
        for (meta in metas) {
            val coverFile = File(directory, meta.coverName)
            if (!coverFile.isFile) continue
            var valid = true
            val groupPhotos = ArrayList<MediaItem>(meta.photoIds.size)
            for (i in meta.photoIds.indices) {
                val item = byId[meta.photoIds[i]]
                if (item == null || fingerprint(item) != meta.revisions[i]) {
                    valid = false
                    break
                }
                groupPhotos.add(item)
            }
            // A removed/hidden cover or altered photo must never survive in the face row.
            val uniquePhotos = groupPhotos.distinctBy { it.id }
            if (valid && uniquePhotos.size >= minimumPhotos.coerceAtLeast(1) && uniquePhotos.size == meta.photoIds.size) {
                resolved.add(PersonGroup(meta.id, Uri.fromFile(coverFile), uniquePhotos))
            }
        }
        resolved
    }

    private fun readGroupsMetaFromDisk(diskMtime: Long, diskLength: Long): List<CachedGroupMeta> {
        val parsed = runCatching {
            val raw = groupCache.openRead().bufferedReader().use { it.readText() }
            val groups = JSONArray(raw)
            val list = ArrayList<CachedGroupMeta>(groups.length())
            for (position in 0 until groups.length()) {
                val group = groups.getJSONObject(position)
                val cover = group.getString("cover")
                if (File(cover).name != cover || !cover.endsWith(".jpg")) continue
                val entries = group.getJSONArray("photos")
                val ids = Array(entries.length()) { i -> entries.getJSONObject(i).getString("id") }
                val revs = Array(entries.length()) { i -> entries.getJSONObject(i).getString("revision") }
                if (ids.isNotEmpty()) {
                    list.add(CachedGroupMeta(group.getString("id"), cover, ids, revs))
                }
            }
            list
        }.getOrDefault(emptyList())
        state.cachedGroupMetas = parsed
        state.diskGroupsLastModified = diskMtime
        state.diskGroupsLength = diskLength
        state.hasInMemoryPendingJson = false
        return parsed
    }

    private fun updateInMemoryGroups(groups: List<PersonGroup>, persistJson: Boolean) {
        val metas = groups.mapNotNull { group ->
            val coverName = group.thumbnail.path?.let { File(it).name } ?: return@mapNotNull null
            val ids = Array(group.photos.size) { i -> group.photos[i].id }
            val revs = Array(group.photos.size) { i -> fingerprint(group.photos[i]) }
            CachedGroupMeta(group.id, coverName, ids, revs)
        }
        state.cachedGroupMetas = metas
        state.hasInMemoryPendingJson = !persistJson
        if (persistJson) {
            saveGroups(groups)
            preferences.edit().putInt("group_policy_version", FaceClusterIndex.POLICY_VERSION).apply()
        }
    }

    private fun saveGroups(groups: List<PersonGroup>) {
        val json = JSONArray()
        for (group in groups) {
            val photos = JSONArray()
            for (photo in group.photos) {
                photos.put(JSONObject().put("id", photo.id).put("revision", fingerprint(photo)))
            }
            json.put(
                JSONObject()
                    .put("id", group.id)
                    .put("cover", File(requireNotNull(group.thumbnail.path)).name)
                    .put("photos", photos)
            )
        }
        val stream = groupCache.startWrite()
        try {
            stream.write(json.toString().toByteArray(Charsets.UTF_8))
            groupCache.finishWrite(stream)
            state.diskGroupsLastModified = groupCache.baseFile.lastModified()
            state.diskGroupsLength = groupCache.baseFile.length()
            state.hasInMemoryPendingJson = false
            state.lastGroupsJsonSavedAt = SystemClock.elapsedRealtime()
        } catch (error: Exception) {
            groupCache.failWrite(stream)
            throw error
        }
    }

    suspend fun scan(media: List<MediaItem>, awaitPermit: suspend () -> Unit = { PhotoAnalysisWork.awaitPeopleAllowed() },
        progress: (List<PersonGroup>, Int, Int) -> Unit) =
        state.mutex.withLock {
            withContext(PhotoAnalysisWork.dispatcher) {
                awaitPermit()
                val photos = media.filter { !it.isVideo && it.contentUri != null }
                    .distinctBy { it.id }
                    .sortedByDescending { it.sortTimestampMillis }
                val byId = photos.associateBy { it.id }
                migrateLegacyIfNeeded()
                val fingerprints = database.loadFingerprints()
                val obsolete = fingerprints.filter { (id, fp) -> byId[id]?.let { fingerprint(it) != fp } ?: true }.keys
                database.remove(obsolete)
                fingerprints.keys.removeAll(obsolete)

                val groupIndex = Groups(photos)
                val loadedFaces = database.loadFaceRowsChunked()
                val orderedWithFaces = loadedFaces.entries.sortedByDescending { (id, _) ->
                    byId[id]?.sortTimestampMillis ?: Long.MIN_VALUE
                }
                for ((position, entry) in orderedWithFaces.withIndex()) {
                    if (position % 16 == 0) awaitPermit()
                    val photo = byId[entry.key] ?: continue
                    groupIndex.add(photo, entry.value.faces)
                }
                val initialGroups = groupIndex.snapshot()
                updateInMemoryGroups(initialGroups, persistJson = true)
                progress(initialGroups, fingerprints.size, photos.size)
                if (fingerprints.size == photos.size) {
                    pruneOrphanCropsFromDb()
                    syncDirectoryStateFromScan(fingerprints)
                    return@withContext
                }
                awaitPermit()
                check(PhotoAnalysisWork.ensureOpenCvSingleThread()) { "Face recognition could not start." }
                val (detectorModel, embeddingModel) = ensureFaceModels()
                var failed = 0
                val changed = linkedMapOf<String, IndexedPhoto>()
                var lastGroups = initialGroups
                var groupsChanged = false
                var lastPublished = SystemClock.elapsedRealtime()
                try {
                    coroutineScope {
                        val pending = photos.filterNot { it.id in fingerprints }
                        val parallelism = minOf(4, pending.size)
                        val window = Semaphore(parallelism)
                        val inputs = Channel<IndexedValue<MediaItem>>(parallelism)
                        fun discard(result: Pair<Int, Result<IndexedPhoto>>) {
                            result.second.getOrNull()?.faces?.forEach { File(directory, "${it.key}.jpg").delete() }
                        }
                        val results = Channel<Pair<Int, Result<IndexedPhoto>>>(parallelism, onUndeliveredElement = ::discard)
                        val producer = launch {
                            try {
                                pending.withIndex().forEach { inputs.send(it) }
                            } finally {
                                inputs.close()
                            }
                        }
                        val workers = List(parallelism) {
                            launch(PhotoAnalysisWork.inferenceDispatcher) {
                                val detector = FaceDetectorYN.create(detectorModel, "", Size(640.0, 640.0), 0.9f)
                                val recognizer by lazy { FaceRecognizerSF.create(embeddingModel, "") }
                                val scratch = FaceDetectionScratch()
                                val rgba = Mat()
                                val bgr = Mat()
                                try {
                                    for ((position, photo) in inputs) {
                                        window.acquire()
                                        awaitPermit()
                                        val found = mutableListOf<IndexedFace>()
                                        val result = try {
                                            val bitmap = decode(photo)
                                            try {
                                                awaitPermit()
                                                Utils.bitmapToMat(bitmap, rgba)
                                                Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
                                                val detected = detectFacesForIndexingInternal(
                                                    bgrImage = bgr,
                                                    width = bitmap.width,
                                                    height = bitmap.height,
                                                    detector = detector,
                                                    recognizer = if (bgr.empty()) null else recognizer,
                                                    extractPeopleFaces = true,
                                                    checkCancellationAndAllowed = {
                                                        coroutineContext.ensureActive()
                                                        awaitPermit()
                                                    },
                                                    scratch = scratch,
                                                    trackedFaces = found
                                                )
                                                Result.success(IndexedPhoto(fingerprint(photo), detected.peopleFaces))
                                            } finally {
                                                bitmap.recycle()
                                            }
                                        } catch (error: Exception) {
                                            found.forEach { File(directory, "${it.key}.jpg").delete() }
                                            if (error is CancellationException) throw error
                                            Result.failure(error)
                                        }
                                        results.send(position to result)
                                    }
                                } finally {
                                    rgba.release()
                                    bgr.release()
                                    scratch.release()
                                }
                            }
                        }
                        launch {
                            workers.joinAll()
                            results.close()
                        }
                        val ready = mutableMapOf<Int, Result<IndexedPhoto>>()
                        var next = 0
                        try {
                            for ((position, result) in results) {
                                ready[position] = result
                                // Preserve photo order for deterministic face grouping.
                                while (ready.containsKey(next)) {
                                    val photo = pending[next]
                                    val indexed = ready.remove(next)!!.getOrNull()
                                    if (indexed == null) {
                                        failed++
                                    } else {
                                        fingerprints[photo.id] = indexed.fingerprint
                                        changed[photo.id] = indexed
                                        if (indexed.faces.isNotEmpty()) {
                                            groupIndex.add(photo, indexed.faces)
                                            groupsChanged = true
                                        }
                                    }
                                    next++
                                    window.release()
                                    if (changed.size >= 64) {
                                        database.upsert(changed)
                                        changed.clear()
                                    }
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastPublished >= 250L || (lastGroups.isEmpty() && groupsChanged)) {
                                        if (fingerprints.size + failed < photos.size) {
                                            awaitPermit()
                                        }
                                        if (groupsChanged) {
                                            lastGroups = groupIndex.snapshot()
                                            updateInMemoryGroups(
                                                lastGroups,
                                                persistJson = now - state.lastGroupsJsonSavedAt >= 45_000L
                                            )
                                            groupsChanged = false
                                        }
                                        progress(lastGroups, fingerprints.size + failed, photos.size)
                                        lastPublished = now
                                    } else {
                                        progress(lastGroups, fingerprints.size + failed, photos.size)
                                    }
                                }
                            }
                        } finally {
                            producer.cancel()
                            workers.forEach { it.cancel() }
                            results.cancel()
                            ready.forEach { (position, result) -> discard(position to result) }
                        }
                    }
                } finally {
                    withContext(NonCancellable) {
                        database.upsert(changed)
                        val finalGroups = groupIndex.snapshot(consolidate = true)
                        updateInMemoryGroups(finalGroups, persistJson = true)
                        syncDirectoryStateFromScan(fingerprints)
                    }
                }
                pruneOrphanCropsFromDb()
                val endGroups = groupIndex.snapshot()
                updateInMemoryGroups(endGroups, persistJson = true)
                progress(endGroups, photos.size, photos.size)
                if (failed > 0) error("$failed photos could not be scanned. Tap Scan to retry.")
            }
        }

    private fun syncDirectoryStateFromScan(
        fingerprints: Map<String, String>
    ) {
        state.fingerprintsById.clear()
        state.fingerprintsById.putAll(fingerprints)
        state.facePhotoIds.clear()
        state.clusterIndex.clear()
        state.initialized = false
    }

    private fun fingerprint(photo: MediaItem) = "${photo.contentUri}:${photo.dateModifiedMillis}:${photo.fileSizeBytes}"

    internal fun photoFingerprint(photo: MediaItem): String = fingerprint(photo)

    internal fun ensureFaceModels(): Pair<String, String> = synchronized(modelLock) {
        fun model(name: String): String {
            val file = File(directory, name)
            if (!file.exists()) {
                val temporary = File(directory, "$name.tmp")
                context.assets.open("people/$name").use { source ->
                    temporary.outputStream().use { source.copyTo(it) }
                }
                check(temporary.renameTo(file)) { "Could not prepare face model" }
            }
            return file.absolutePath
        }
        model("yunet.onnx") to model("sface.onnx")
    }

    internal suspend fun indexedIds(media: List<MediaItem>): Set<String> = state.mutex.withLock {
        withContext(Dispatchers.IO) {
            migrateLegacyIfNeeded()
            val fingerprints = if (state.initialized) {
                state.fingerprintsById
            } else {
                database.loadFingerprints()
            }
            val matched = hashSetOf<String>()
            for (photo in media) {
                if (photo.isVideo || photo.contentUri == null) continue
                if (fingerprints[photo.id] == fingerprint(photo)) {
                    matched.add(photo.id)
                }
            }
            matched
        }
    }

    internal fun detectFacesForIndexing(
        bgrImage: Mat,
        width: Int,
        height: Int,
        detector: FaceDetectorYN,
        recognizer: FaceRecognizerSF?,
        extractPeopleFaces: Boolean
    ): DetectedFacesForIndexing {
        val scratch = threadLocalScratch.get() ?: FaceDetectionScratch().also { threadLocalScratch.set(it) }
        return detectFacesForIndexingSync(
            bgrImage = bgrImage,
            width = width,
            height = height,
            detector = detector,
            recognizer = recognizer,
            extractPeopleFaces = extractPeopleFaces,
            scratch = scratch
        )
    }

    private fun detectFacesForIndexingSync(
        bgrImage: Mat,
        width: Int,
        height: Int,
        detector: FaceDetectorYN,
        recognizer: FaceRecognizerSF?,
        extractPeopleFaces: Boolean,
        scratch: FaceDetectionScratch
    ): DetectedFacesForIndexing {
        val faces = scratch.faces
        val privateBoxes = mutableListOf<NormalizedFaceBox>()
        val peopleFaces = mutableListOf<IndexedFace>()
        val srcForDetector = prepareFixed640Input(bgrImage, width, height, scratch)
        if (srcForDetector === bgrImage) {
            scratch.ensureDetectorInputSize(detector, bgrImage.cols(), bgrImage.rows(), FIXED_640_SIZE)
        } else {
            // Fixed 640x640 input eliminates per-aspect-ratio ONNX session/tensor rebuilds.
            scratch.ensureDetectorInputSize(detector, 640, 640, FIXED_640_SIZE)
        }
        detector.detect(srcForDetector, faces)
        val rows = faces.rows()
        if (rows <= 0) return DetectedFacesForIndexing(emptyList(), emptyList())
        val cols = faces.cols()
        if (scratch.rowFloatBuffer.size < cols) {
            scratch.rowFloatBuffer = FloatArray(cols)
        }
        val rowData = scratch.rowFloatBuffer
        for (row in 0 until rows) {
            faces.get(row, 0, rowData)
            val x = rowData[0]
            val y = rowData[1]
            val faceWidth = rowData[2]
            val faceHeight = rowData[3]
            if (x >= width || y >= height || faceWidth <= 0f || faceHeight <= 0f) continue
            privateBoxes += NormalizedFaceBox(
                (x - faceWidth * 0.12f) / width,
                (y - faceHeight * 0.15f) / height,
                (x + faceWidth * 1.12f) / width,
                (y + faceHeight * 1.15f) / height
            )
            if (extractPeopleFaces && recognizer != null && usablePeopleDetection(rowData, width, height)) {
                val box = faces.row(row)
                try {
                    recognizer.alignCrop(bgrImage, box, scratch.aligned)
                    recognizer.feature(scratch.aligned, scratch.feature)
                    val dim = scratch.feature.total().toInt()
                    val vec = FloatArray(dim)
                    scratch.feature.get(0, 0, vec)
                    val key = UUID.randomUUID().toString()
                    peopleFaces += IndexedFace(key, vec)
                    val aligned = scratch.aligned
                    val crop = scratch.ensureCropBitmap(aligned.cols(), aligned.rows())
                    Imgproc.cvtColor(aligned, scratch.rgb, Imgproc.COLOR_BGR2RGBA)
                    Utils.matToBitmap(scratch.rgb, crop)
                    File(directory, "$key.jpg").outputStream().use {
                        crop.compress(Bitmap.CompressFormat.JPEG, 90, it)
                    }
                } finally {
                    box.release()
                }
            }
        }
        return DetectedFacesForIndexing(privateBoxes, peopleFaces)
    }

    private suspend inline fun detectFacesForIndexingInternal(
        bgrImage: Mat,
        width: Int,
        height: Int,
        detector: FaceDetectorYN,
        recognizer: FaceRecognizerSF?,
        extractPeopleFaces: Boolean,
        checkCancellationAndAllowed: () -> Unit,
        scratch: FaceDetectionScratch,
        trackedFaces: MutableList<IndexedFace>
    ): DetectedFacesForIndexing {
        val faces = scratch.faces
        val privateBoxes = mutableListOf<NormalizedFaceBox>()
        val peopleFaces = mutableListOf<IndexedFace>()
        val srcForDetector = prepareFixed640Input(bgrImage, width, height, scratch)
        if (srcForDetector === bgrImage) {
            scratch.ensureDetectorInputSize(detector, bgrImage.cols(), bgrImage.rows(), FIXED_640_SIZE)
        } else {
            scratch.ensureDetectorInputSize(detector, 640, 640, FIXED_640_SIZE)
        }
        detector.detect(srcForDetector, faces)
        val rows = faces.rows()
        if (rows <= 0) return DetectedFacesForIndexing(emptyList(), emptyList())
        val cols = faces.cols()
        if (scratch.rowFloatBuffer.size < cols) {
            scratch.rowFloatBuffer = FloatArray(cols)
        }
        val rowData = scratch.rowFloatBuffer
        for (row in 0 until rows) {
            checkCancellationAndAllowed()
            faces.get(row, 0, rowData)
            val x = rowData[0]
            val y = rowData[1]
            val faceWidth = rowData[2]
            val faceHeight = rowData[3]
            if (x >= width || y >= height || faceWidth <= 0f || faceHeight <= 0f) continue
            privateBoxes += NormalizedFaceBox(
                (x - faceWidth * 0.12f) / width,
                (y - faceHeight * 0.15f) / height,
                (x + faceWidth * 1.12f) / width,
                (y + faceHeight * 1.15f) / height
            )
            if (extractPeopleFaces && recognizer != null && usablePeopleDetection(rowData, width, height)) {
                val box = faces.row(row)
                try {
                    recognizer.alignCrop(bgrImage, box, scratch.aligned)
                    recognizer.feature(scratch.aligned, scratch.feature)
                    val dim = scratch.feature.total().toInt()
                    val vec = FloatArray(dim)
                    scratch.feature.get(0, 0, vec)
                    val key = UUID.randomUUID().toString()
                    val face = IndexedFace(key, vec)
                    peopleFaces += face
                    trackedFaces += face
                    val aligned = scratch.aligned
                    val crop = scratch.ensureCropBitmap(aligned.cols(), aligned.rows())
                    Imgproc.cvtColor(aligned, scratch.rgb, Imgproc.COLOR_BGR2RGBA)
                    Utils.matToBitmap(scratch.rgb, crop)
                    File(directory, "$key.jpg").outputStream().use {
                        crop.compress(Bitmap.CompressFormat.JPEG, 90, it)
                    }
                } finally {
                    box.release()
                }
            }
        }
        return DetectedFacesForIndexing(privateBoxes, peopleFaces)
    }

    private fun prepareFixed640Input(bgrImage: Mat, width: Int, height: Int, scratch: FaceDetectionScratch): Mat {
        if (width == 640 && height == 640) return bgrImage
        if (width > 640 || height > 640 || width <= 0 || height <= 0) return bgrImage
        scratch.padded640.setTo(BLACK_SCALAR)
        val roi = scratch.padded640.submat(CvRect(0, 0, width, height))
        try {
            bgrImage.copyTo(roi)
        } finally {
            roi.release()
        }
        return scratch.padded640
    }

    internal fun discardFaceCrops(faces: List<IndexedFace>) {
        faces.forEach { File(directory, "${it.key}.jpg").delete() }
    }

    internal suspend fun saveRecordsOnly(newRecords: Map<String, IndexedPhoto>) {
        if (newRecords.isEmpty()) return
        state.mutex.withLock {
            withContext(Dispatchers.IO) {
                if (!enabled) {
                    newRecords.values.forEach { discardFaceCrops(it.faces) }
                    return@withContext
                }
                migrateLegacyIfNeeded()
                database.upsert(newRecords)
                if (state.initialized) {
                    var needsRebuild = false
                    for ((id, photo) in newRecords) {
                        val oldFp = state.fingerprintsById.put(id, photo.fingerprint)
                        if (id in state.facePhotoIds && oldFp != photo.fingerprint) {
                            needsRebuild = true
                        }
                    }
                    if (needsRebuild) {
                        state.initialized = false
                    } else {
                        for ((id, photo) in newRecords) {
                            if (photo.faces.isNotEmpty()) {
                                state.facePhotoIds.add(id)
                                for (face in photo.faces) {
                                    state.clusterIndex.add(id, face.key, face.vector)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    internal suspend fun saveBatchAndRebuildGroups(
        media: List<MediaItem>,
        newRecords: Map<String, IndexedPhoto>,
        pruneOrphans: Boolean = false
    ): Int = state.mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!enabled) {
                newRecords.values.forEach { discardFaceCrops(it.faces) }
                return@withContext 0
            }
            migrateLegacyIfNeeded()
            val byId = HashMap<String, MediaItem>(media.size * 2)
            for (item in media) {
                if (!item.isVideo && item.contentUri != null && item.id !in byId) {
                    byId[item.id] = item
                }
            }

            if (newRecords.isNotEmpty()) {
                database.upsert(newRecords)
            }

            var needsFullRebuild = !state.initialized
            var clustersModified = false

            if (!needsFullRebuild) {
                for ((id, record) in newRecords) {
                    val prevFp = state.fingerprintsById.put(id, record.fingerprint)
                    if (id in state.facePhotoIds && prevFp != record.fingerprint) {
                        needsFullRebuild = true
                    }
                }
                if (pruneOrphans) {
                    val obsolete = state.fingerprintsById.filter { (id, fp) ->
                        byId[id]?.let { fingerprint(it) != fp } ?: true
                    }.keys
                    if (obsolete.isNotEmpty()) {
                        database.remove(obsolete)
                        for (id in obsolete) {
                            state.fingerprintsById.remove(id)
                            if (id in state.facePhotoIds) needsFullRebuild = true
                        }
                    }
                }
            }

            if (needsFullRebuild) {
                rebuildStateFromDbLocked(byId, pruneOrphans)
                clustersModified = true
            } else {
                for ((id, record) in newRecords) {
                    if (record.faces.isNotEmpty() && id !in state.facePhotoIds) {
                        state.facePhotoIds.add(id)
                        for (face in record.faces) {
                            state.clusterIndex.add(id, face.key, face.vector)
                        }
                        clustersModified = true
                    }
                }
            }

            val shouldBuildSnapshot = clustersModified || pruneOrphans || state.cachedGroupMetas == null
            if (!shouldBuildSnapshot) {
                return@withContext state.cachedGroupMetas?.size ?: 0
            }

            if (pruneOrphans) state.clusterIndex.consolidateDuplicates(preservedPersonKeys().filterValues { it }.keys)
            val groups = buildSnapshot(byId)
            val now = SystemClock.elapsedRealtime()
            val persistJson = pruneOrphans ||
                !groupCache.baseFile.exists() ||
                now - state.lastGroupsJsonSavedAt >= 45_000L
            updateInMemoryGroups(groups, persistJson = persistJson)
            groups.size
        }
    }

    private fun rebuildStateFromDbLocked(byId: Map<String, MediaItem>, pruneOrphans: Boolean) {
        val fingerprints = database.loadFingerprints()
        if (pruneOrphans) {
            val obsolete = fingerprints.filter { (id, fp) ->
                byId[id]?.let { fingerprint(it) != fp } ?: true
            }.keys
            if (obsolete.isNotEmpty()) {
                database.remove(obsolete)
                fingerprints.keys.removeAll(obsolete)
            }
        }
        val faceRows = database.loadFaceRowsChunked()
        val ordered = faceRows.entries.sortedByDescending { (id, _) ->
            byId[id]?.sortTimestampMillis ?: Long.MIN_VALUE
        }
        state.fingerprintsById.clear()
        state.fingerprintsById.putAll(fingerprints)
        state.facePhotoIds.clear()
        state.clusterIndex.clear()
        for ((id, record) in ordered) {
            if (byId[id]?.let { fingerprint(it) == record.fingerprint } == true && record.faces.isNotEmpty()) {
                state.facePhotoIds.add(id)
                for (face in record.faces) {
                    state.clusterIndex.add(id, face.key, face.vector)
                }
            }
        }
        state.clusterIndex.consolidateDuplicates(preservedPersonKeys().filterValues { it }.keys)
        if (pruneOrphans) {
            pruneOrphanCropsLocked(faceRows)
        }
        state.initialized = true
    }

    private fun pruneOrphanCropsFromDb() {
        val faceRows = database.loadFaceRowsChunked()
        pruneOrphanCropsLocked(faceRows)
    }

    private fun pruneOrphanCropsLocked(faceRows: Map<String, IndexedPhoto>) {
        val keep = hashSetOf<String>()
        for (record in faceRows.values) {
            for (face in record.faces) {
                keep.add("${face.key}.jpg")
            }
        }
        directory.listFiles()?.forEach { file ->
            if (file.extension == "jpg" && file.name !in keep) file.delete()
        }
    }

    private fun buildSnapshot(byId: Map<String, MediaItem>): List<PersonGroup> {
        val clusters = state.clusterIndex.clusters.sortedByDescending { it.photoIds.size }
        val identities = preservedPersonKeys()
        val result = ArrayList<PersonGroup>(clusters.size)
        for (cluster in clusters) {
            val groupPhotos = cluster.photoIds.mapNotNull(byId::get)
            if (groupPhotos.isNotEmpty()) {
                result.add(
                    PersonGroup(
                        id = stablePersonId(cluster, identities),
                        thumbnail = Uri.fromFile(bestCover(cluster)),
                        photos = groupPhotos.sortedByDescending { it.sortTimestampMillis }
                    )
                )
            }
        }
        return result
    }

    private fun preservedPersonKeys(): Map<String, Boolean> {
        val file = groupCache.baseFile
        val metas = state.cachedGroupMetas ?: if (file.isFile) readGroupsMetaFromDisk(file.lastModified(), file.length()) else emptyList()
        val result = linkedMapOf<String, Boolean>()
        metas.filter { it.id.startsWith("person:") }.forEach { result[it.id.removePrefix("person:")] = false }
        personNames().keys.forEach { result[it.removePrefix("person:")] = true }
        return result
    }

    private fun stablePersonId(cluster: FaceClusterIndex.Cluster, identities: Map<String, Boolean>): String {
        val named = cluster.identityKeys.firstOrNull { identities[it] == true }
        val retained = named ?: cluster.identityKeys.firstOrNull { identities.containsKey(it) }
        return "person:${retained ?: cluster.key}"
    }

    private fun bestCover(cluster: FaceClusterIndex.Cluster): File {
        val key = cluster.coverKeys.filter { File(directory, "$it.jpg").isFile }.maxByOrNull { key ->
            state.coverQualities.getOrPut(key) {
                val bitmap = BitmapFactory.decodeFile(File(directory, "$key.jpg").path,
                    BitmapFactory.Options().apply { inSampleSize = 2 })
                if (bitmap == null) 0f else try {
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    faceCoverQuality(pixels, bitmap.width, bitmap.height)
                } finally { bitmap.recycle() }
            }
        } ?: cluster.key
        return File(directory, "$key.jpg")
    }

    internal suspend fun refreshCoverPhotos(media: List<MediaItem>): List<PersonGroup> = state.mutex.withLock {
        withContext(Dispatchers.IO) {
            val byId = media.filterNot { it.isVideo }.associateBy { it.id }
            rebuildStateFromDbLocked(byId, pruneOrphans = false)
            buildSnapshot(byId).also { updateInMemoryGroups(it, persistJson = true) }
        }
    }

    private fun migrateLegacyIfNeeded() {
        if (!index.baseFile.exists()) return
        val legacy = loadLegacy()
        database.upsert(legacy)
        index.delete()
    }

    private fun loadLegacy(): Map<String, IndexedPhoto> = try {
        val json = JSONObject(index.openRead().bufferedReader().use { it.readText() })
        json.keys().asSequence().associateWith { id ->
            val item = json.getJSONObject(id)
            val faces = item.getJSONArray("faces")
            IndexedPhoto(
                item.getString("fingerprint"),
                (0 until faces.length()).map { i ->
                    val face = faces.getJSONObject(i)
                    val vector = face.getJSONArray("vector")
                    IndexedFace(face.getString("key"), FloatArray(vector.length()) { vector.getDouble(it).toFloat() })
                }
            )
        }
    } catch (_: Exception) {
        emptyMap()
    }

    private suspend fun decode(photo: MediaItem): Bitmap {
        val uri = requireNotNull(photo.contentUri)
        val resolver = context.contentResolver
        val width = photo.width ?: 0
        val height = photo.height ?: 0
        if (Build.VERSION.SDK_INT >= 29 && uri.scheme == "content" && width > 0 && height > 0) {
            val scale = minOf(1f, 640f / maxOf(width, height))
            val size = AndroidSize((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
            runCatching { resolver.loadThumbnail(uri, size, null) }.getOrNull()?.let { thumb ->
                if (thumb.config == Bitmap.Config.HARDWARE) {
                    val copy = thumb.copy(Bitmap.Config.ARGB_8888, false)
                    thumb.recycle()
                    if (copy != null) return copy
                } else {
                    return thumb
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 28) return decodeUsefulPhoto(context, uri, 640)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1280) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        val source = resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("Photo unavailable")
        val exif = resolver.openInputStream(uri).use { stream -> stream?.let { ExifInterface(it) } }
        val matrix = Matrix()
        if (exif?.isFlipped == true) matrix.postScale(-1f, 1f)
        matrix.postRotate((exif?.rotationDegrees ?: 0).toFloat())
        val scale = minOf(1f, 640f / maxOf(source.width, source.height))
        matrix.postScale(scale, scale)
        val result = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (result !== source) source.recycle()
        return result
    }

    private inner class Groups(photos: List<MediaItem>) {
        private val index = FaceClusterIndex()
        private val byId = photos.associateBy { it.id }
        private val cachedGroups = mutableMapOf<String, PersonGroup>()

        fun add(photo: MediaItem, faces: List<IndexedFace>) {
            for (face in faces) {
                index.add(photo.id, face.key, face.vector)
            }
        }

        fun snapshot(consolidate: Boolean = false): List<PersonGroup> {
            val identities = preservedPersonKeys()
            if (consolidate) index.consolidateDuplicates(identities.filterValues { it }.keys)
            val clusters = index.clusters.filter { it.photoIds.isNotEmpty() }
                .sortedByDescending { it.photoIds.size }
            cachedGroups.keys.retainAll(clusters.mapTo(hashSetOf()) { it.key })
            return clusters.map { cluster ->
                cachedGroups[cluster.key]?.takeIf { it.photos.size == cluster.photoIds.size }
                    ?: PersonGroup(
                        stablePersonId(cluster, identities),
                        Uri.fromFile(bestCover(cluster)),
                        cluster.photoIds.mapNotNull(byId::get).sortedByDescending { it.sortTimestampMillis }
                    ).also { cachedGroups[cluster.key] = it }
            }
        }
    }

    private companion object {
        val modelLock = Any()
        val FIXED_640_SIZE = Size(640.0, 640.0)
        val BLACK_SCALAR = Scalar(0.0, 0.0, 0.0)
        val directoryStates = ConcurrentHashMap<String, PeopleDirectoryState>()
        val threadLocalScratch = object : ThreadLocal<FaceDetectionScratch>() {
            override fun initialValue(): FaceDetectionScratch = FaceDetectionScratch()
        }

        fun stateForDirectory(dir: File): PeopleDirectoryState {
            val key = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            return directoryStates.getOrPut(key) { PeopleDirectoryState() }
        }
    }
}

private const val FACE_BLOB_MAGIC = 0x50464201 // "PFB\u0001"

internal fun encodeFacesBinary(faces: List<IndexedFace>): ByteArray {
    if (faces.isEmpty()) return ByteArray(0)
    var byteSize = 6
    val encodedKeys = Array(faces.size) { i -> faces[i].key.toByteArray(Charsets.UTF_8) }
    for (i in faces.indices) {
        byteSize += 4 + encodedKeys[i].size + faces[i].vector.size * 4
    }
    val buf = ByteBuffer.allocate(byteSize).order(ByteOrder.BIG_ENDIAN)
    buf.putInt(FACE_BLOB_MAGIC)
    buf.putShort(faces.size.toShort())
    for (i in faces.indices) {
        val keyBytes = encodedKeys[i]
        val vec = faces[i].vector
        buf.putShort(keyBytes.size.toShort())
        buf.put(keyBytes)
        buf.putShort(vec.size.toShort())
        for (v in vec) buf.putFloat(v)
    }
    return buf.array()
}

internal fun decodeFacesColumn(cursor: Cursor, colIndex: Int): List<IndexedFace> {
    return when (cursor.getType(colIndex)) {
        Cursor.FIELD_TYPE_NULL -> emptyList()
        Cursor.FIELD_TYPE_BLOB -> {
            val bytes = cursor.getBlob(colIndex) ?: return emptyList()
            if (bytes.size < 6) return emptyList()
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            if (buf.int != FACE_BLOB_MAGIC) {
                val asText = String(bytes, Charsets.UTF_8)
                return decodeFacesJson(asText)
            }
            val count = buf.short.toInt() and 0xFFFF
            if (count == 0) return emptyList()
            val list = ArrayList<IndexedFace>(count)
            for (i in 0 until count) {
                if (buf.remaining() < 4) break
                val keyLen = buf.short.toInt() and 0xFFFF
                if (buf.remaining() < keyLen + 2) break
                val keyBytes = ByteArray(keyLen)
                buf.get(keyBytes)
                val dim = buf.short.toInt() and 0xFFFF
                if (buf.remaining() < dim * 4) break
                val vec = FloatArray(dim) { buf.float }
                list.add(IndexedFace(String(keyBytes, Charsets.UTF_8), vec))
            }
            list
        }
        Cursor.FIELD_TYPE_STRING -> decodeFacesJson(cursor.getString(colIndex))
        else -> emptyList()
    }
}

private fun decodeFacesJson(raw: String?): List<IndexedFace> {
    if (raw.isNullOrBlank() || raw == "[]") return emptyList()
    return runCatching {
        val faces = JSONArray(raw)
        List(faces.length()) { i ->
            val face = faces.getJSONObject(i)
            val vector = face.getJSONArray("vector")
            IndexedFace(face.getString("key"), FloatArray(vector.length()) { vector.getDouble(it).toFloat() })
        }
    }.getOrDefault(emptyList())
}

private class PeopleDatabase(context: Context, path: String) : SQLiteOpenHelper(context, path, null, 1) {
    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        // Keep exact 3-column table definition (id, fingerprint, faces) for schema compatibility.
        // Compact binary BLOBs live seamlessly in the dynamically typed `faces` column alongside legacy JSON text.
        db.execSQL("CREATE TABLE photos (id TEXT PRIMARY KEY, fingerprint TEXT NOT NULL, faces TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun loadFingerprints(): HashMap<String, String> {
        val result = HashMap<String, String>()
        var lastRowId = 0L
        while (true) {
            var count = 0
            readableDatabase.rawQuery(
                "SELECT rowid, id, fingerprint FROM photos WHERE rowid > ? ORDER BY rowid LIMIT 4000",
                arrayOf(lastRowId.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    lastRowId = cursor.getLong(0)
                    result[cursor.getString(1)] = cursor.getString(2)
                    count++
                }
            }
            if (count < 4000) break
        }
        return result
    }

    fun loadFaceRowsChunked(): LinkedHashMap<String, IndexedPhoto> {
        val result = LinkedHashMap<String, IndexedPhoto>()
        var lastRowId = 0L
        while (true) {
            var count = 0
            // Filter length(faces) > 2 in SQL so 0-face photos (empty BLOB or '[]') never enter CursorWindow.
            readableDatabase.rawQuery(
                "SELECT rowid, id, fingerprint, faces FROM photos WHERE rowid > ? AND length(faces) > 2 ORDER BY rowid LIMIT 400",
                arrayOf(lastRowId.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    lastRowId = cursor.getLong(0)
                    val id = cursor.getString(1)
                    val fp = cursor.getString(2)
                    val faces = decodeFacesColumn(cursor, 3)
                    if (faces.isNotEmpty()) {
                        result[id] = IndexedPhoto(fp, faces)
                    }
                    count++
                }
            }
            if (count < 400) break
        }
        return result
    }

    fun upsert(records: Map<String, IndexedPhoto>) {
        if (records.isEmpty()) return
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            val stmt = db.compileStatement("INSERT OR REPLACE INTO photos(id, fingerprint, faces) VALUES (?, ?, ?)")
            try {
                for ((id, photo) in records) {
                    stmt.bindString(1, id)
                    stmt.bindString(2, photo.fingerprint)
                    stmt.bindBlob(3, encodeFacesBinary(photo.faces))
                    stmt.executeInsert()
                }
            } finally {
                stmt.close()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun remove(ids: Set<String>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            val stmt = db.compileStatement("DELETE FROM photos WHERE id = ?")
            try {
                for (id in ids) {
                    stmt.bindString(1, id)
                    stmt.executeUpdateDelete()
                }
            } finally {
                stmt.close()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
