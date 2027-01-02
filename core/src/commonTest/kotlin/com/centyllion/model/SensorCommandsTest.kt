package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Les commandes des modificateurs sur les capteurs : `AddSensor` / `EraseSensor`, le tirage au
 * hasard (`AddSensor(rect, id, sensor, N, …)`), le passage agents → capteurs (`Cut` puis
 * `PasteSensor(sensor, …)`) et l'inverse (`AsAgent(type, Paste(…))`). Voir MESURES.md §20.
 */
class SensorCommandsTest {

    private fun model(modifier: String, measures: List<Measure>) = EntityModel(
        name = "capteurs",
        entities = listOf(
            Entity(id = 0, name = "Proie", movementProbability = 0.0),
            Entity(id = 1, name = "Marqueur", movementProbability = 0.0),
        ),
        modifiers = listOf(
            SimulationModifier(id = 0, name = "m", formula = "", actions = modifier, probability = 1.0)
        ),
        measures = measures,
    )

    @Test
    fun sensorCommandsParseWithoutWithin() {
        assertNull(validateModifierActions("AddSensor(rect, 0, 0, 5, 0, 0, 4, 4); EraseSensor(world, 0, 0)"))
        assertNull(
            validateModifierActions(
                "Select(0, 0, 2, 2); CopySensor(); PasteSensor(0, 3, 3, true)"
            )
        )
        assertNull(validateModifierActions("SelectSensor(0, 0, 2, 2); CopySensor(); AsAgent(1, Paste(4, 4, true))"))
        // Within n'existe plus : les commandes capteur sont explicites
        val within = validateModifierActions("Within(S, { Show(0) })")
        assertNotNull(within)
        assertTrue(within.contains("Within no longer exists"), within)
        // les commandes capteur sont des méta-actions
        assertNotNull(validateActionFormula("AddSensor(rect, 0, 0, 5, 0, 0, 4, 4)"))
        // PasteSensor(sensor, x, y, overwrite) : quatre arguments
        assertNotNull(validateModifierActions("PasteSensor(50, 50, true)"))
    }

    /** Les commandes explicites s'écrivent sur plusieurs lignes. */
    @Test
    fun sensorCommandsAcceptMultilineGroups() {
        val text = "AddSensor(rect, 0, 0, 3, 0, 0, 9, 9);\nEraseSensor(world, 0, 0)"
        assertNull(validateModifierActions(text))
        val measure = Measure(id = 0, name = "s")
        val simulator = Simulator(model(text, listOf(measure)), createSimulation(size = 10) { -1 })
        simulator.oneStep()
        assertEquals(0, simulator.sensorMask(measure).count, "AddSensor puis EraseSensor : le masque est vidé")
    }

    @Test
    fun addRectDrawsRandomSensorCells() {
        val measure = Measure(id = 0, name = "s")
        val simulator = Simulator(
            model("AddSensor(rect, 0, 0, 4, 0, 0, 9, 9)", listOf(measure)),
            createSimulation(size = 10) { -1 }
        )
        simulator.oneStep()
        assertEquals(4, simulator.sensorMask(measure).count, "quatre capteurs tirés au hasard dans le carré")
    }

    @Test
    fun cutAgentsPastesThemAsSensors() {
        val measure = Measure(id = 0, name = "s")
        val simulation = createSimulation(size = 10) { index -> if (index == 11 || index == 12) 0 else -1 }
        val simulator = Simulator(
            model("Select(0, 0, 2, 2); Cut(); PasteSensor(0, 5, 5, true)", listOf(measure)),
            simulation
        )
        simulator.oneStep()
        assertEquals(-1, simulator.agents[11], "les agents coupés disparaissent")
        assertEquals(-1, simulator.agents[12])
        val mask = simulator.sensorMask(measure)
        assertEquals(2, mask.count)
        assertTrue(mask.contains(6 * 10 + 6), "case (6, 6) : collage du (1, 1) relatif")
        assertTrue(mask.contains(6 * 10 + 7), "case (7, 6)")
    }

    @Test
    fun asAgentPastesTheSensorClipboardAsAgents() {
        val measure = Measure(
            id = 0, name = "s",
            shapes = listOf(MeasureShape.Point(1, 1), MeasureShape.Point(3, 1))
        )
        val simulator = Simulator(
            model("SelectSensor(0, 0, 5, 5); CopySensor(); AsAgent(1, Paste(5, 5, true))", listOf(measure)),
            createSimulation(size = 10) { -1 }
        )
        simulator.oneStep()
        assertEquals(1, simulator.agents[6 * 10 + 6], "le capteur (1, 1) collé en (6, 6)")
        assertEquals(1, simulator.agents[6 * 10 + 8], "le capteur (3, 1) collé en (8, 6)")
        assertEquals(2, simulator.agents.count { it == 1 }, "deux marqueurs, pas plus")
    }
}
