package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Reproduction du modèle de masses de l'utilisateur, dans le montage des autres tests de
 * propriétés : un agent A (poids 1.5) et un agent C (poids 5) voisins, la réaction de A
 * déclarant C comme deuxième réactif.
 *
 * `set("poids", 1, get("poids", 1) + get("poids", 2))` doit donner 6.5 à A : si A reste à 1.5,
 * c'est le chemin « deux réactifs » qui est en cause, pas la logique du modèle.
 */
class MassModelTest {

    private fun simulator(actions: String, withReaction: Boolean): Simulator =
        simulator(actions, if (withReaction) listOf(Reaction(reactiveId = 2, productId = 2)) else emptyList(), "step == 1", emptyList())

    private fun simulator(
        actions: String, reaction: List<Reaction>, formula: String, transfers: List<PropertyTransfer>
    ): Simulator {
        val model = GrainModel(
            grains = listOf(
                Grain(id = 0, name = "A", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "1.5"))),
                Grain(id = 2, name = "C", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "5")))
            ),
            behaviours = listOf(
                Behaviour(
                    name = "b", mainReactiveId = 0, mainProductId = 0, sourceReactive = 0,
                    formula = formula, actions = actions, probability = 1.0,
                    reaction = reaction, transfers = transfers
                )
            )
        )
        return Simulator(model, createSimulation(size = 10) { if (it == 0) 0 else if (it == 1) 2 else -1 })
    }

    private fun mass(simulator: Simulator, cell: Int) =
        (simulator.propertyValue(cell, "poids") as PropertyValue.Real).value

    @Test
    fun theMainAgentReadsItsOwnProperty() {
        // forme par décalage, la seule couverte par les tests existants
        val simulator = simulator("""set("poids", 0, 0, get("poids", 1, 0) + 1)""", withReaction = false)
        simulator.oneStep()
        assertEquals(6.0, mass(simulator, 0), 1e-9, "A reçoit 1.5 remplacé par 5 + 1")
    }

    @Test
    fun theMainAgentReadsTheSecondReactive() {
        val simulator = simulator("""set("poids", 1, get("poids", 1) + get("poids", 2))""", withReaction = true)
        simulator.oneStep()
        assertEquals(6.5, mass(simulator, 0), 1e-9, "réactif 2 = le voisin C (poids 5)")
    }

    /** Le modèle de l'utilisateur : formule vide et ligne « Propriétés » vide (`transfers: [{}]`). */
    @Test
    fun thePredationWorksWithoutFormulaAndWithAnEmptyTransfer() {
        val simulator = simulator(
            """set("poids", 1, get("poids", 1) + get("poids", 2))""",
            listOf(Reaction(reactiveId = 2, productId = 2)), "", listOf(PropertyTransfer())
        )
        simulator.oneStep()
        assertEquals(6.5, mass(simulator, 0), 1e-9, "formule vide : la réaction doit s'appliquer à chaque pas")
    }

    @Test
    fun theSecondReactiveReceivesAValue() {
        val simulator = simulator("""set("poids", 2, get("poids", 2) * 0.5)""", withReaction = true)
        simulator.oneStep()
        assertEquals(2.5, mass(simulator, 1), 1e-9, "le voisin C doit passer de 5 à 2.5")
    }
}
