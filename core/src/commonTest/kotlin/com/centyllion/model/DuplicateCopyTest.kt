package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Duplication of behaviours, modifiers, measures and geometries: the copy is an independent
 * element.
 *
 * Two things must hold together:
 *  - the copy name is `Nom_1`, then `Nom_2`, and a copy of a copy is `Nom_1_1`;
 *  - the copy gets its own uuid, so deleting or moving one copy never touches another.
 */
class DuplicateCopyTest {

    private fun modelWithThreeBehaviours() = EntityModel(
        behaviours = listOf(
            Behaviour(name = "Translation", id = 0),
            Behaviour(name = "Activation comportements", id = 1),
            Behaviour(name = "Capture", id = 2)
        )
    )

    private fun modelWithThreeModifiers() = EntityModel(
        modifiers = listOf(
            SimulationModifier(name = "NomMod", id = 0),
            SimulationModifier(name = "Autre", id = 1),
            SimulationModifier(name = "Troisieme", id = 2)
        )
    )

    @Test
    fun testBehaviourCopyNamesUseUnderscoreAndNextNumber() {
        val model = modelWithThreeBehaviours()
        val source = model.behaviours.first()

        val first = model.duplicateBehaviour(source)
        assertEquals("Translation_1", first.name)
        assertEquals(3, first.id)
        assertNotEquals(source.uuid, first.uuid, "a copy must not share the uuid of its source")

        val model2 = model.copy(behaviours = model.behaviours + first)
        val second = model2.duplicateBehaviour(source)
        assertEquals("Translation_2", second.name)
        assertEquals(4, second.id)
        assertNotEquals(first.uuid, second.uuid)

        val model3 = model2.copy(behaviours = model2.behaviours + second)
        val copyOfCopy = model3.duplicateBehaviour(first)
        assertEquals("Translation_1_1", copyOfCopy.name)
        assertEquals(5, copyOfCopy.id)
        assertNotEquals(first.uuid, copyOfCopy.uuid)
    }

    @Test
    fun testLegacyNamesWithSeveralParenthesesAreCleanedBeforeNumbering() {
        val model = EntityModel(
            behaviours = listOf(
                Behaviour(name = "Translation (2) (3)", id = 0),
                Behaviour(name = "Autre", id = 1)
            )
        )
        val copy = model.duplicateBehaviour(model.behaviours.first())
        assertEquals("Translation_1", copy.name)
        assertEquals(2, copy.id)
    }

    @Test
    fun testModifierCopyNamesUseUnderscoreAndNextNumber() {
        val model = modelWithThreeModifiers()
        val source = model.modifiers.first()

        val first = model.duplicateModifier(source)
        assertEquals("NomMod_1", first.name)
        assertEquals(3, first.id)
        assertNotEquals(source.uuid, first.uuid)

        val model2 = model.copy(modifiers = model.modifiers + first)
        val second = model2.duplicateModifier(source)
        assertEquals("NomMod_2", second.name)
        assertEquals(4, second.id)
        assertNotEquals(first.uuid, second.uuid)

        val model3 = model2.copy(modifiers = model2.modifiers + second)
        val copyOfCopy = model3.duplicateModifier(first)
        assertEquals("NomMod_1_1", copyOfCopy.name)
        assertEquals(5, copyOfCopy.id)
        assertNotEquals(first.uuid, copyOfCopy.uuid)
    }

    @Test
    fun testDroppingOneBehaviourCopyKeepsTheOther() {
        val model = modelWithThreeBehaviours()
        val source = model.behaviours.first()
        val copy = model.duplicateBehaviour(source)
        val withCopy = model.copy(behaviours = model.behaviours + copy)

        val withoutSource = withCopy.dropBehaviour(source)
        assertEquals(listOf("Activation comportements", "Capture", "Translation_1"),
            withoutSource.behaviours.map { it.name })

        val withoutCopy = withCopy.dropBehaviour(copy)
        assertTrue(withoutCopy.behaviours.contains(source), "the original must survive")
        assertEquals(3, withoutCopy.behaviours.size)
    }

