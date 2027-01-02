package com.centyllion.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Profil de brosse, peinture des valeurs et remplissage avec obstacles. */
class FieldPaintingTest {

    @Test
    fun roundBrushUsesRadialProfileAndZeroEdgeWhenSoft() {
        val center = fieldBrushWeight(FieldBrushShape.Round, 0, 0, 5, 0.0)
        val middle = fieldBrushWeight(FieldBrushShape.Round, 1, 0, 5, 0.0)
        val edge = fieldBrushWeight(FieldBrushShape.Round, 2, 0, 5, 0.0)
        val outside = fieldBrushWeight(FieldBrushShape.Round, 3, 0, 5, 0.0)
        assertEquals(1.0, center)
        assertEquals(0.5, middle, 1e-9)
        assertEquals(0.0, edge)
        assertEquals(0.0, outside)
    }

    @Test
    fun hardnessMakesTheEdgeHardAndKeepsACentrePlateau() {
        assertEquals(1.0, fieldBrushWeight(FieldBrushShape.Round, 2, 0, 5, 1.0))
        assertEquals(1.0, fieldBrushWeight(FieldBrushShape.Round, 1, 0, 5, 0.5))
        assertEquals(0.0, fieldBrushWeight(FieldBrushShape.Round, 2, 0, 5, 0.5))
        assertEquals(2.0 / 3.0, fieldBrushWeight(FieldBrushShape.Round, 1, 0, 5, 0.25), 1e-9)
    }

    @Test
    fun squareBrushUsesChebyshevDistance() {
        assertEquals(1.0, fieldBrushWeight(FieldBrushShape.Square, 2, 2, 5, 1.0))
        // (2,2) est hors du disque mais au coin du carré de rayon 2 : bord doux nul
        assertEquals(0.0, fieldBrushWeight(FieldBrushShape.Square, 2, 2, 5, 0.0))
        assertEquals(0.5, fieldBrushWeight(FieldBrushShape.Square, 1, 1, 5, 0.0))
    }

    @Test
    fun pointAndStencilWeightsAreBinary() {
        assertEquals(1.0, fieldBrushWeight(FieldBrushShape.Point, 0, 0, 5, 0.0))
        assertEquals(0.0, fieldBrushWeight(FieldBrushShape.Point, 1, 0, 5, 0.0))
        assertEquals(1.0, fieldBrushWeight(FieldBrushShape.Stencil, 4, 4, 5, 0.0))
    }

    @Test
    fun paintReplacesBlendsAndAddClamps() {
        assertEquals(0.5f, paintedFieldValue(0.0f, 1.0, 0.5, FieldPaintEffect.Replace), 1e-6f)
        assertEquals(0.75f, paintedFieldValue(0.5f, 1.0, 0.5, FieldPaintEffect.Replace), 1e-6f)
        assertEquals(1.0f, paintedFieldValue(0.8f, 0.5, 1.0, FieldPaintEffect.Add), 1e-6f)
        assertEquals(minField, paintedFieldValue(0.4f, 1.0, 1.0, FieldPaintEffect.Replace, erasing = true), 1e-6f)
    }

    @Test
    fun floodFillCoversWholeGridOrStopsAtBlockedCells() {
        val all = floodFillCells(3, 3, 4) { false }
        assertEquals(9, all.size)

        val wall = BooleanArray(9)
        for (y in 0 until 3) wall[y * 3 + 1] = true
        val left = floodFillCells(3, 3, 3) { wall[it] }
        assertEquals(setOf(0, 3, 6), left.toSet())
        assertTrue(floodFillCells(3, 3, 1) { wall[it] }.isEmpty())
    }

    @Test
    fun initialRasterSurvivesStepAndResetAndCurrentPaintDoesNotChangeIt() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "F", speed = 0f, halfLife = 0))
        )
        val sim = Simulator(model, createSimulation(size = 5))
        val index = 2 * 5 + 2
        sim.setInitialFieldValue(0, index, 0.75f)
        assertEquals(0.75f, sim.field(0)[index], 1e-6f, "aperçu au pas 0")

        sim.oneStep()
        assertEquals(0.75f, sim.field(0)[index], 1e-6f, "le raster initial est appliqué au premier pas")

        sim.setCurrentFieldValue(0, 2 * 5 + 3, 0.4f)
        assertEquals(0.4f, sim.field(0)[2 * 5 + 3], 1e-6f)
        assertTrue(sim.fieldInitialSnapshot().single().cells.keys == setOf(index))
        assertEquals(minField, sim.initialFieldBaseValue(0, 2 * 5 + 3))

        sim.reset()
        assertEquals(0.75f, sim.field(0)[index], 1e-6f, "le rewind réapplique le raster")
        assertEquals(minField, sim.field(0)[2 * 5 + 3], 1e-6f)
    }

    @Test
    fun fieldInitialSerializesWithTheSimulationAndIsOmittedWhenEmpty() {
        val json = Json { ignoreUnknownKeys = true }
        val simulation = createSimulation(size = 5).copy(
            fieldInitial = listOf(FieldInitialCells(0, mapOf(7 to 0.6f)))
        )
        val encoded = json.encodeToString(Simulation.serializer(), simulation)
        assertTrue("fieldInitial" in encoded)
        val decoded = json.decodeFromString(Simulation.serializer(), encoded)
        assertEquals(simulation.fieldInitial, decoded.fieldInitial)

        val empty = json.encodeToString(Simulation.serializer(), createSimulation(size = 5))
        assertTrue("fieldInitial" !in empty)
    }

    @Test
    fun initialRasterIsRestoredFromSimulationData() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "F", speed = 0f, halfLife = 0))
        )
        val simulation = createSimulation(size = 5).copy(
            fieldInitial = listOf(FieldInitialCells(0, mapOf(7 to 0.6f)))
        )
        val sim = Simulator(model, simulation)
        assertEquals(0.6f, sim.field(0)[7], 1e-6f)
        assertEquals(listOf(FieldInitialCells(0, mapOf(7 to 0.6f))), sim.fieldInitialSnapshot())
    }
}
