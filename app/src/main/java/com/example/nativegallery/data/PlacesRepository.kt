package com.example.nativegallery.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.location.Address
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.example.nativegallery.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class PhotoLocation(
    val latitude: Double,
    val longitude: Double,
    val placeName: String? = null
)

// A null read means the original metadata was unavailable. A successful read can have no GPS tag.
internal class PhotoLocationRead private constructor(val location: PhotoLocation?) {
    companion object {
        private val withoutCoordinates = PhotoLocationRead(null)
        fun from(location: PhotoLocation?): PhotoLocationRead = location?.let(::PhotoLocationRead) ?: withoutCoordinates
    }
}

data class PlaceCluster(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val media: List<MediaItem>,
    val coordinateLabel: String,
    val isManual: Boolean = false
) {
    val displayName: String get() = if (!isManual && name == coordinateLabel) "Saved photo location" else name
}

data class PlacesScanProgress(
    val clusters: List<PlaceCluster>,
    val scanned: Int,
    val total: Int,
    val geotaggedCount: Int,
    val pendingCount: Int = 0,
    val unavailableCount: Int = 0
)

private const val LEGACY_PLACES_PREFS = "places_geo_cache_v2"
private const val PLACES_DB_NAME = "places_geo_cache.db"

internal fun hasMediaLocationAccess(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun Uri.isMediaStoreUri(): Boolean = scheme == "content" && authority == MediaStore.AUTHORITY

internal fun canReadPhotoLocation(uri: Uri?, hasMediaLocationAccess: Boolean): Boolean =
    uri != null && (hasMediaLocationAccess || !uri.isMediaStoreUri())

class PlacesRepository private constructor(
    context: Context,
    private val persistentDatabase: Boolean
) {
    constructor(context: Context) : this(context, persistentDatabase = false)

    internal companion object {
        private const val KEY_LEGACY_MIGRATED = "__sqlite_migrated__"
        private val dbLock = Any()

        internal fun createPersistent(context: Context): PlacesRepository =
            PlacesRepository(context, persistentDatabase = true)
    }

    private val context = context.applicationContext ?: context
    private val appContext = this.context
    private val persistentHelper: PlacesDatabase? = if (persistentDatabase) PlacesDatabase(appContext) else null

    private inline fun <T> withDatabase(block: (PlacesDatabase) -> T): T {
        val helper = persistentHelper
        return if (helper != null) {
            block(helper)
        } else {
            PlacesDatabase(appContext).use(block)
        }
    }

    internal fun close() {
        synchronized(dbLock) {
            persistentHelper?.close()
        }
    }

    private fun cacheKey(item: MediaItem) = "${item.id}_${item.dateModifiedMillis}"

    private fun readAllLocations(allowCacheNegatives: Boolean): HashMap<String, PhotoLocation?> =
        synchronized(dbLock) {
            withDatabase { helper ->
                migrateLegacyPrefsIfNeededLocked(helper.writableDatabase)
                val result = hashMapOf<String, PhotoLocation?>()
                val selection = if (allowCacheNegatives) null else "has_loc = 1"
                helper.readableDatabase.query(
                    "locations",
                    arrayOf("cache_key", "has_loc", "lat", "lon", "place_name"),
                    selection,
                    null,
                    null,
                    null,
                    null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val key = cursor.getString(0)
                        val hasLoc = cursor.getInt(1) != 0
                        result[key] = if (hasLoc) {
                            PhotoLocation(
                                cursor.getDouble(2),
                                cursor.getDouble(3),
                                cursor.getString(4)?.takeIf { it.isNotBlank() }
                            )
                        } else {
                            null
                        }
                    }
                }
                result
            }
        }

    suspend fun scanPlaces(
        mediaItems: List<MediaItem>,
        allowCacheNegatives: Boolean = true,
        readUncachedPhotos: Boolean = true,
        resolveNames: Boolean = true,
        onProgress: suspend (PlacesScanProgress) -> Unit
    ): List<PlaceCluster> = withContext(Dispatchers.IO) {
        val photos = mediaItems.asSequence()
            .filter { !it.isVideo && canReadPhotoLocation(it.contentUri, allowCacheNegatives) }
            .distinctBy { it.id }
            .sortedByDescending { it.sortTimestampMillis }
            .toList()
        val total = photos.size
        if (total == 0) {
            onProgress(PlacesScanProgress(emptyList(), 0, 0, 0))
            return@withContext emptyList()
        }

        val cachedByKey = readAllLocations(allowCacheNegatives)
        if (!readUncachedPhotos && cachedByKey.isEmpty()) {
            onProgress(PlacesScanProgress(emptyList(), total, total, 0, pendingCount = total))
            return@withContext emptyList()
        }
        val cachedNames = readPlaceNames()
        val places = PlaceClusterAccumulator()
        var clusters = emptyList<PlaceCluster>()
        var lastPublishedCount = 0
        var lastPublishedAt = safeElapsedRealtimeMs() - 350L
        var pendingCount = 0
        var unavailableCount = 0
        val pendingWrites = mutableListOf<Pair<MediaItem, PhotoLocation?>>()

        for ((index, item) in photos.withIndex()) {
            ensureActive()
            val key = cacheKey(item)
            val loc: PhotoLocation? = if (cachedByKey.containsKey(key)) {
                cachedByKey[key]
            } else if (readUncachedPhotos) {
                PhotoAnalysisWork.awaitUiIdle()
                val read = extractLocation(item.contentUri)
                if (read == null) unavailableCount++
                if (read != null && (read.location != null || allowCacheNegatives)) {
                    pendingWrites += item to read.location
                }
                read?.location
            } else {
                pendingCount++
                null
            }

            if (loc != null) places.add(item, loc)
            if (pendingWrites.size >= 64) {
                saveLocationBatch(pendingWrites, allowCacheNegatives)
                pendingWrites.clear()
            }

            if (!readUncachedPhotos || index == total - 1) continue
            val now = safeElapsedRealtimeMs()
            if (now - lastPublishedAt >= 350L) {
                lastPublishedAt = now
                if (places.geotaggedCount != lastPublishedCount) {
                    clusters = places.snapshot(cachedNames)
                    lastPublishedCount = places.geotaggedCount
                }
                onProgress(PlacesScanProgress(clusters, index + 1, total, places.geotaggedCount,
                    pendingCount + total - index - 1, unavailableCount))
            }
        }

        saveLocationBatch(pendingWrites, allowCacheNegatives)
        val finished = PlacesScanProgress(places.snapshot(cachedNames), total, total, places.geotaggedCount,
            pendingCount, unavailableCount)
        onProgress(finished)
        // Cached locations also need names while the unified scan owns image reads.
        if (!resolveNames) return@withContext finished.clusters
        val namedClusters = resolvePlaceNames(finished.clusters) { named -> onProgress(finished.copy(clusters = named)) }
        if (namedClusters !== finished.clusters) {
            onProgress(finished.copy(clusters = namedClusters))
        }
        namedClusters
    }

    private fun readLocation(uri: Uri, allowMissing: Boolean): PhotoLocationRead? {
        val fromDescriptor = runCatching {
            appContext.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                extractLocationFromExif(ExifInterface(pfd.fileDescriptor), allowMissing)
            }
        }.getOrNull()
        return fromDescriptor ?: runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                extractLocationFromExif(ExifInterface(stream), allowMissing)
            }
        }.getOrNull()
    }

    internal fun preferredLocationUri(uri: Uri): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.isMediaStoreUri()) {
            return runCatching { MediaStore.setRequireOriginal(uri) }.getOrDefault(uri)
        }
        return uri
    }

    internal fun isOriginalLocationUri(source: Uri, opened: Uri): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !source.isMediaStoreUri() || source != opened

    internal fun extractLocationFromExif(exif: ExifInterface, allowMissing: Boolean): PhotoLocationRead? {
        val location = validPhotoLocation(exif.latLong)
        return if (location != null || allowMissing) PhotoLocationRead.from(location) else null
    }

    internal fun extractLocation(uri: Uri?): PhotoLocationRead? {
        if (uri == null || !canReadPhotoLocation(uri, hasMediaLocationAccess(appContext))) return null
        val preferred = preferredLocationUri(uri)
        return readLocation(preferred, allowMissing = isOriginalLocationUri(uri, preferred))
            ?: if (preferred != uri) readLocation(uri, allowMissing = false) else null
    }

    private fun validPhotoLocation(coords: DoubleArray?): PhotoLocation? =
        if (coords != null && coords.size >= 2 && coords[0] in -90.0..90.0 &&
            coords[1] in -180.0..180.0 && (coords[0] != 0.0 || coords[1] != 0.0)
        ) {
            PhotoLocation(coords[0], coords[1])
        } else {
            null
        }

    internal fun isCachedLocation(item: MediaItem, allowCacheNegatives: Boolean): Boolean =
        synchronized(dbLock) {
            withDatabase { helper ->
                migrateLegacyPrefsIfNeededLocked(helper.writableDatabase)
                val selection = if (allowCacheNegatives) {
                    "cache_key = ?"
                } else {
                    "cache_key = ? AND has_loc = 1"
                }
                helper.readableDatabase.query(
                    "locations",
                    arrayOf("has_loc"),
                    selection,
                    arrayOf(cacheKey(item)),
                    null,
                    null,
                    null
                ).use { cursor ->
                    cursor.moveToFirst()
                }
            }
        }

    internal fun cachedIds(mediaItems: List<MediaItem>, allowCacheNegatives: Boolean): Set<String> {
        if (mediaItems.isEmpty()) return emptySet()
        val keyToIds = hashMapOf<String, MutableList<String>>()
        for (item in mediaItems) {
            if (!item.isVideo && item.contentUri != null) {
                keyToIds.getOrPut(cacheKey(item)) { mutableListOf() }.add(item.id)
            }
        }
        if (keyToIds.isEmpty()) return emptySet()
        return synchronized(dbLock) {
            withDatabase { helper ->
                migrateLegacyPrefsIfNeededLocked(helper.writableDatabase)
                val matched = hashSetOf<String>()
                val selection = if (allowCacheNegatives) null else "has_loc = 1"
                helper.readableDatabase.query(
                    "locations",
                    arrayOf("cache_key"),
                    selection,
                    null,
                    null,
                    null,
                    null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val ids = keyToIds[cursor.getString(0)] ?: continue
                        matched.addAll(ids)
                    }
                }
                matched
            }
        }
    }

    internal fun saveLocationBatch(entries: List<Pair<MediaItem, PhotoLocation?>>, allowCacheNegatives: Boolean) {
        if (entries.isEmpty()) return
        synchronized(dbLock) {
            withDatabase { helper ->
                val db = helper.writableDatabase
                migrateLegacyPrefsIfNeededLocked(db)
                db.beginTransactionNonExclusive()
                try {
                    val stmt = db.compileStatement(
                        "INSERT OR REPLACE INTO locations(cache_key, has_loc, lat, lon, place_name) VALUES (?, ?, ?, ?, ?)"
                    )
                    val noLocation = db.compileStatement(
                        "INSERT OR IGNORE INTO locations(cache_key, has_loc, lat, lon) VALUES (?, 0, 0, 0)"
                    )
                    try {
                        for ((item, extracted) in entries) {
                            if (extracted != null) {
                                stmt.bindString(1, cacheKey(item))
                                stmt.bindLong(2, 1L)
                                stmt.bindDouble(3, extracted.latitude)
                                stmt.bindDouble(4, extracted.longitude)
                                val name = extracted.placeName
                                if (name != null) stmt.bindString(5, name) else stmt.bindNull(5)
                                stmt.executeInsert()
                            } else if (allowCacheNegatives) {
                                noLocation.bindString(1, cacheKey(item))
                                noLocation.executeInsert()
                            }
                        }
                    } finally {
                        noLocation.close()
                        stmt.close()
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }
    }

    internal fun cachedGeotaggedCount(mediaItems: List<MediaItem>): Int {
        val photos = mediaItems.filter { !it.isVideo && it.contentUri != null }
        if (photos.isEmpty()) return 0
        val targetKeys = hashSetOf<String>()
        for (item in photos) targetKeys.add(cacheKey(item))
        return synchronized(dbLock) {
            withDatabase { helper ->
                migrateLegacyPrefsIfNeededLocked(helper.writableDatabase)
                var count = 0
                helper.readableDatabase.query(
                    "locations",
                    arrayOf("cache_key"),
                    "has_loc = 1",
                    null,
                    null,
                    null,
                    null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        if (cursor.getString(0) in targetKeys) count++
                    }
                }
                count
            }
        }
    }

    private suspend fun resolvePlaceNames(clusters: List<PlaceCluster>,
        publishNames: suspend (List<PlaceCluster>) -> Unit): List<PlaceCluster> {
        val unresolved = clusters.filter { it.name == it.coordinateLabel || it.name.startsWith("Near ") }
        if (unresolved.isEmpty()) return clusters
        val names = linkedMapOf<String, String>()
        val offline = OfflinePlaceNames.labels(appContext, unresolved)
        for (cluster in unresolved) offline[cluster.id]?.let { names[placeNameKey(cluster.latitude, cluster.longitude)] = it }
        fun applyNames(): List<PlaceCluster> {
            var changed = false
            val result = clusters.map { cluster ->
                val name = names[placeNameKey(cluster.latitude, cluster.longitude)]
                if (name != null && name != cluster.name && cluster in unresolved) {
                    changed = true
                    cluster.copy(name = name)
                } else cluster
            }
            return if (changed) result else clusters
        }
        val offlineClusters = applyNames()
        if (offlineClusters !== clusters) {
            savePlaceNames(names.toList())
            publishNames(offlineClusters)
        }
        if (Geocoder.isPresent()) {
            val geocoder = Geocoder(appContext, Locale.getDefault())
            withTimeoutOrNull(6_000L) {
                for (cluster in unresolved.distinctBy { placeNameKey(it.latitude, it.longitude) }) {
                    val name = withTimeoutOrNull(1_500L) {
                        geocodePlaceName(geocoder, cluster.latitude, cluster.longitude)
                    }
                    if (name != null) names[placeNameKey(cluster.latitude, cluster.longitude)] = name
                }
            }
        }
        if (names.isEmpty()) return clusters
        savePlaceNames(names.toList())
        return applyNames()
    }

    private fun readPlaceNames(): Map<String, String> = synchronized(dbLock) {
        withDatabase { helper ->
            migrateLegacyPrefsIfNeededLocked(helper.writableDatabase)
            val result = hashMapOf<String, String>()
            helper.readableDatabase.query("place_names", arrayOf("geo_key", "name"), null, null, null, null, null)
                .use { cursor ->
                    while (cursor.moveToNext()) {
                        result[cursor.getString(0)] = cursor.getString(1)
                    }
                }
            result
        }
    }

    private fun savePlaceNames(entries: List<Pair<String, String>>) {
        synchronized(dbLock) {
            withDatabase { helper ->
                val db = helper.writableDatabase
                db.beginTransactionNonExclusive()
                try {
                    val stmt = db.compileStatement("INSERT OR REPLACE INTO place_names(geo_key, name) VALUES (?, ?)")
                    try {
                        for ((k, v) in entries) {
                            stmt.bindString(1, k)
                            stmt.bindString(2, v)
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
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun geocodePlaceName(geocoder: Geocoder, lat: Double, lon: Double): String? =
        suspendCancellableCoroutine { result ->
            fun complete(address: Address?) {
                if (!result.isActive) return
                val city = address?.locality ?: address?.subAdminArea ?: address?.adminArea
                val name = listOfNotNull(city, address?.countryName).filter { it.isNotBlank() }
                    .distinct().joinToString(", ").ifBlank { null }
                result.resume(name)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching {
                    geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) = complete(addresses.firstOrNull())
                        override fun onError(errorMessage: String?) = complete(null)
                    })
                }.onFailure { complete(null) }
            } else {
                Dispatchers.IO.dispatch(result.context, Runnable {
                    if (result.isActive) {
                        complete(runCatching { geocoder.getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull())
                    }
                })
            }
        }

    private fun migrateLegacyPrefsIfNeededLocked(db: SQLiteDatabase) {
        val prefs = context.getSharedPreferences(LEGACY_PLACES_PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_LEGACY_MIGRATED, false)) return
        val all = prefs.all
        if (all.isNotEmpty()) {
            db.beginTransactionNonExclusive()
            try {
                val locStmt = db.compileStatement(
                    "INSERT OR IGNORE INTO locations(cache_key, has_loc, lat, lon, place_name) VALUES (?, ?, ?, ?, ?)"
                )
                val nameStmt = db.compileStatement(
                    "INSERT OR IGNORE INTO place_names(geo_key, name) VALUES (?, ?)"
                )
                try {
                    for ((key, rawValue) in all) {
                        val value = rawValue as? String ?: continue
                        if (key.startsWith("geo_")) {
                            nameStmt.bindString(1, key)
                            nameStmt.bindString(2, value)
                            nameStmt.executeInsert()
                        } else if (value != "NONE") {
                            val parts = value.split("|")
                            val lat = parts.getOrNull(0)?.toDoubleOrNull()
                            val lon = parts.getOrNull(1)?.toDoubleOrNull()
                            val place = parts.getOrNull(2)?.takeIf { it.isNotBlank() }
                            if (lat != null && lon != null) {
                                locStmt.bindString(1, key)
                                locStmt.bindLong(2, 1L)
                                locStmt.bindDouble(3, lat)
                                locStmt.bindDouble(4, lon)
                                if (place != null) locStmt.bindString(5, place) else locStmt.bindNull(5)
                                locStmt.executeInsert()
                            }
                        }
                    }
                } finally {
                    locStmt.close()
                    nameStmt.close()
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            prefs.edit().clear().putBoolean(KEY_LEGACY_MIGRATED, true).apply()
        } else {
            prefs.edit().putBoolean(KEY_LEGACY_MIGRATED, true).apply()
        }
    }
}

private class PlacesDatabase(context: Context) : SQLiteOpenHelper(context, PLACES_DB_NAME, null, 2) {
    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS locations(" +
                "cache_key TEXT PRIMARY KEY, " +
                "has_loc INTEGER NOT NULL, " +
                "lat REAL NOT NULL, " +
                "lon REAL NOT NULL, " +
                "place_name TEXT)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_locations_has_loc ON locations(has_loc)")
        db.execSQL("CREATE TABLE IF NOT EXISTS place_names(geo_key TEXT PRIMARY KEY, name TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.delete("locations", "has_loc = 0", null)
    }
}

private fun placeNameKey(lat: Double, lon: Double): String = "geo_%.2f_%.2f".format(Locale.US, lat, lon)

internal fun wrapLongitude(lon: Double): Double = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0

/** Accepts photos in newest-first order so covers and pin IDs stay stable as a scan progresses. */
internal class PlaceClusterAccumulator {
    private class Group(item: MediaItem, location: PhotoLocation) {
        val id = "place:${item.id}"
        val media = mutableListOf(item)
        var name = location.placeName
        private val firstLongitude = location.longitude
        private var latitudeSum = location.latitude
        private var longitudeOffsetSum = 0.0
        val latitude get() = latitudeSum / media.size
        val longitude get() = wrapLongitude(firstLongitude + longitudeOffsetSum / media.size)

        fun add(item: MediaItem, location: PhotoLocation) {
            media += item
            latitudeSum += location.latitude
            longitudeOffsetSum += wrapLongitude(location.longitude - firstLongitude)
            if (name == null) name = location.placeName
        }
    }

    private val groups = mutableListOf<Group>()
    var geotaggedCount = 0
        private set

    fun add(item: MediaItem, location: PhotoLocation) {
        val group = groups.firstOrNull {
            haversineKm(it.latitude, it.longitude, location.latitude, location.longitude) <= 18.0
        }
        if (group == null) groups += Group(item, location) else group.add(item, location)
        geotaggedCount++
    }

    fun snapshot(cachedNames: Map<String, String>): List<PlaceCluster> =
        groups.sortedByDescending { it.media.size }.map { group ->
            val lat = group.latitude
            val lon = group.longitude
            val coordinates = formatCoordinate(lat, lon)
            PlaceCluster(group.id, group.name ?: cachedNames[placeNameKey(lat, lon)] ?: coordinates,
                lat, lon, group.media.toList(), coordinates)
        }
}

internal fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    val c = 2 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    return r * c
}

internal fun formatCoordinate(lat: Double, lon: Double): String {
    val latDir = if (lat >= 0) "N" else "S"
    val lonDir = if (lon >= 0) "E" else "W"
    return "%.2f° %s, %.2f° %s".format(Locale.US, abs(lat), latDir, abs(lon), lonDir)
}
