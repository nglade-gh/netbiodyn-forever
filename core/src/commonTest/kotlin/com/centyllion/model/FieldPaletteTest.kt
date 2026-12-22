package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FieldPaletteTest {

    @Test
    fun normalizationStretchesValuesBetweenMinAndMax() {
        assertEquals(0.0, normalizeFieldValue(0.05f, 0.05f, 0.65f), 1e-9)
        assertEquals(0.5, normalizeFieldValue(0.35f, 0.05f, 0.65f), 1e-9)
        assertEquals(1.0, normalizeFieldValue(0.65f, 0.05f, 0.65f), 1e-9)
        assertEquals(1.0, normalizeFieldValue(0.70f, 0.05f, 0.65f), 1e-9)
    }

    @Test
    fun constantOrEmptyRangeMapsToLowEndWithoutDivisionByZero() {
        assertEquals(0.0, normalizeFieldValue(0.3f, 0.3f, 0.3f), 1e-9)
        assertEquals(0.0, normalizeFieldValue(0.3f, 0.5f, 0.5f), 1e-9)
        assertEquals(0.0, normalizeFieldValue(Float.NaN, 0f, 1f), 1e-9)
    }

    @Test
    fun eachPaletteStartsAndEndsOnDistinctColorsAndStaysInRange() {
        for (palette in FieldPalette.entries) {
            val low = palette.colorAt(0.0)
            val mid = palette.colorAt(0.5)
            val high = palette.colorAt(1.0)
            assertTrue(low != high, "${palette.label}: min and max must differ")
            for (ratio in listOf(-0.5, 0.0, 0.25, 0.5, 0.75, 1.0, 1.5)) {
                val color = palette.colorAt(ratio)
                assertTrue(color in 0..0xFFFFFF, "${palette.label}: colour out of range at $ratio")
            }
            assertEquals(palette.colorAt(1.0), palette.colorAt(1.2), "${palette.label}: ratio is clamped")
            assertTrue(mid != low && mid != high, "${palette.label}: middle anchor must be interpolated")
        }
    }
}