    @Test
    fun testMeasureCopyNamesUseUnderscoreAndNextNumber() {
        val model = EntityModel(
            measures = listOf(
                Measure(id = 0, name = "Contour", shapes = listOf(MeasureShape.Point(1, 1))),
                Measure(id = 1, name = "Autre")
            )
        )
        val source = model.measures.first()

        val first = model.duplicateMeasure(source)
        assertEquals("Contour_1", first.name)
        assertEquals(2, first.id)
        assertNotEquals(source.uuid, first.uuid, "a copy must not share the uuid of its source")
        assertEquals(source.shapes, first.shapes, "a copy keeps the shapes of its source")

        val model2 = model.copy(measures = model.measures + first)
        val second = model2.duplicateMeasure(source)
        assertEquals("Contour_2", second.name)
        assertEquals(3, second.id)
        assertNotEquals(first.uuid, second.uuid)

        val model3 = model2.copy(measures = model2.measures + second)
        val copyOfCopy = model3.duplicateMeasure(first)
        assertEquals("Contour_1_1", copyOfCopy.name)
        assertEquals(4, copyOfCopy.id)
        assertNotEquals(first.uuid, copyOfCopy.uuid)
    }

    @Test
    fun testGeometryCopyNamesUseUnderscoreAndNextNumber() {
        val source = Geometry(
            id = 0, name = "Membrane",
            shapes = listOf(MeasureShape.Line(2, 0, 0, 4)),
            targets = listOf(BoundaryTarget.Agent(entity = 0, open = true)),
        )
        val model = EntityModel(geometries = listOf(source, Geometry(id = 1, name = "Autre")))

        val first = model.duplicateGeometry(source)
        assertEquals("Membrane_1", first.name)
        assertEquals(2, first.id)
        assertNotEquals(source.uuid, first.uuid)
        assertEquals(source.shapes, first.shapes, "a copy keeps the mask of its source")
        assertEquals(source.targets, first.targets, "a copy keeps the targets of its source")

        val model2 = model.copy(geometries = model.geometries + first)
        val second = model2.duplicateGeometry(source)
        assertEquals("Membrane_2", second.name)
        assertEquals(3, second.id)
        assertNotEquals(first.uuid, second.uuid)

        val model3 = model2.copy(geometries = model2.geometries + second)
        val copyOfCopy = model3.duplicateGeometry(first)
        assertEquals("Membrane_1_1", copyOfCopy.name)
        assertEquals(4, copyOfCopy.id)
        assertNotEquals(first.uuid, copyOfCopy.uuid)
    }

    @Test
    fun testDroppingOneMeasureCopyKeepsTheOther() {
        val model = EntityModel(
            measures = listOf(Measure(id = 0, name = "Contour"), Measure(id = 1, name = "Autre"))
        )
        val source = model.measures.first()
        val copy = model.duplicateMeasure(source)
        val withCopy = model.copy(measures = model.measures + copy)

        val withoutSource = withCopy.dropMeasure(source)
        assertTrue(withoutSource.measures.contains(copy), "the copy survives the deletion of its source")
        assertEquals(2, withoutSource.measures.size)
        val withoutCopy = withCopy.dropMeasure(copy)
        assertTrue(withoutCopy.measures.contains(source), "the original must survive")
        assertEquals(2, withoutCopy.measures.size)
    }

    @Test
    fun testDroppingOneGeometryCopyKeepsTheOther() {
        val model = EntityModel(
            geometries = listOf(Geometry(id = 0, name = "Membrane"), Geometry(id = 1, name = "Autre"))
        )
        val source = model.geometries.first()
        val copy = model.duplicateGeometry(source)
        val withCopy = model.copy(geometries = model.geometries + copy)

        val withoutSource = withCopy.dropGeometry(source)
        assertTrue(withoutSource.geometries.contains(copy), "the copy survives the deletion of its source")
        assertEquals(2, withoutSource.geometries.size)
        val withoutCopy = withCopy.dropGeometry(copy)
        assertTrue(withoutCopy.geometries.contains(source), "the original must survive")
        assertEquals(2, withoutCopy.geometries.size)
    }

    @Test
    fun testDroppingOneModifierCopyKeepsTheOther() {
        val model = modelWithThreeModifiers()
        val source = model.modifiers.first()
        val copy = model.duplicateModifier(source)
        val withCopy = model.copy(modifiers = model.modifiers + copy)

        val withoutSource = withCopy.dropModifier(source)
        assertEquals(listOf("Autre", "Troisieme", "NomMod_1"), withoutSource.modifiers.map { it.name })

        val withoutCopy = withCopy.dropModifier(copy)
        assertTrue(withoutCopy.modifiers.contains(source), "the original must survive")
        assertEquals(3, withoutCopy.modifiers.size)
    }
}
