package com.centyllion.model

import com.centyllion.expression.constantNumberOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Méta-actions de peinture des champs : syntaxe (`SetField`/`AddField`/`EraseField` formes,
 * `FillField`), options nommées, exclusion des agents, et effet réel dans le simulateur.
 */
class FieldMetaActionsTest {

    // ---- parsing ----

    @Test
    fun shapesAndOptionsAreParsed() {
        val rect = "SetField(rect, 0, 2, 3, 8, 9, fill=false, hardness=0.25, force=0.5, exclude=All)"
            .parseModifierActions().single() as Action.FieldPaint
        assertEquals(FieldPaintShape.Rect, rect.shape)
        assertEquals(FieldPaintMode.Replace, rect.mode)
        assertEquals(2.0, rect.x1.constantNumberOrNull())
        assertEquals(8.0, rect.x2.constantNumberOrNull())
        assertEquals(9.0, rect.y2.constantNumberOrNull())
        assertFalse(rect.fill)
        assertEquals(0.25, rect.hardness.constantNumberOrNull())
        assertEquals(0.5, rect.force.constantNumberOrNull())
        assertTrue(rect.excludeAll)
        assertNull(rect.excludeEntity)

        val circle = "AddField(circle, 1, 10, 12, 5, fill=true, exclude=2)"
            .parseModifierActions().single() as Action.FieldPaint
        assertEquals(FieldPaintShape.Circle, circle.shape)
        assertEquals(FieldPaintMode.Add, circle.mode)
        assertEquals(1.0, circle.field?.constantNumberOrNull())
        assertEquals(10.0, circle.x1.constantNumberOrNull())
        assertEquals(12.0, circle.y1.constantNumberOrNull())
        assertEquals(5.0, circle.x2.constantNumberOrNull())
        assertFalse(circle.excludeAll)
        assertEquals(2.0, circle.excludeEntity?.constantNumberOrNull())

        val line = "EraseField(line, All, 0, 0, 12, 6, size=3, hardness=0.75, exclude=None)"
            .parseModifierActions().single() as Action.FieldPaint
        assertEquals(FieldPaintShape.Line, line.shape)
        assertEquals(FieldPaintMode.Erase, line.mode)
        assertNull(line.field, "All targets every field")
        assertEquals(3.0, line.size.constantNumberOrNull())
        assertEquals(0.75, line.hardness.constantNumberOrNull())

        val point = "SetField(point, 0, 4, 5, size=2, hardness=0, force=0.4)"
            .parseModifierActions().single() as Action.FieldPaint
        assertEquals(FieldPaintShape.Point, point.shape)
        assertEquals(2.0, point.size.constantNumberOrNull())

        val world = "SetField(world, 0, fill=false)".parseModifierActions().single() as Action.FieldPaint
        assertEquals(FieldPaintShape.World, world.shape)
        assertFalse(world.fill)

        val fill = "FillField(0, 5, 6, force=0.3, effect=Add, exclude=All)"
            .parseModifierActions().single() as Action.FieldFill
        assertEquals(5.0, fill.x.constantNumberOrNull())
        assertEquals(6.0, fill.y.constantNumberOrNull())
        assertEquals(0.3, fill.force.constantNumberOrNull()!!, 1e-6)
        assertTrue(fill.add)
        assertTrue(fill.excludeAll)

        val fillAll = "FillField(All, 5, 6)".parseModifierActions().single() as Action.FieldFill
        assertNull(fillAll.field)
        assertFalse(fillAll.add)
        assertFalse(fillAll.excludeAll)
    }

    @Test
    fun invalidOptionsAndArityAreRefused() {
        assertNotNull(validateModifierActions("SetField(rect, 0, 0, 0, 3, 3, hardness=2)"))
        assertNotNull(validateModifierActions("SetField(rect, 0, 0, 0, 3, 3, force=-0.1)"))
        assertNotNull(validateModifierActions("SetField(circle, 0, 2, 2, 3, size=2)"))
        assertNotNull(validateModifierActions("SetField(point, 0, 2, 2, fill=false)"))
        assertNotNull(validateModifierActions("SetField(rect, 0, 0, 0, 3, 3, effect=Add)"))
        assertNotNull(validateModifierActions("EraseField(rect, 0, 0, 0, 3, 3, force=1)"))
        assertNotNull(validateModifierActions("FillField(0, 2, 2, hardness=0.5)"))
        assertNotNull(validateModifierActions("FillField(0, 2, 2, effect=Erase)"))
        assertNotNull(validateModifierActions("SetField(rect, 0, 0, 0, 3, 3, hardness=0.5, hardness=0.2)"))
        assertNotNull(validateModifierActions("SetField(rect, 0, 0, 0, 3, 3, unknown=1)"))
        assertNotNull(validateModifierActions("SetField(point, 0, 2, 2, size=0)"))
        assertNotNull(validateModifierActions("SetField(point, 0, 2, 2, size=1.5)"))
        assertNotNull(validateModifierActions("SetField(rect, 0, 0, 0, 3)"))
        assertNotNull(validateModifierActions("FillField(0, 2)"))
        assertNotNull(validateModifierActions("SetField(rect, 0, 0, 0, 3, 3, 1)"))
    }

