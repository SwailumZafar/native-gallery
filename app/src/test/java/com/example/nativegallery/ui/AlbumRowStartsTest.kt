package com.example.nativegallery.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlbumRowStartsTest {
    @Test fun refreshAnchorMatchesEveryDensityAndPartialLastRow() {
        for (columns in 1..10) {
            for (count in listOf(0, 1, columns, columns + 1, 47, 301)) {
                val rows = AlbumRowStarts(count, columns)
                assertEquals((0 until count step columns).toList(), rows)
                assertNull(rows.getOrNull(rows.size))
            }
        }
    }

    @Test fun deepAnchorDoesNotRequireMaterializingAllPrecedingRows() {
        val rows = AlbumRowStarts(Int.MAX_VALUE, 4)
        assertEquals(536_870_912, rows.size)
        assertEquals(2_147_483_644, rows.last())
    }
}
