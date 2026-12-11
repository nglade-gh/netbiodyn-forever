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
}
