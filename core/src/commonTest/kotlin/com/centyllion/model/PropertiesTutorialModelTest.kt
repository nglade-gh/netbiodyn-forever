package com.centyllion.model

import com.centyllion.expression.inferType
import com.centyllion.expression.parseExpression
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Formules du tutoriel « masse et prédation ».
 *
 * Le tutoriel pose ces formules dans le modèle : elles doivent être acceptées par l'analyseur,
 * sans quoi le parcours livrerait un modèle qui ne tourne pas.
 */
class PropertiesTutorialModelTest {

    private val predation =
        "set(\"masse\", 2, get(\"masse\", 2) + get(\"masse\", 1) * 0.25); " +
                "set(\"masse\", 1, get(\"masse\", 1) * 0.75)"

    private val division =
        "Add(0, 1, 0); set(\"masse\", 1, 0, get(\"masse\", 1) / 2); set(\"masse\", 1, get(\"masse\", 1) / 2)"

    @Test
    fun predationActionsParse() {
        val actions = predation.parseActionFormula()
        assertEquals(2, actions.size, "deux écritures de masse")
        assertTrue(actions.all { it is Action.PropertySet })
    }

    @Test
    fun divisionActionsParse() {
        val actions = division.parseActionFormula()
        assertEquals(3, actions.size, "un ajout et deux partages de masse")
        assertTrue(actions[0] is Action.AddMany || actions[0] is Action.Add)
    }

    @Test
    fun divisionConditionIsAccepted() {
        val condition = "get(\"masse\", 1) >= 2"
        // la condition d'un comportement est validée par la même analyse que l'éditeur
        val parsed = condition.parseExpression()
        assertTrue(parsed.inferType() == com.centyllion.expression.ExprType.Boolean)
    }

    /** Valeur réelle d'une propriété, lue dans le magasin du simulateur. */
    private fun Simulator.mass(index: Int): Double =
        (propertyValue(index, "masse") as? PropertyValue.Real)?.value
            ?: error("masse absente en $index : ${propertyValue(index, "masse")}")

    private fun massModel(division: Boolean = false): GrainModel {
        val mass = AgentProperty("masse", PropertyType.DOUBLE, "1.0")
        val prey = Grain(id = 0, name = "Proie", properties = listOf(mass), movementProbability = 0.0)
        val predator = Grain(id = 1, name = "Prédateur", properties = listOf(mass), movementProbability = 0.0)
        val predation = Behaviour(
            name = "Prédation", id = 0, mainReactiveId = 1, mainProductId = 1,
            reaction = listOf(Reaction(reactiveId = 0, productId = 0)), actions = predation
        )
        val behaviours = if (!division) listOf(predation) else listOf(
            predation,
            Behaviour(
                name = "Division (proie)", id = 1, mainReactiveId = 0, mainProductId = 0,
                formula = "get(\"masse\", 1) >= 2",
                actions = "Add(0, 1, 0); set(\"masse\", 1, 0, get(\"masse\", 1) / 2); " +
                        "set(\"masse\", 1, get(\"masse\", 1) / 2)"
            )
        )
        return GrainModel(grains = listOf(prey, predator), behaviours = behaviours)
    }

    @Test
    fun predationTakesAQuarterOfThePreyMass() {
        // prédateur en (2,2) = 12, proie en (3,2) = 13 sur une grille de côté 5
        val simulator = Simulator(
            massModel(),
            createSimulation(size = 5) { if (it == 12) 1 else if (it == 13) 0 else -1 }
        )

        simulator.oneStep()

        assertEquals(0.75, simulator.mass(13), 1e-4, "la proie perd un quart de sa masse")
        assertEquals(1.25, simulator.mass(12), 1e-4, "le prédateur gagne ce quart")
    }

    @Test
    fun divisionHappensAtTwiceTheStartingMass() {
        val simulator = Simulator(
            massModel(division = true),
            createSimulation(size = 5) { if (it == 13) 0 else -1 }
        )
        // une proie déjà à 2 : elle doit se diviser
        simulator.setPropertyValue(13, "masse", PropertyValue.Real(2.0))

        val before = simulator.agents.count { it == 0 }
        simulator.oneStep()
        val after = simulator.agents.count { it == 0 }

        assertEquals(before + 1, after, "un voisin apparaît")
        assertEquals(1.0, simulator.mass(13), 1e-4, "la proie garde la moitié")
    }
}