    @Test
    fun fieldMetaActionsAreRefusedInBehavioursAndCellSetFieldStaysCellAction() {
        for (formula in listOf(
            "SetField(rect, 0, 0, 0, 3, 3)",
            "AddField(circle, 0, 2, 2, 3)",
            "EraseField(line, 0, 0, 0, 3, 3)",
            "FillField(0, 2, 2)"
        )) {
            val error = validateActionFormula(formula)
            assertNotNull(error, formula)
            assertTrue(error.contains("meta-action"), "$formula -> $error")
        }
        // SetField(id, dx, dy, valeur) in a behaviour is still the cell action
        assertNull(validateActionFormula("SetField(0, 0, 0, 1)"))
        assertNotNull(validateModifierActions("SetField(0, 0, 0, 1)"))
        // AddField(id, dx, dy, delta) keeps the same split
        assertNull(validateActionFormula("AddField(0, 0, 0, 0.2)"))
        assertNotNull(validateModifierActions("AddField(0, 0, 0, 0.2)"))
    }

    // ---- geometry (same formulas as the view) ----

    @Test
    fun lineShapeIsContinuousAndThicknessUsesBresenhamStamps() {
        val thin = fieldShapeWeights(
            20, 12, FieldPaintShape.Line, 2, 2, 14, 8,
            size = 1, hardness = 1.0, fill = true
        )
        // Bresenham (2,2)->(14,8): 13 cells, no gap
        assertEquals(13, thin.size)
        val thick = fieldShapeWeights(
            20, 12, FieldPaintShape.Line, 2, 2, 14, 8,
            size = 3, hardness = 1.0, fill = true
        )
        assertTrue(thick.size > thin.size)
        for (index in thin.keys) assertTrue(thick.containsKey(index))
        assertTrue(thick.values.all { it == 1.0 })
    }

    @Test
    fun rectangleAndCircleFillFollowHardnessAndFillFlag() {
        val rect = fieldShapeWeights(
            10, 10, FieldPaintShape.Rect, 2, 2, 6, 6,
            size = 1, hardness = 0.0, fill = true
        )
        // centre of 5x5 square gets 1, border gets 0 and disappears from the weights
        assertEquals(1.0, rect[4 * 10 + 4])
        assertFalse(rect.containsKey(2 * 10 + 2))
        assertEquals(9, rect.size, "soft border cells have zero weight")

        val outline = fieldShapeWeights(
            10, 10, FieldPaintShape.Rect, 2, 2, 6, 6,
            size = 1, hardness = 0.0, fill = false
        )
        assertEquals(16, outline.size)
        assertTrue(outline.values.all { it == 1.0 })

        val disc = fieldShapeWeights(
            11, 11, FieldPaintShape.Circle, 5, 5, 3, 0,
            size = 1, hardness = 1.0, fill = true
        )
        assertEquals(29, disc.size, "radius 3 disc has 29 cells")
        val ring = fieldShapeWeights(
            11, 11, FieldPaintShape.Circle, 5, 5, 3, 0,
            size = 1, hardness = 1.0, fill = false
        )
        assertTrue(ring.size < disc.size)
        assertFalse(ring.containsKey(5 * 11 + 5))
    }

