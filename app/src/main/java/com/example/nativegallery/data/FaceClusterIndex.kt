package com.example.nativegallery.data

/** Bounded appearance samples cover changes in pose without retaining another copy of every face. */
internal class FaceClusterIndex {
    companion object {
        const val POLICY_VERSION = 4
        const val MIN_GROUP_PHOTOS = 2
    }
    internal class Cluster(val key: String, photoId: String, embedding: FloatArray) {
        val photoIds = linkedSetOf(photoId)
        val coverKeys = linkedSetOf(key)
        val identityKeys = linkedSetOf(key)
        private var sum = embedding.copyOf()
        var centroid = embedding
            private set
        private val samples = ArrayList<FloatArray>(6).apply { add(embedding) }

        fun score(embedding: FloatArray): Float {
            var best = normalizedFaceSimilarity(centroid, embedding)
            // A single unusual appearance must not pull an unrelated face into the group.
            if (best < 0.5f) return Float.NEGATIVE_INFINITY
            for (i in 0 until samples.size) {
                val s = normalizedFaceSimilarity(samples[i], embedding)
                if (s < 0.35f) return Float.NEGATIVE_INFINITY
                if (s > best) best = s
            }
            return best
        }

        fun add(photoId: String, embedding: FloatArray, faceKey: String? = null) {
            photoIds += photoId
            for (i in sum.indices) sum[i] += embedding[i]
            centroid = normalizeFaceVector(sum)
            addSample(embedding)
            faceKey?.let { identityKeys += it; addCover(it) }
        }

        fun retainFaceKey(faceKey: String) {
            identityKeys += faceKey
            addCover(faceKey)
        }

        fun duplicateSimilarity(other: Cluster): Float {
            if (photoIds.any { it in other.photoIds }) return Float.NEGATIVE_INFINITY
            val similarity = normalizedFaceSimilarity(centroid, other.centroid)
            if (similarity < 0.70f) return Float.NEGATIVE_INFINITY
            var strongest = Float.NEGATIVE_INFINITY
            for (sample in samples) {
                for (otherSample in other.samples) {
                    val score = normalizedFaceSimilarity(sample, otherSample)
                    if (score < 0.5f) return Float.NEGATIVE_INFINITY
                    strongest = maxOf(strongest, score)
                }
            }
            return if (strongest >= 0.86f) similarity else Float.NEGATIVE_INFINITY
        }

        private fun addCover(faceKey: String) {
            coverKeys += faceKey
            // Keep a bounded selection spanning the original and recent appearances.
            if (coverKeys.size > 8) coverKeys.remove(coverKeys.elementAt(1))
        }

        fun merge(other: Cluster) {
            photoIds += other.photoIds
            identityKeys += other.identityKeys
            for (i in sum.indices) sum[i] += other.sum[i]
            centroid = normalizeFaceVector(sum)
            for (i in 0 until other.samples.size) {
                addSample(other.samples[i])
            }
            other.coverKeys.forEach(::addCover)
        }

        private fun addSample(embedding: FloatArray) {
            for (i in 0 until samples.size) {
                if (normalizedFaceSimilarity(samples[i], embedding) > 0.98f) return
            }
            if (samples.size < 6) {
                samples.add(embedding)
                return
            }
            // Keep the original cover and replace a redundant appearance with a more distinct one.
            var redundantIdx = 1
            var maxSelfSimilarity = Float.NEGATIVE_INFINITY
            for (i in 1 until samples.size) {
                var peerMax = Float.NEGATIVE_INFINITY
                for (j in 0 until samples.size) {
                    if (j == i) continue
                    val sim = normalizedFaceSimilarity(samples[i], samples[j])
                    if (sim > peerMax) peerMax = sim
                }
                if (peerMax > maxSelfSimilarity) {
                    maxSelfSimilarity = peerMax
                    redundantIdx = i
                }
            }
            var newMax = Float.NEGATIVE_INFINITY
            for (i in 0 until samples.size) {
                val sim = normalizedFaceSimilarity(samples[i], embedding)
                if (sim > newMax) newMax = sim
            }
            if (newMax < maxSelfSimilarity) {
                samples[redundantIdx] = embedding
            }
        }
    }

    private val mutableClusters = mutableListOf<Cluster>()
    val clusters: List<Cluster> get() = mutableClusters

