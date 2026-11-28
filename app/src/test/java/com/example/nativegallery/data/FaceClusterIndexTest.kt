package com.example.nativegallery.data

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class FaceClusterIndexTest {
    private fun pose(degrees: Double): FloatArray {
        val angle = Math.toRadians(degrees)
        return floatArrayOf(cos(angle).toFloat(), sin(angle).toFloat())
    }

    @Test fun laterPosesMatchMoreThanTheOriginalFace() {
        val index = FaceClusterIndex()
        index.add("one", "first", pose(0.0))
        index.add("two", "second", pose(45.0))
        index.add("three", "third", pose(65.0))
        assertEquals(1, index.clusters.size)
        assertEquals(setOf("one", "two", "three"), index.clusters.single().photoIds)
        assertEquals("first", index.clusters.single().key)
    }

    @Test fun ambiguousBridgeCannotCombinePreviouslySeparatePeople() {
        val index = FaceClusterIndex()
        index.add("one", "first", pose(0.0))
        index.add("two", "second", pose(80.0))
        assertEquals(2, index.clusters.size)
        index.add("three", "third", pose(40.0))
        assertEquals(2, index.clusters.size)
        assertEquals(setOf("one", "two"), index.clusters.flatMap { it.photoIds }.toSet())
    }

    @Test fun peopleAppearingTogetherRemainSeparateWhenAnotherFaceMatchesBoth() {
        val index = FaceClusterIndex()
        index.add("together", "first", pose(0.0))
        index.add("together", "second", pose(30.0))
        index.add("other", "third", pose(0.0))
        assertEquals(2, index.clusters.size)
        assertEquals(listOf(1, 2), index.clusters.map { it.photoIds.size }.sorted())
    }

    @Test fun weakLookalikeCannotJoinAnOtherwiseCleanGroup() {
        val index = FaceClusterIndex()
        index.add("one", "first", pose(0.0))
        index.add("weak", "weak", pose(58.0))
        assertEquals(2, index.clusters.size)
    }

    @Test fun gradualSampleDriftCannotPullAnUnrelatedAppearanceIntoTheGroup() {
        val index = FaceClusterIndex()
        listOf(0.0, 20.0, 40.0, 60.0, 80.0).forEachIndexed { i, angle -> index.add("photo-$i", "face-$i", pose(angle)) }
        assertEquals(2, index.clusters.size)
        assertEquals(false, index.clusters.any { "photo-0" in it.photoIds && "photo-4" in it.photoIds })
    }

    @Test fun unrelatedAndInvalidFacesDoNotJoinAGroup() {
        val index = FaceClusterIndex()
        index.add("one", "first", pose(0.0))
        index.add("two", "second", pose(180.0))
        index.add("zero", "zero", floatArrayOf(0f, 0f))
        index.add("invalid", "invalid", floatArrayOf(Float.NaN, 1f))
        assertEquals(2, index.clusters.size)
    }

    @Test fun supportedDuplicatePosesConsolidateButKeepAllFaceKeys() {
        val index = FaceClusterIndex()
        listOf(0.0, 60.0, 15.0, 45.0).forEachIndexed { i, angle -> index.add("photo-$i", "face-$i", pose(angle)) }
        assertEquals(2, index.clusters.size)
        index.consolidateDuplicates()
        assertEquals(1, index.clusters.size)
        assertEquals(setOf("photo-0", "photo-1", "photo-2", "photo-3"), index.clusters.single().photoIds)
        assertEquals(setOf("face-0", "face-1", "face-2", "face-3"), index.clusters.single().identityKeys)
    }

    @Test fun duplicateDetectionInOnePhotoDoesNotCreateAnotherPerson() {
        val index = FaceClusterIndex()
        index.add("photo", "first", pose(0.0))
        index.add("photo", "duplicate", pose(1.0))
        assertEquals(1, index.clusters.size)
        assertEquals(setOf("photo"), index.clusters.single().photoIds)
        assertEquals(setOf("first", "duplicate"), index.clusters.single().identityKeys)
    }

    @Test fun consolidationPreservesPeopleWhoAppearTogetherAndSeparatelyNamedPeople() {
        val together = FaceClusterIndex()
        together.add("shared", "first", pose(0.0))
        together.add("shared", "second", pose(30.0))
        together.add("a", "a", pose(0.0))
        together.add("b", "b", pose(30.0))
        together.consolidateDuplicates()
        assertEquals(2, together.clusters.size)

        val named = FaceClusterIndex()
        listOf(0.0, 60.0, 15.0, 45.0).forEachIndexed { i, angle -> named.add("photo-$i", "face-$i", pose(angle)) }
        named.consolidateDuplicates(setOf("face-0", "face-1"))
        assertEquals(2, named.clusters.size)
    }
}
