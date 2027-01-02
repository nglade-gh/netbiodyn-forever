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

    /** Prédation du modèle MASS : le prédateur prend un quart, la proie garde le reste. */
    private val predation =
        "set(\"masse\", product(1), get(\"masse\", reactive(1)) + get(\"masse\", reactive(2)) * 0.25); " +
                "set(\"masse\", product(2), get(\"masse\", reactive(2)) * 0.75)"

    /** Division du modèle MASS : un prédateur naît sur la case libre de la ligne de réaction. */
    private val division =
        "set(\"masse\", product(2), get(\"masse\", reactive(1)) / 2.0); " +
        "set(\"masse\", product(1), get(\"masse\", reactive(1)) / 2.0)"

    /** Mort du modèle MASS : le prédateur récupère ce qui reste de la proie. */
    private val death =
        "set(\"masse\", product(1), get(\"masse\", reactive(1)) + get(\"masse\", reactive(2)))"

    @Test
    fun predationActionsParse() {
        val actions = predation.parseActionFormula()
        assertEquals(2, actions.size, "deux écritures de masse")
        assertTrue(actions.all { it is Action.PropertySet })
    }

    @Test
    fun divisionActionsParse() {
        val actions = division.parseActionFormula()
        assertEquals(2, actions.size, "deux partages de masse")
        assertTrue(actions.all { it is Action.PropertySet })
        assertEquals(
            PropertyAddress.Product(2), (actions[0] as Action.PropertySet).address,
            "la première écriture vise le produit de la ligne de réaction"
        )
    }

    @Test
    fun deathActionsParse() {
        val actions = death.parseActionFormula()
        assertEquals(1, actions.size)
        assertEquals(PropertyAddress.Product(1), (actions.single() as Action.PropertySet).address)
    }

    @Test
    fun divisionConditionIsAccepted() {
        val condition = "get(\"masse\", reactive(1)) >= 30.0"
        // la condition d'un comportement est validée par la même analyse que l'éditeur
        val parsed = condition.parseExpression()
        assertTrue(parsed.inferType() == com.centyllion.expression.ExprType.Boolean)

        val dead = "get(\"masse\", reactive(2)) < 5.0".parseExpression()
        assertTrue(dead.inferType() == com.centyllion.expression.ExprType.Boolean)
    }

    /** Valeur réelle d'une propriété, lue dans le magasin du simulateur. */
    private fun Simulator.mass(index: Int): Double =
        (propertyValue(index, "masse") as? PropertyValue.Real)?.value
            ?: error("masse absente en $index : ${propertyValue(index, "masse")}")

    private fun massModel(division: Boolean = false): EntityModel {
        val mass = AgentProperty("masse", PropertyType.DOUBLE, "1.0")
        val prey = Entity(id = 0, name = "Proie", properties = listOf(mass), movementProbability = 0.0)
        val predator = Entity(id = 1, name = "Prédateur", properties = listOf(mass), movementProbability = 0.0)
        val predation = Behaviour(
            name = "Prédation", id = 0, mainReactiveId = 1, mainProductId = 1,
            reaction = listOf(Reaction(reactiveId = 0, productId = 0)), actions = predation
        )
        val behaviours = if (!division) listOf(predation) else listOf(
            predation,
            Behaviour(
                name = "Division (proie)", id = 1, mainReactiveId = 0, mainProductId = 0,
                formula = "get(\"masse\", 1) >= 2",
                actions = "AddProduct(0, 1, 0); set(\"masse\", product(1), get(\"masse\", reactive(1)) / 2); " +
                        "set(\"masse\", created(1), get(\"masse\", reactive(1)) / 2)"
            )
        )
        return EntityModel(entities = listOf(prey, predator), behaviours = behaviours)
    }
}
