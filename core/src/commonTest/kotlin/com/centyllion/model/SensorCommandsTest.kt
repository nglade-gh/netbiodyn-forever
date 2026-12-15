package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Les commandes des modificateurs en portée capteur : `Within(S, { … })`, le tirage au hasard
 * (`AddRect(id, N, …)`), le passage agents → capteurs (`Cut` puis `Paste(id, …)`) et l'inverse
 * (`AsAgent(type, Paste(…))`). Voir MESURES.md §20.
 */
class SensorCommandsTest {

    private fun model(modifier: String, measures: List<Measure>) = GrainModel(
        name = "capteurs",
        grains = listOf(
            Grain(id = 0, name = "Proie", movementProbability = 0.0),
            Grain(id = 1, name = "Marqueur", movementProbability = 0.0),
        ),
        modifiers = listOf(
            SimulationModifier(id = 0, name = "m", formula = "", actions = modifier, probability = 1.0)
        ),
        measures = measures,
    )

    @Test
    fun withinSensorParsesItsDrawingVerbs() {
        assertNull(validateModifierActions("Within(S, { AddRect(0, 5, 0, 0, 4, 4); Erase(0) })"))
        assertNull(
            validateModifierActions(
                "Within(A, { Select(0, 0, 2, 2); Copy() }); Within(S, { Paste(0, 3, 3, true) })"
            )
        )
        assertNull(validateModifierActions("Within(S, { Select(0, 0, 2, 2); Copy() }); AsAgent(1, Paste(4, 4, true))"))
        // un verbe du monde des agents n'existe pas en portée capteur, et réciproquement
        assertNotNull(validateModifierActions("Within(S, { Show(0) })"))
        assertNotNull(validateModifierActions("Within(S, { SetField(0, 0, 0, 1) })"))
        // Paste(sensor, x, y, overwrite) : quatre arguments en portée capteur
        assertNotNull(validateModifierActions("Within(S, { Paste(50, 50, true) })"))
    }

    /** Un groupe s'écrit sur plusieurs lignes : le motif des appels doit traverser les sauts. */
    @Test
    fun withinAcceptsAMultiLineGroup() {
        val text = "Within(S, {\n  AddRect(0, 3, 0, 0, 9, 9);\n  Erase(0)\n})"
        assertNull(validateModifierActions(text))
        val measure = Measure(id = 0, name = "s")
        val simulator = Simulator(model(text, listOf(measure)), createSimulation(size = 10) { -1 })
        simulator.oneStep()
        assertEquals(0, simulator.sensorMask(measure).count, "AddRect puis Erase : le masque est vidé")
    }

    @Test
    fun addRectDrawsRandomSensorCells() {
        val measure = Measure(id = 0, name = "s")
        val simulator = Simulator(
            model("Within(S, { AddRect(0, 4, 0, 0, 9, 9) })", listOf(measure)),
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
            model("Select(0, 0, 2, 2); Cut(); Within(S, { Paste(0, 5, 5, true) })", listOf(measure)),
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
            model("Within(S, { Select(0, 0, 5, 5); Copy() }); AsAgent(1, Paste(5, 5, true))", listOf(measure)),
            createSimulation(size = 10) { -1 }
        )
        simulator.oneStep()
        assertEquals(1, simulator.agents[6 * 10 + 6], "le capteur (1, 1) collé en (6, 6)")
        assertEquals(1, simulator.agents[6 * 10 + 8], "le capteur (3, 1) collé en (8, 6)")
        assertEquals(2, simulator.agents.count { it == 1 }, "deux marqueurs, pas plus")
    }
}