    @Test
    fun rectangleOutsideTheGridDropsItsOutsideCellsInsteadOfClamping() {
        // wholly outside the grid: nothing at all, not a clamped column/row at the edge
        assertTrue(
            fieldShapeWeights(
                10, 10, FieldPaintShape.Rect, -5, -5, -1, -1,
                size = 1, hardness = 1.0, fill = false
            ).isEmpty()
        )
        assertTrue(
            fieldShapeWeights(
                10, 10, FieldPaintShape.Rect, 12, 2, 15, 6,
                size = 1, hardness = 1.0, fill = true
            ).isEmpty()
        )
        // partly outside: only the visible cells of the true contour are kept (top and left
        // edges here); the right/bottom edges at 15 are dropped and the interior stays empty
        val outline = fieldShapeWeights(
            10, 10, FieldPaintShape.Rect, 8, 8, 15, 15,
            size = 1, hardness = 1.0, fill = false
        )
        assertEquals(setOf(8 * 10 + 8, 8 * 10 + 9, 9 * 10 + 8), outline.keys)
        assertFalse(outline.containsKey(9 * 10 + 9), "the clamped right edge must not be drawn")
        val filled = fieldShapeWeights(
            10, 10, FieldPaintShape.Rect, 8, 8, 15, 15,
            size = 1, hardness = 1.0, fill = true
        )
        assertEquals(setOf(8 * 10 + 8, 8 * 10 + 9, 9 * 10 + 8, 9 * 10 + 9), filled.keys)
    }

    // ---- runtime ----

    private fun twoFields(agents: (Int, Int) -> Int = { _, _ -> -1 }, actions: String = ""): Simulator {
        val size = 10
        val model = EntityModel(
            name = "field-meta",
            entities = listOf(
                Entity(id = 0, name = "Wall", color = "Violet", movementProbability = 0.0),
                Entity(id = 1, name = "Other", color = "SkyBlue", movementProbability = 0.0)
            ),
            fields = listOf(
                Field(id = 0, name = "Champ", color = "Orange", speed = 0f, halfLife = 0),
                Field(id = 1, name = "Champ 1", color = "Lime", speed = 0f, halfLife = 0)
            ),
            modifiers = listOf(
                SimulationModifier(name = "paint", id = 0, formula = "", actions = actions, probability = 1.0)
            )
        )
        val simulation = createSimulation("field-meta", size = size) { index ->
            agents(index % size, index / size)
        }
        return Simulator(model, simulation)
    }

    @Test
    fun setFieldRectReplacesAndExclusionSkipsAgentCells() {
        val simulator = twoFields({ x, y -> if (x == 3 && y == 3) 0 else -1 },
            "SetField(rect, 0, 2, 2, 4, 4, exclude=All)"
        )
        simulator.oneStep()
        val field = simulator.field(0)
        assertEquals(1f, field[2 * 10 + 2], 1e-5f)
        assertEquals(1f, field[4 * 10 + 4], 1e-5f)
        assertEquals(0f, field[3 * 10 + 3], 1e-5f, "an excluded agent cell is a mask")
        // the second field is not targeted
        assertEquals(0f, simulator.field(1)[2 * 10 + 2], 1e-5f)
    }

    @Test
    fun typedExclusionLeavesOtherAgentTypesPaintable() {
        val simulator = twoFields({ x, y -> if (x == 3 && y == 3) 0 else if (x == 4 && y == 4) 1 else -1 },
            "SetField(rect, 0, 2, 2, 4, 4, exclude=0)"
        )
        simulator.oneStep()
        val field = simulator.field(0)
        assertEquals(0f, field[3 * 10 + 3], 1e-5f, "type 0 excluded")
        assertEquals(1f, field[4 * 10 + 4], 1e-5f, "type 1 is painted")
    }

    @Test
    fun addFieldAccumulatesAndEraseFieldReturnsToZero() {
        val added = twoFields(actions = "AddField(point, 0, 2, 2, size=3, force=0.5, exclude=None)")
        // paint point at (2,2) with size 3: current 0.4 at centre -> 0.4 + 0.5 = 0.9
        added.setCurrentFieldValue(0, 2 * 10 + 2, 0.4f)
        added.oneStep()
        assertEquals(0.9f, added.field(0)[2 * 10 + 2], 1e-5f)
        assertTrue(added.field(0)[2 * 10 + 1] > 0f)

        val erased = twoFields(actions = "EraseField(rect, 0, 2, 2, 4, 4, fill=true, hardness=1)")
        for (y in 2..4) for (x in 2..4) erased.setCurrentFieldValue(0, y * 10 + x, 0.8f)
        erased.oneStep()
        for (y in 2..4) for (x in 2..4) {
            assertEquals(0f, erased.field(0)[y * 10 + x], 1e-5f)
        }
    }