    fun clear() {
        mutableClusters.clear()
    }

    fun add(photoId: String, faceKey: String, vector: FloatArray) {
        if (vector.isEmpty()) return
        for (v in vector) {
            if (!v.isFinite()) return
        }
        val embedding = normalizeFaceVector(vector)
        var hasNonZero = false
        for (v in embedding) {
            if (v != 0f) {
                hasNonZero = true
                break
            }
        }
        if (!hasNonZero) return

        var bestCluster: Cluster? = null
        var bestScore = Float.NEGATIVE_INFINITY
        var matchClusters: MutableList<Cluster>? = null
        var matchScores: MutableList<Float>? = null

        for (i in 0 until mutableClusters.size) {
            val cluster = mutableClusters[i]
            if (photoId in cluster.photoIds) {
                // Repeated detections of the same face in one photo are one appearance.
                if (cluster.score(embedding) >= 0.985f) {
                    cluster.retainFaceKey(faceKey)
                    return
                }
                continue
            }
            val score = cluster.score(embedding)
            if (score >= 0.6f) {
                if (bestCluster == null) {
                    bestCluster = cluster
                    bestScore = score
                } else {
                    if (matchClusters == null) {
                        matchClusters = ArrayList(4)
                        matchScores = ArrayList(4)
                        matchClusters.add(bestCluster)
                        matchScores.add(bestScore)
                    }
                    matchClusters.add(cluster)
                    matchScores!!.add(score)
                    if (score > bestScore) {
                        bestCluster = cluster
                        bestScore = score
                    }
                }
            }
        }

        if (bestCluster == null) {
            mutableClusters += Cluster(faceKey, photoId, embedding)
            return
        }

        if (matchClusters == null) {
            bestCluster.add(photoId, embedding, faceKey)
            return
        }

        // Multiple clusters matched: sort indices descending by score to merge highest-scoring first.
        val order = IntArray(matchClusters.size) { it }
        val scores = matchScores!!
        for (i in 1 until order.size) {
            val idx = order[i]
            val sc = scores[idx]
            var j = i - 1
            while (j >= 0 && scores[order[j]] < sc) {
                order[j + 1] = order[j]
                j--
            }
            order[j + 1] = idx
        }

        val winner = matchClusters[order[0]]
        // An ambiguous face is not evidence that two identities are the same person.
        if (scores[order[0]] - scores[order[1]] < 0.06f) return
        val compatible = matchClusters.filter { candidate ->
            candidate !== winner && normalizedFaceSimilarity(winner.centroid, candidate.centroid) >= 0.65f
        }.toSet()
        winner.add(photoId, embedding, faceKey)
        // A new pose can connect two previously separate groups. People appearing together
        // cannot be merged, even if one embedding is unusually similar.
        for (k in 1 until order.size) {
            val candidate = matchClusters[order[k]]
            if (candidate !in compatible) continue
            var sharesPhoto = false
            for (pid in candidate.photoIds) {
                if (pid in winner.photoIds) {
                    sharesPhoto = true
                    break
                }
            }
            if (!sharesPhoto) {
                winner.merge(candidate)
                mutableClusters.remove(candidate)
            }
        }
    }

    /** Consolidate supported, mutually closest groups once cached vectors are assembled. */
    fun consolidateDuplicates(namedKeys: Set<String> = emptySet()) {
        val groups = mutableClusters.filter { it.photoIds.size >= MIN_GROUP_PHOTOS }
        val closest = IntArray(groups.size) { -1 }
        val scores = FloatArray(groups.size) { Float.NEGATIVE_INFINITY }
        for (left in groups.indices) {
            for (right in left + 1 until groups.size) {
                val first = groups[left]
                val second = groups[right]
                if (first.identityKeys.any { it in namedKeys } && second.identityKeys.any { it in namedKeys }) continue
                val similarity = first.duplicateSimilarity(second)
                if (similarity > scores[left]) { scores[left] = similarity; closest[left] = right }
                if (similarity > scores[right]) { scores[right] = similarity; closest[right] = left }
            }
        }
        for (left in groups.indices) {
            val right = closest[left]
            if (right <= left || closest[right] != left) continue
            groups[left].merge(groups[right])
            mutableClusters.remove(groups[right])
        }
    }
}
