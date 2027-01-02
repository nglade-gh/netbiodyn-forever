package com.centyllion.model

import com.centyllion.expression.EvaluationException
import com.centyllion.expression.VectorValue
import com.centyllion.expression.parseExpression
import com.centyllion.expression.v
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Opérations de base sur les vecteurs : somme, différence, produit par un scalaire dans les deux
 * sens, produit scalaire (`dot`) et produit vectoriel (`cross`).
 */
class VectorTest {

    private fun setup(): Pair<Simulator, com.centyllion.model.NetbioDynEvaluator> {
        val entity = Entity(
            id = 0, name = "V", movementProbability = 0.0,
            properties = listOf(
                AgentProperty("u", PropertyType.VECTOR3, "1, 0, 0"),
                AgentProperty("w", PropertyType.VECTOR3, "0, 1, 0"),
                AgentProperty("v", PropertyType.VECTOR2, "1, 2"),
            ),
        )
        val model = EntityModel(name = "vecteurs", entities = listOf(entity), behaviours = emptyList())
        val simulation = createSimulation(size = 10) { if (it == 55) 0 else -1 }
        val simulator = Simulator(model, simulation)
        simulator.setPropertyValue(55, "u", PropertyValue.Vector(listOf(1.0, 0.0, 0.0)))
        simulator.setPropertyValue(55, "w", PropertyValue.Vector(listOf(0.0, 1.0, 0.0)))
        simulator.setPropertyValue(55, "v", PropertyValue.Vector(listOf(1.0, 2.0)))
        val evaluator = NetbioDynEvaluator(simulator)
        evaluator.x = 5.v
        evaluator.y = 5.v
        evaluator.z = 0.v
        return simulator to evaluator
    }

    private fun value(expression: String): com.centyllion.expression.Value {
        val (_, evaluator) = setup()
        return evaluator.evaluate(expression.parseExpression())
    }

    @Test
    fun aVectorPropertyIsReadAsAVector() {
        val vector = value("""get("u")""")
        assertTrue(vector is VectorValue, "get sur une propriété vectorielle doit rendre un vecteur")
        assertEquals(listOf(1f, 0f, 0f), (vector as VectorValue).components)
    }

    @Test
    fun aScalarMultipliesAVectorInBothOrders() {
        assertEquals(listOf(2f, 4f), (value("""2 * get("v")""") as VectorValue).components)
        assertEquals(listOf(2f, 4f), (value("""get("v") * 2""") as VectorValue).components)
        assertEquals(listOf(0.5f, 1f), (value("""get("v") / 2""") as VectorValue).components)
    }

    @Test
    fun vectorsAddAndSubtract() {
        assertEquals(listOf(1f, 1f, 0f), (value("""get("u") + get("w")""") as VectorValue).components)
        assertEquals(listOf(1f, -1f, 0f), (value("""get("u") - get("w")""") as VectorValue).components)
    }

    @Test
    fun dotGivesTheScalarProduct() {
        assertEquals(0f, value("""dot(get("u"), get("w"))""").float)
        assertEquals(1f, value("""dot(get("u"), get("u"))""").float)
    }

    @Test
    fun crossGivesTheVectorProduct() {
        val product = value("""cross(get("u"), get("w"))""") as VectorValue
        assertEquals(listOf(0f, 0f, 1f), product.components)
    }

    @Test
    fun theDotOperatorIsTheScalarProduct() {
        assertEquals(0f, value("""get("u") . get("w")""").float)
        assertEquals(1f, value("""get("u") . get("u")""").float)
    }

    @Test
    fun theCaretOperatorIsTheVectorProduct() {
        val product = value("""get("u") ^ get("w")""") as VectorValue
        assertEquals(listOf(0f, 0f, 1f), product.components)
    }

    @Test
    fun theDotOperatorRefusesNumbers() {
        assertFailsWith<EvaluationException> { value("2 . 3") }
    }

    @Test
    fun multiplyingTwoVectorsIsRefusedWithTheRightRemedy() {
        val error = assertFailsWith<EvaluationException> { value("""get("u") * get("w")""") }
        assertTrue(
            (error.message ?: "").contains("dot") && (error.message ?: "").contains("cross"),
            "le message doit renvoyer vers dot et cross : ${error.message}"
        )
    }

    @Test
    fun crossRefusesTwoDimensionalVectors() {
        assertFailsWith<EvaluationException> { value("""cross(get("v"), get("v"))""") }
    }
}
