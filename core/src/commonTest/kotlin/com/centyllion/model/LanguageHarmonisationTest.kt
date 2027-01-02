package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Harmonisation du langage : formes explicites, id du monde, AddProduct, capteurs sans Within. */
class LanguageHarmonisationTest {

    private fun metaModel(actions: String, entities: Int = 1) = EntityModel(
        name = "lang",
        entities = (0 until entities).map { Entity(id = it, name = "G$it", movementProbability = 0.0) },
        modifiers = listOf(SimulationModifier(name = "m", id = 0, actions = actions, probability = 1.0)),
    )

    private fun empty(size: Int = 10) = createSimulation("lang", size = size) { -1 }

    @Test
    fun shapesAcceptBothWorldFormsAndShortcuts() {
        val short = "AddAgent(world, 0, 5)".parseModifierActions().single() as Action.AddMany
        assertNull(short.worldId)
        val explicit = "AddAgent(world, 0, 0, 5)".parseModifierActions().single() as Action.AddMany
        assertNotNull(explicit.worldId)
        assertTrue("AddAgent(r, 0, 1, 5, 0, 0, 4, 4)".parseModifierActions().single() is Action.AddRect)
        assertTrue("AddAgent(point, 0, 1, 2, 3)".parseModifierActions().single() is Action.AddPoint)
        assertTrue("AddAgent(line, 0, 1, 5, 0, 0, 4, 4)".parseModifierActions().single() is Action.DrawLine)
        assertTrue("EraseAgent(point, 0, 2, 3)".parseModifierActions().single() is Action.ErasePointAll)
        assertTrue("AddSensor(rect, 0, 0, 3, 0, 0, 4, 4)".parseModifierActions().single() is Action.SensorAddRect)
        assertTrue("SelectSensor(0, 0, 2, 2)".parseModifierActions().single() is Action.SensorGrid)
        assertTrue("PasteSensor(0, 1, 1, true)".parseModifierActions().single() is Action.SensorPaste)
        assertTrue("PasteAndFlushSensor(0, 1, 1, false)".parseModifierActions().single().let { it is Action.SensorPaste && it.flush })
    }

    @Test
    fun oldShapeNamesAndWithinAreRefused() {
        for (text in listOf(
            "AddRect(0, 1, 0, 0, 2, 2)", "AddCircle(0, 1, 0, 0, 2)",
            "DrawLine(0, 0, 0, 2, 2)", "EraseRect(0, 0, 2, 2)",
            "EraseCircle(0, 0, 2)", "Erase(0)", "Add(0, 1, 0)",
            "Within(S, { AddSensor(rect, 0, 0, 1, 0, 0, 2, 2) })"
        )) {
            val message = validateModifierActions(text) ?: validateActionFormula(text)
            assertNotNull(message, text)
            assertTrue(message.contains("no longer exists"), "$text -> $message")
        }
    }

    @Test
    fun addProductNeighbourhoodAddsUpToN() {
        val model = EntityModel(
            name = "near",
            entities = listOf(
                Entity(id = 0, name = "A", movementProbability = 0.0),
                Entity(id = 1, name = "B", movementProbability = 0.0),
            ),
            behaviours = listOf(
                Behaviour(
                    name = "B", formula = "count(0) >= 0", mainReactiveId = 0, mainProductId = 0,
                    id = 0, probability = 1.0, actions = "AddProduct(1, 9)"
                )
            ),
        )
        val simulation = createSimulation("near", size = 10) { if (it == 55) 0 else -1 }
        val simulator = Simulator(model, simulation)
        simulator.oneStep()
        assertEquals(8, simulator.agents.count { it == 1 }, "les 8 voisins vides reçoivent un agent B")
        assertEquals(0, simulator.agents[55], "A reste au centre")
    }

    @Test
    fun addProductFollowsBehaviourWalls() {
        fun run(walls: BoundaryConditions): Int {
            val model = EntityModel(
                name = "wall",
                entities = listOf(
                    Entity(id = 0, name = "A", movementProbability = 0.0),
                    Entity(id = 1, name = "B", movementProbability = 0.0),
                ),
                behaviours = listOf(
                    Behaviour(
                        name = "B", formula = "count(0) >= 0", mainReactiveId = 0, mainProductId = 0,
                        id = 0, probability = 1.0, actions = "AddProduct(1, -1, 0)",
                        boundaryConditions = walls,
                    )
                ),
            )
            val simulation = createSimulation("wall", size = 10) { if (it == 30) 0 else -1 }
            val simulator = Simulator(model, simulation)
            simulator.oneStep()
            return simulator.agents.count { it == 1 }
        }
        assertEquals(1, run(BoundaryConditions()), "paroi ouverte : la case (9, 0) est atteinte par repli torique")
        assertEquals(0, run(BoundaryConditions(left = false)), "paroi gauche fermée : la case au-delà n'est pas atteinte")
    }

    @Test
    fun worldShapeHonoursFillAndMetaShapesNeverWrap() {
        val border = Simulator(metaModel("AddAgent(world, 0, 100, false)"), empty())
        border.oneStep()
        assertEquals(36, border.agents.count { it >= 0 }, "le contour d'une grille 10x10 a 36 cases")
        assertEquals(-1, border.agents[5 * 10 + 5], "le centre reste vide")
        val point = Simulator(metaModel("AddAgent(point, 0, 0, -1, 5)"), empty())
        point.oneStep()
        assertEquals(0, point.agents.count { it >= 0 }, "hors grille : perdu, pas de repli")
    }

    @Test
    fun lineShapeDrawsAtMostN() {
        val simulator = Simulator(metaModel("AddAgent(line, 0, 0, 3, 0, 0, 9, 0)"), empty())
        simulator.oneStep()
        assertEquals(3, simulator.agents.count { it >= 0 }, "N limite le tirage sur la ligne")
        assertTrue((0 until 100).all { simulator.agents[it] < 0 || it < 10 }, "les agents restent sur la ligne y = 0")
    }

    @Test
    fun invalidWorldOrPointArgumentsStayVisible() {
        assertNotNull(validateModifierActions("AddAgent(rect, 0, 0, 10, 2, 2, 6)"))
        assertNotNull(validateModifierActions("AddAgent(point, 0, 0, 2)"))
        assertNull(validateModifierActions("AddAgent(point, 0, 0, 2, 3)"))
    }
}