    @Test
    fun fillFieldStopsAtExcludedAgentsAndTargetsAllFields() {
        // vertical agent wall between x=4 and x=5; fill from the left side stays left
        val simulator = twoFields(
            { x, y -> if (x == 5 && y in 0..9) 0 else -1 },
            "FillField(All, 2, 2, exclude=All)"
        )
        simulator.oneStep()
        for (fieldId in 0..1) {
            val field = simulator.field(fieldId)
            assertEquals(1f, field[2 * 10 + 2], 1e-5f)
            assertEquals(1f, field[8 * 10 + 1], 1e-5f)
            assertEquals(0f, field[2 * 10 + 5], 1e-5f, "the wall cell itself is never painted")
            assertEquals(0f, field[2 * 10 + 6], 1e-5f, "the right side is unreachable")
        }
    }

    @Test
    fun fillFieldAddEffectAddsForceAndWorldCanClearEverything() {
        val fill = twoFields(actions = "FillField(0, 2, 2, force=0.4, effect=Add)")
        fill.setCurrentFieldValue(0, 5 * 10 + 5, 0.3f)
        fill.oneStep()
        assertEquals(0.7f, fill.field(0)[5 * 10 + 5], 1e-5f)

        val clear = twoFields(actions = "EraseField(world, All, hardness=1, fill=true)")
        for (fieldId in 0..1) clear.setCurrentFieldValue(fieldId, 5 * 10 + 5, 0.8f)
        clear.oneStep()
        for (fieldId in 0..1) assertEquals(0f, clear.field(fieldId)[5 * 10 + 5], 1e-5f)
    }

    @Test
    fun circleLineAndPointOutsideTheGridPaintNothing() {
        assertTrue(
            fieldShapeWeights(
                10, 10, FieldPaintShape.Circle, -8, -8, 3, 0,
                size = 1, hardness = 1.0, fill = true
            ).isEmpty()
        )
        assertTrue(
            fieldShapeWeights(
                10, 10, FieldPaintShape.Line, -5, -5, -1, -1,
                size = 3, hardness = 1.0, fill = true
            ).isEmpty()
        )
        assertTrue(
            fieldShapeWeights(
                10, 10, FieldPaintShape.Point, 12, 12, 0, 0,
                size = 3, hardness = 1.0, fill = true
            ).isEmpty()
        )
    }

    @Test
    fun fillFieldTypedExclusionIsAWallAndOtherTypesAreFilled() {
        val simulator = twoFields(
            { x, y -> if (x == 5 && y == 5) 0 else if (x == 6 && y == 6) 1 else -1 },
            "FillField(0, 2, 2, exclude=0)"
        )
        simulator.oneStep()
        val field = simulator.field(0)
        assertEquals(0f, field[5 * 10 + 5], 1e-5f, "type 0 excluded cell is a wall")
        assertEquals(1f, field[6 * 10 + 6], 1e-5f, "type 1 is not excluded and is filled")
        assertEquals(1f, field[9 * 10 + 9], 1e-5f, "the fill goes around the isolated wall")
    }

    @Test
    fun noOpFieldPaintingsDoNotWriteAJournalEntry() {
        val excludedStart = twoFields(
            { x, y -> if (x == 2 && y == 2) 0 else -1 },
            "FillField(0, 2, 2, exclude=All)"
        )
        excludedStart.oneStep()
        assertEquals(0f, excludedStart.field(0)[5 * 10 + 5], 1e-5f)
        assertFalse(excludedStart.journal.entries.any { it.message.contains("FillField") })

        val outsideStart = twoFields(actions = "FillField(0, 100, 100)")
        outsideStart.oneStep()
        assertEquals(0f, outsideStart.field(0)[5 * 10 + 5], 1e-5f)
        assertFalse(outsideStart.journal.entries.any { it.message.contains("FillField") })

        val outsidePoint = twoFields(actions = "SetField(point, 0, -10, -10)")
        outsidePoint.oneStep()
        assertEquals(0f, outsidePoint.field(0)[0], 1e-5f)
        assertFalse(outsidePoint.journal.entries.any { it.message.contains("SetField") })

        val real = twoFields(actions = "SetField(point, 0, 2, 2)")
        real.oneStep()
        assertEquals(1f, real.field(0)[2 * 10 + 2], 1e-5f)
        assertTrue(real.journal.entries.any { it.message.contains("SetField") })
    }
}
