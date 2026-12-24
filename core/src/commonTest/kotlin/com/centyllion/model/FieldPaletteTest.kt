package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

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
    fun paletteLabelLookupIsCaseInsensitiveAndFallsBackToViridis() {
        assertEquals(FieldPalette.INFERNO, FieldPalette.fromLabel("Inferno"))
        assertEquals(FieldPalette.MAGMA, FieldPalette.fromLabel("magma"))
        assertEquals(FieldPalette.VIRIDIS, FieldPalette.fromLabel("unknown"))
        assertEquals(FieldPalette.VIRIDIS, FieldPalette.fromLabel(null))
    }

    @Test
    fun displayDefaultsSurviveGridReconciliationAndAreOmittedWhenDefault() {
        val settings = SimulationSettings(
            size = 25,
            displayProperty = "cyclin",
            displayOthers = true,
            renderMode = true,
            renderPalette = "Inferno"
        )
        val simulation = Simulation(name = "s", description = "", settings = settings).withSettingsFromGrid()
        assertEquals("cyclin", simulation.settings.displayProperty)
        assertTrue(simulation.settings.displayOthers)
        assertTrue(simulation.settings.renderMode)
        assertEquals("Inferno", simulation.settings.renderPalette)

        val omitted = Json { encodeDefaults = false }.encodeToString(
            Simulation.serializer(), Simulation(name = "s", description = "")
        )
        assertFalse(omitted.contains("displayProperty"))
        assertFalse(omitted.contains("displayOthers"))
        assertFalse(omitted.contains("renderMode"))
        assertFalse(omitted.contains("renderPalette"))
        assertFalse(omitted.contains("renderAgents"))
        assertTrue(SimulationSettings().renderAgents, "les agents sont affichés par défaut en mode Rendu")
    }

    @Test
    fun renderAgentsFalseIsEncodedAndDecoded() {
        val settings = SimulationSettings(size = 25, renderAgents = false)
        assertFalse(settings.renderAgents)
        val encoded = Json { encodeDefaults = false }.encodeToString(
            Simulation.serializer(), Simulation(name = "s", description = "", settings = settings)
        )
        assertTrue(encoded.contains("\"renderAgents\": false") || encoded.contains("\"renderAgents\":false"))
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString(Simulation.serializer(), encoded)
        assertFalse(decoded.settings.renderAgents)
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
