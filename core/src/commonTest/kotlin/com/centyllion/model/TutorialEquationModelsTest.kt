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

    private fun filledOscillator(): EntityModel {
        val base = oscillatorTutorialModel()
        return base.model.copy(
            equationSystems = base.model.equationSystems.map {
                fill(it,
                    "cyclin" to GOLDBETER_CYCLIN_RATE,
                    "cdk" to GOLDBETER_CDK_RATE,
                    "protease" to GOLDBETER_PROTEASE_RATE,
                )
            },
        )
    }

    @Test
    fun goldbeterModelIsValidAndCellsStartAtDifferentPhases() {
        val model = filledOscillator()
        assertTrue(model.diagnose(English).isEmpty(), model.diagnose(English).joinToString { it.message })
        val a = 0
        val b = 24 * OSCILLATOR_SIZE + 24
        val simulation = createSimulation("osc", size = OSCILLATOR_SIZE) { if (it == a || it == b) 0 else -1 }
        val sim = Simulator(model, simulation)
        sim.oneStep()
        fun value(index: Int, name: String) = (sim.propertyValue(index, name) as PropertyValue.Real).value
        assertTrue(abs(value(a, "cyclin") - value(b, "cyclin")) > 0.01, "cyclines initiales differentes")
        assertTrue(abs(value(a, "cdk") - value(b, "cdk")) > 0.01, "cdk initiaux differents")
        assertTrue(abs(value(a, "protease") - value(b, "protease")) > 0.01, "proteases initiales differentes")
        assertTrue(value(a, "cyclin") > 0.0 && value(a, "cdk") in 0.0..1.0 && value(a, "protease") in 0.0..1.0)
    }

    @Test
    fun goldbeterCellsOscillateWithTheSameRhythm() {
        val model = filledOscillator()
        val simulation = createSimulation("osc", size = OSCILLATOR_SIZE) { if (it == 0) 0 else -1 }
        val sim = Simulator(model, simulation)
        var minC = Double.MAX_VALUE
        var maxC = -Double.MAX_VALUE
        for (i in 0 until 130) {
            sim.oneStep()
            val c = (sim.propertyValue(0, "cyclin") as PropertyValue.Real).value
            minC = minOf(minC, c); maxC = maxOf(maxC, c)
            assertTrue(c >= 0.0 && c < 2.0, "cycline positive et bornee")
            val m = (sim.propertyValue(0, "cdk") as PropertyValue.Real).value
            val x = (sim.propertyValue(0, "protease") as PropertyValue.Real).value
            assertTrue(m in 0.0..1.0 && x in 0.0..1.0, "fractions bornees")
        }
        assertTrue(maxC - minC > 0.2, "la cycline oscille (plage ${maxC - minC})")
    }

    @Test
    fun cellsMoveWhenSpeedIsPositive() {
        val base = filledOscillator()
        val model = base.copy(entities = base.entities.map { it.copy(movementProbability = 1.0) }).withGeneratedBehaviours()
        assertTrue(model.behaviours.any { it.entityProxy?.kind == EntityProxyKind.MOVEMENT }, "comportement de mouvement genere")
        val sim = Simulator(model, createSimulation("osc", size = OSCILLATOR_SIZE) { if (it == 0) 0 else -1 })
        sim.oneStep()
        val moved = (0 until OSCILLATOR_SIZE * OSCILLATOR_SIZE).any { sim.idAtIndex(it) == 0 && it != 0 }
        assertTrue(moved, "la cellule se deplace")
    }

    @Test
    fun collisionMixesValuesOfTouchingCells() {
        val base = oscillatorTutorialModel()
        val collision = base.model.behaviours.first { it.name == "Collision" }
        val model = base.model.copy(
            entities = base.model.entities.map { it.copy(movementProbability = 0.0) },
            behaviours = listOf(collision),
            equationSystems = emptyList(),
        )
        assertTrue(model.diagnose(English).isEmpty(), model.diagnose(English).joinToString { it.message })
        val sim = Simulator(model, createSimulation("osc", size = OSCILLATOR_SIZE) {
            if (it == 0 || it == 1) 0 else -1
        })
        sim.setPropertyValue(0, "cyclin", PropertyValue.Real(0.1))
        sim.setPropertyValue(1, "cyclin", PropertyValue.Real(0.5))
        sim.setPropertyValue(0, "cdk", PropertyValue.Real(0.2))
        sim.setPropertyValue(1, "cdk", PropertyValue.Real(0.8))
        sim.oneStep()
        val c0 = (sim.propertyValue(0, "cyclin") as PropertyValue.Real).value
        val c1 = (sim.propertyValue(1, "cyclin") as PropertyValue.Real).value
        val m0 = (sim.propertyValue(0, "cdk") as PropertyValue.Real).value
        val m1 = (sim.propertyValue(1, "cdk") as PropertyValue.Real).value
        assertTrue(c0 > 0.1 && c0 < 0.5, "la premiere cycline change par contact ($c0)")
        assertTrue(c1 > 0.1 && c1 < 0.5, "la seconde cycline change par contact ($c1)")
        assertTrue(m0 > 0.2 && m0 < 0.8 && m1 > 0.2 && m1 < 0.8, "les cdk changent par contact")
    }

    @Test
    fun divisionCreatesADaughterAtCdkPeakAndRestartsBothCycles() {
        val model = filledOscillator()
        assertTrue(model.diagnose(English).isEmpty(), model.diagnose(English).joinToString { it.message })
        val centre = 12 * OSCILLATOR_SIZE + 12
        val sim = Simulator(model, createSimulation("osc", size = OSCILLATOR_SIZE) {
            if (it == centre) 0 else -1
        })
        var divisionStep = -1
        for (step in 1..160) {
            sim.oneStep()
            if ((sim.entitiesCounts()[0] ?: 0) > 1) {
                divisionStep = step
                break
            }
        }
        assertTrue(divisionStep > 0, "une cellule doit se diviser au pic de cdk")
        assertEquals(2, sim.entitiesCounts()[0] ?: 0)
        val cells = (0 until OSCILLATOR_SIZE * OSCILLATOR_SIZE).filter { sim.idAtIndex(it) == 0 }
        assertEquals(2, cells.size)
        cells.forEach { index ->
            val cdk = (sim.propertyValue(index, "cdk") as PropertyValue.Real).value
            val protease = (sim.propertyValue(index, "protease") as PropertyValue.Real).value
            val cyclin = (sim.propertyValue(index, "cyclin") as PropertyValue.Real).value
            assertTrue(cdk < 0.1 && protease < 0.1, "cdk et protease remis a un seuil bas apres division")
            assertTrue(cyclin > 0.0, "cycline positive dans chaque fille")
        }
        sim.oneStep()
        assertEquals(2, sim.entitiesCounts()[0] ?: 0, "pas de nouvelle division immediate")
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
