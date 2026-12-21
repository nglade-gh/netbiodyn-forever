package com.centyllion.model

import com.centyllion.i18n.English
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Vérifie les modèles de départ des tutoriels ODE, EDP et Champ. */
class TutorialEquationModelsTest {

    private fun fill(system: EquationSystem, vararg rates: Pair<String, String>): EquationSystem {
        val map = rates.toMap()
        return system.copy(equations = system.equations.map { it.copy(rate = map[it.state] ?: it.rate) })
    }

    @Test
    fun oscillatorModelIsValidAndFollowsExternalValues() {
        val base = oscillatorTutorialModel()
        val model = base.model.copy(
            variables = listOf(
                GlobalVariable("omega", PropertyType.DOUBLE, OSCILLATOR_OMEGA),
                GlobalVariable("forcing", PropertyType.DOUBLE, OSCILLATOR_FORCING),
            ),
            equationSystems = base.model.equationSystems.map {
                fill(it, "position" to OSCILLATOR_POSITION_RATE, "velocity" to OSCILLATOR_VELOCITY_RATE)
            },
        )
        assertTrue(model.diagnose(English).isEmpty(), model.diagnose(English).joinToString { it.message })
        val simulation = createSimulation("osc", size = 10) { if (it == 55) 0 else -1 }
        val sim = Simulator(model, simulation)
        sim.oneStep()
        val position = (sim.propertyValue(55, "position") as PropertyValue.Real).value
        val velocity = (sim.propertyValue(55, "velocity") as PropertyValue.Real).value
        assertEquals(1.0, position, 1e-5, "position initiale conservee au premier pas")
        assertEquals(0.1 * (-4.0 + 0.6 * kotlin.math.sin(2.0)), velocity, 1e-5, "vitesse tiree par l'oscillateur force")
        sim.oneStep()
        val velocity2 = (sim.propertyValue(55, "velocity") as PropertyValue.Real).value
        assertTrue(abs(velocity2 - velocity) > 1e-4, "l'oscillateur evolue")
    }

    @Test
    fun turingModelStartsRandomEverywhereAndEvolves() {
        val base = turingTutorialModel()
        val model = base.model.copy(
            equationSystems = base.model.equationSystems.map {
                fill(it, "U" to TURING_U_RATE, "V" to TURING_V_RATE).copy(
                    initial = mapOf("U" to TURING_U_INITIAL, "V" to TURING_V_INITIAL)
                )
            },
        )
        assertTrue(model.diagnose(English).isEmpty(), model.diagnose(English).joinToString { it.message })
        val sim = Simulator(model, base.simulation)
        sim.oneStep()
        val u0 = sim.fields[0]!!.copyOf()
        val v0 = sim.fields[1]!!.copyOf()
        val u0Min = u0.min(); val u0Max = u0.max()
        assertTrue(u0Max - u0Min > 0.05f, "U est aleatoire partout")
        assertTrue(u0.all { it >= 0.1f && it <= 0.31f }, "U initial dans [0.1, 0.31]")
        assertTrue(v0.all { it >= 0.08f && it <= 0.29f }, "V initial dans [0.08, 0.29]")

        fun spread(values: FloatArray): Float {
            val mean = values.sum() / values.size
            return sqrt(values.sumOf { (it - mean) * (it - mean).toDouble() }.toFloat() / values.size)
        }
        val spreads = StringBuilder()
        for (step in 2..601) {
            sim.oneStep()
            if (step % 100 == 0) spreads.append("$step:${spread(sim.fields[0]!!)}/${spread(sim.fields[1]!!)} ")
        }
        println("TURING_SPREADS $spreads")
        assertTrue(sim.fields[0]!!.all { it in minField..1f })
        assertTrue(sim.fields[1]!!.all { it in minField..1f })
        assertTrue(spread(sim.fields[0]!!) > 0.02f, "le champ n'est plus uniforme")
    }

    @Test
    fun fieldEquationModelAddsRateToBuiltInDynamics() {
        val base = fieldEquationTutorialModel()
        val model = base.model.copy(
            equationSystems = base.model.equationSystems.map { fill(it, "wave" to CHAMP_RATE) }
        )
        assertTrue(model.diagnose(English).isEmpty(), model.diagnose(English).joinToString { it.message })
        val sim = Simulator(model, base.simulation)
        sim.oneStep()
        sim.oneStep()
        val values = sim.fields[0]!!
        assertTrue(values.all { it in minField..1f })
        assertTrue(values.max() - values.min() > 0.2f, "le gradient ondule")
    }
}
