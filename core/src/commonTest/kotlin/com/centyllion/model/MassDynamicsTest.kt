package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Dynamique du modèle MASS de l'utilisateur, reconstruit à l'identique : masses de 20, prédation
 * d'un quart, division à 30, mort des proies sous 5.
 *
 * Ce test ne vérifie pas une formule isolée mais le **résultat** : après quelques dizaines de pas,
 * les prédateurs doivent s'être multipliés (division), les proies avoir diminué (prédation et
 * mort), et aucune masse ne doit être négative ou aberrante.
 */
class MassDynamicsTest {

    private fun model(): EntityModel {
        val prey = Entity(
            id = 0, name = "Proie", color = "hsv(120.0,0.6,0.8)",
            properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "20.0")),
            movementProbability = 0.8
        )
        val predator = Entity(
            id = 1, name = "Prédateur", color = "hsv(0.0,0.7,0.8)",
            properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "20.0")),
            movementProbability = 1.0, allowedDirection = Direction.entries.toSet()
        )

        val predation = Behaviour(
            name = "Prédation", mainReactiveId = 1, mainProductId = 1,
            reaction = listOf(Reaction(reactiveId = 0, productId = 0)),
            actions = """set("masse", product(1), get("masse", reactive(1)) + get("masse", reactive(2)) * 0.25); """ +
                """set("masse", product(2), get("masse", reactive(2)) * 0.75)"""
        )
        val division = Behaviour(
            name = "Division (prédateur)", mainReactiveId = 1, mainProductId = 1,
            formula = """get("masse", reactive(1)) >= 30.0""",
            reaction = listOf(Reaction(productId = 1)),
            actions = """set("masse", product(2), get("masse", reactive(1)) / 2.0); """ +
                """set("masse", product(1), get("masse", reactive(1)) / 2.0)"""
        )
        val death = Behaviour(
            name = "Mort (proie)", mainReactiveId = 1, mainProductId = 1,
            formula = """get("masse", reactive(2)) < 5.0""",
            reaction = listOf(Reaction(reactiveId = 0, productId = -1)),
            actions = """set("masse", product(1), get("masse", reactive(1)) + get("masse", reactive(2)))"""
        )
        return EntityModel(entities = listOf(prey, predator), behaviours = listOf(predation, division, death))
    }

    private fun count(simulator: Simulator, entity: Int) = simulator.agents.count { it == entity }

    @Test
    fun theModelFeedsAndDivides() {
        val simulator = Simulator(model(), createSimulation("Mass", size = 40) {
            when {
                it % 61 == 0 -> 1
                it % 11 == 3 -> 0
                else -> -1
            }
        })
        val preysAtStart = count(simulator, 0)
        val predatorsAtStart = count(simulator, 1)

        val trace = mutableListOf<String>()
        repeat(60) {
            simulator.oneStep()
            val masses = simulator.agents.indices
                .filter { simulator.agents[it] == 1 }
                .mapNotNull { (simulator.propertyValue(it, "masse") as? PropertyValue.Real)?.value }
            trace.add("pas ${simulator.step}: max ${masses.maxOrNull()} preds ${masses.size}")
        }
        repeat(140) { simulator.oneStep() }

        val preys = count(simulator, 0)
        val predators = count(simulator, 1)
        val masses = simulator.agents.indices.mapNotNull { index ->
            (simulator.propertyValue(index, "masse") as? PropertyValue.Real)?.value
        }
        val summary = trace.joinToString("; ") + " || proies $preysAtStart -> $preys, prédateurs $predatorsAtStart -> $predators, " +
            "masse min ${masses.minOrNull()} max ${masses.maxOrNull()}, pas ${simulator.step}"

        assertTrue(predators > predatorsAtStart, "les prédateurs doivent se multiplier — $summary")
        assertTrue(preys < preysAtStart, "les proies doivent diminuer — $summary")
        assertTrue(masses.all { it >= 0.0 }, "aucune masse négative — $summary")
        // dans ce modèle une proie ne fait que perdre : elle ne peut pas dépasser sa masse initiale
        val preyMasses = simulator.agents.indices.filter { simulator.agents[it] == 0 }
            .mapNotNull { (simulator.propertyValue(it, "masse") as? PropertyValue.Real)?.value }
        assertTrue(preyMasses.all { it <= 20.001 }, "aucune proie ne grossit — $summary")
        assertTrue(predators < 40 * 40 / 2, "la population doit rester bornée — $summary")
    }
}
