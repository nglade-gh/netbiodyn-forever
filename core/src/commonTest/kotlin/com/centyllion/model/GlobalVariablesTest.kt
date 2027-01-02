package com.centyllion.model

import com.centyllion.expression.MatrixMath
import com.centyllion.expression.MatrixValue
import com.centyllion.expression.VectorValue
import com.centyllion.expression.matrixOf
import com.centyllion.expression.parseExpression
import com.centyllion.expression.v
import com.centyllion.expression.vectorOf
import com.centyllion.i18n.Locales
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Variables globales typées, matrices comme propriétés et calcul matriciel. */
class GlobalVariablesTest {

    @Test
    fun vectorAndMatrixInputsAcceptBothDelimiterFamilies() {
        assertEquals(PropertyValue.Vector(listOf(1.0, 2.0)), readDefault("[1, 2]", PropertyType.VECTOR2))
        assertEquals(PropertyValue.Vector(listOf(1.0, 2.0)), readDefault("(1, 2)", PropertyType.VECTOR2))
        assertEquals(PropertyValue.Vector(listOf(1.0, 2.0, 3.0)), readDefault("[1, 2, 3]", PropertyType.VECTOR3))
        assertEquals(PropertyValue.Vector(listOf(1.0, 2.0, 3.0)), readDefault("(1, 2, 3)", PropertyType.VECTOR3))
        assertEquals(
            PropertyValue.Matrix(2, 2, listOf(1.0, 2.0, 3.0, 4.0)),
            readDefault("[[1, 2], [3, 4]]", PropertyType.MATRIX2)
        )
        assertEquals(
            PropertyValue.Matrix(2, 2, listOf(1.0, 2.0, 3.0, 4.0)),
            readDefault("((1, 2), (3, 4))", PropertyType.MATRIX2)
        )
        val m3 = listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0)
        assertEquals(PropertyValue.Matrix(3, 3, m3), readDefault("[[1,2,3],[4,5,6],[7,8,9]]", PropertyType.MATRIX3))
        assertEquals(PropertyValue.Matrix(3, 3, m3), readDefault("((1,2,3),(4,5,6),(7,8,9))", PropertyType.MATRIX3))
        assertNull(readDefault("[[1, 2], [3, 4], [5, 6]]", PropertyType.MATRIX2))
        assertNull(readDefault("[[1, 2], [3]]", PropertyType.MATRIX2))
        assertTrue(defaultError("[1, 2, 3]", PropertyType.VECTOR2)!!.contains("[x, y]"))
        assertTrue(defaultError("[[1, 2]]", PropertyType.MATRIX2)!!.contains("[["))
    }

    @Test
    fun matrixArithmeticAndFunctions() {
        val m = matrixOf(2, 2, 1f, 2f, 3f, 4f)
        val id = matrixOf(2, 2, 1f, 0f, 0f, 1f)
        assertEquals(matrixOf(2, 2, 2f, 2f, 3f, 5f), m + id)
        assertEquals(matrixOf(2, 2, 0f, 2f, 3f, 3f), m - id)
        assertEquals(m, m * id)
        assertEquals(matrixOf(2, 2, 2f, 4f, 6f, 8f), 2.v * m)
        assertEquals(matrixOf(2, 2, 5f, 10f, 15f, 20f), m * 5.v)
        assertEquals(vectorOf(5f, 11f), m * vectorOf(1f, 2f))
        assertEquals(vectorOf(7f, 10f), vectorOf(1f, 2f) * m)
        assertEquals(0.0, MatrixMath.determinant(matrixOf(2, 2, 1f, 2f, 2f, 4f)))
        assertEquals(-2.0, MatrixMath.determinant(m))
        assertEquals(matrixOf(2, 2, 1f, 3f, 2f, 4f), MatrixMath.transpose(m))
        assertEquals(id, m * MatrixMath.inverse(m))
    }

    @Test
    fun globalVariableIsReadWrittenAndRestoredByRewind() {
        val model = EntityModel(
            name = "vars",
            variables = listOf(
                GlobalVariable("flag", PropertyType.BOOL, "true"),
                GlobalVariable("x", PropertyType.DOUBLE, "2"),
                GlobalVariable("v", PropertyType.VECTOR2, "[1, 2]")
            ),
            modifiers = listOf(
                SimulationModifier(
                    name = "inc", id = 0, probability = 1.0,
                    formula = "get(P, flag)",
                    actions = "set(P, x, get(P, x) + 1)"
                )
            )
        )
        val simulation = createSimulation("vars", size = 10) { -1 }
        val simulator = Simulator(model, simulation)
        assertEquals(2f.v, simulator.globalVariableValue("x"))
        simulator.oneStep()
        assertEquals(3f.v, simulator.globalVariableValue("x"))
        simulator.oneStep()
        assertEquals(4f.v, simulator.globalVariableValue("x"))
        simulator.reset()
        assertEquals(2f.v, simulator.globalVariableValue("x"))
    }

    @Test
    fun globalGetIsAvailableInBehaviourActionsAndMetaActions() {
        val parsed = "set(P, \"x\", 5)".parseActionFormula().single() as Action.SetVariable
        assertEquals("x", parsed.name)
        assertTrue("set(P, x, 5)".parseModifierActions().single() is Action.SetVariable)
        val model = EntityModel(
            name = "b",
            entities = listOf(Entity(id = 0, name = "A", movementProbability = 0.0)),
            variables = listOf(GlobalVariable("x", PropertyType.INT, "0")),
            behaviours = listOf(
                Behaviour(
                    name = "b", id = 0, probability = 1.0, mainReactiveId = 0, mainProductId = 0,
                    actions = "set(P, \"x\", get(P, \"x\") + 2)"
                )
            )
        )
        val simulator = Simulator(model, createSimulation("b", size = 10) { if (it == 55) 0 else -1 })
        simulator.oneStep()
        assertEquals(2.v, simulator.globalVariableValue("x"))
    }

    @Test
    fun globalVariablesAreValidatedAndTyped() {
        val model = EntityModel(
            name = "v",
            variables = listOf(
                GlobalVariable("x", PropertyType.DOUBLE, "1"),
                GlobalVariable("flag", PropertyType.BOOL, "true"),
                GlobalVariable("bad", PropertyType.UINT, "-1")
            )
        )
        assertNull(validatePredicateFormula("get(P, \"x\") > 0", variables = model.variables))
        assertNull(validatePredicateFormula("get(P, \"flag\")", variables = model.variables))
        assertNull(validatePredicateFormula("get(P, flag)", variables = model.variables), "le nom nu est accepté")
        assertNull(validatePredicateFormula("get(P, \"flag\") && get(P, \"x\") > 0", variables = model.variables))
        assertNotNull(validatePredicateFormula("get(P, \"absent\") > 0", variables = model.variables))
        assertNull(validateNumericFormula("get(P, \"x\") * 2", variables = model.variables))
        val messages = model.diagnose(Locales.default).map { it.message }
        assertTrue(messages.any { it.contains("Variable 'bad'") }, messages.toString())
        assertTrue(messages.any { it.contains("negative") }, messages.toString())
    }

    @Test
    fun matrixPropertyRoundTripsAndIsReadByEvaluator() {
        val entity = Entity(
            id = 0, name = "A",
            properties = listOf(
                AgentProperty("M", PropertyType.MATRIX2, "[[1, 2], [3, 4]]"),
                AgentProperty("V", PropertyType.VECTOR2, "[1, 2]")
            )
        )
        val model = EntityModel(
            name = "mat",
            entities = listOf(entity),
            variables = listOf(
                GlobalVariable("m", PropertyType.MATRIX2, "[[1, 0], [0, 2]]"),
                GlobalVariable("p", PropertyType.INT, "4")
            )
        )
        val simulation = createSimulation("mat", size = 10) { if (it == 55) 0 else -1 }
        val simulator = Simulator(model, simulation)
        assertEquals(PropertyValue.Matrix(2, 2, listOf(1.0, 2.0, 3.0, 4.0)), simulator.propertyValue(55, "M"))
        assertEquals(PropertyValue.Vector(listOf(1.0, 2.0)), simulator.propertyValue(55, "V"))
        val evaluator = createEvaluator(simulator)
        evaluator.x = 5.v; evaluator.y = 5.v
        assertEquals(MatrixValue(2, 2, listOf(1f, 0f, 0f, 2f)), evaluator.evaluate("get(P, \"m\")".parseExpression()))
        assertEquals(VectorValue(listOf(1f, 4f)), evaluator.evaluate("get(P, \"m\") * get(\"V\")".parseExpression()))
        val json = Json { encodeDefaults = false; ignoreUnknownKeys = true }
        val encoded = json.encodeToString(EntityModel.serializer(), model)
        assertTrue(encoded.contains("\"variables\""), encoded)
        val decoded = json.decodeFromString(EntityModel.serializer(), encoded)
        assertEquals(model.variables, decoded.variables)
        assertEquals(PropertyType.MATRIX2, decoded.entityForId(0)!!.property("M")!!.type)
    }
}
