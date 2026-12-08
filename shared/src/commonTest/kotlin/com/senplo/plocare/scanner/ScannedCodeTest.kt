package com.senplo.plocare.scanner

import kotlin.test.Test
import kotlin.test.assertEquals

class ScannedCodeTest {
    @Test
    fun codesAreOrderedNearestThePreviewCentreFirst() {
        val codes = listOf(
            ScannedCode("top-left", 10f, 10f),
            ScannedCode("centre", 105f, 95f),
            ScannedCode("right", 180f, 100f),
        )
        assertEquals(listOf("centre", "right", "top-left"), codes.nearestFirst(100f, 100f))
    }

    @Test
    fun aCodeWithoutABoxSortsLast() {
        val codes = listOf(
            ScannedCode("unknown", Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
            ScannedCode("far", 0f, 0f),
        )
        assertEquals(listOf("far", "unknown"), codes.nearestFirst(100f, 100f))
    }
}
