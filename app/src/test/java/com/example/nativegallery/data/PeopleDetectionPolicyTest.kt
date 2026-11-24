package com.example.nativegallery.data

import org.junit.Assert.*
import org.junit.Test

class PeopleDetectionPolicyTest {
    private fun face() = floatArrayOf(100f,100f,80f,100f,122f,130f,158f,130f,140f,153f,128f,174f,152f,174f,0.98f)
    @Test fun clearPlausibleFaceCanBeUsedForPeople() { assertTrue(usablePeopleDetection(face(),640,640)) }
    @Test fun uncertainTinyAndImplausibleCandidatesAreExcluded() {
        assertFalse(usablePeopleDetection(face().apply { this[14] = 0.91f },640,640))
        assertFalse(usablePeopleDetection(face().apply { this[2] = 10f; this[3] = 12f },640,640))
        assertFalse(usablePeopleDetection(face().apply { this[4] = -200f },640,640))
        assertFalse(usablePeopleDetection(face().apply { this[6] = this[4]; this[7] = this[5] },640,640))
        assertFalse(usablePeopleDetection(face().apply { this[8] = Float.NaN },640,640))
    }
}
