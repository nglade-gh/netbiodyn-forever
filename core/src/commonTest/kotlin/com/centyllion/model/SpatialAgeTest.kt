package com.centyllion.model

import com.centyllion.expression.EvaluationException
import com.centyllion.expression.parseExpression
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Voisinage dans les conditions d'un comportement.
 *
 * - `age(dx, dy)` : âge de l'agent de la case au décalage `(dx, dy)`, offsets dans -1..1, case
 *   centrale `(0, 0)` comprise. `age(-1, 0)` est le voisin de gauche, `age(0, 1)` celui du bas.
 *   Une case vide (ou cachée par un mur fermé) n'a pas d'âge : la fonction rend 0.
 * - `ageAt(x, y)` : âge de l'agent de la case absolue `(x, y)`, coordonnées enroulées. C'est
 *   l'ancienne forme à deux arguments de `age`, renommée.
 * - `age(n)` : vue « réactifs », 1 = agent principal, 2 à N+1 = voisins des réactions.
 */
class SpatialAgeTest {

    private fun evaluator(ages: IntArray): NetbioDynEvaluator =
        NetbioDynEvaluator(null).apply {
            spatialAgesAllowed = true
            neighbourAges = ages
        }

    @Test
    fun testTheNineOffsetsAddressTheNineCells() {
        // index (dy + 1) * 3 + (dx + 1) : 0 = (-1, -1), 4 = (0, 0), 8 = (1, 1)
        val e = evaluator(IntArray(9) { it })
        assertEquals(0, e.evaluate("age(-1, -1)".parseExpression()).int)
        assertEquals(1, e.evaluate("age(0, -1)".parseExpression()).int)
        assertEquals(2, e.evaluate("age(1, -1)".parseExpression()).int)
        assertEquals(3, e.evaluate("age(-1, 0)".parseExpression()).int)
        assertEquals(4, e.evaluate("age(0, 0)".parseExpression()).int)
        assertEquals(5, e.evaluate("age(1, 0)".parseExpression()).int)
        assertEquals(6, e.evaluate("age(-1, 1)".parseExpression()).int)
        assertEquals(7, e.evaluate("age(0, 1)".parseExpression()).int)
        assertEquals(8, e.evaluate("age(1, 1)".parseExpression()).int)
    }

    @Test
    fun testAnEmptyCellReadsAsZero() {
        val e = evaluator(IntArray(9) { -1 })
        assertEquals(0, e.evaluate("age(0, 0)".parseExpression()).int)
        assertEquals(0, e.evaluate("age(1, 1)".parseExpression()).int)
    }

    @Test
    fun testOffsetsBeyondTheNeighbourhoodAreRefused() {
        val e = evaluator(IntArray(9) { 1 })
        assertTrue(assertFailsWith<EvaluationException> {
            e.evaluate("age(2, 0)".parseExpression())
        }.message!!.contains("age: dx must be -1, 0 or 1, got 2"))
        assertTrue(assertFailsWith<EvaluationException> {
            e.evaluate("age(0, -2)".parseExpression())
        }.message!!.contains("age: dy must be -1, 0 or 1, got -2"))
    }

    @Test
    fun testTheSpatialFormIsRefusedOutsideACondition() {
        // un simulateur existe, mais aucune case n'est en cours d'évaluation (formule de champ,
        // condition d'un modificateur) : la vue voisinage n'a pas de sens
        val model = EntityModel(entities = listOf(Entity(id = 0, name = "A")), behaviours = emptyList())
        val simulator = Simulator(model, createSimulation(size = 10) { -1 })
        val e = NetbioDynEvaluator(simulator)
        assertTrue(assertFailsWith<EvaluationException> {
            e.evaluate("age(1, 0)".parseExpression())
        }.message!!.contains("only available while a behaviour runs"))
    }

    @Test
    fun testValidationAcceptsTheSpatialForm() {
        // sans simulateur, la formule est en cours de validation : la valeur est ignorée
        assertEquals(0, NetbioDynEvaluator(null).evaluate("age(-1, 0)".parseExpression()).int)
        // et les contrôles statiques refusent les offsets hors bornes, l'arité, le mauvais contexte
        assertNull(validatePredicateFormula("age(1, 0) == 1"))
        assertNull(validatePredicateFormula("age(0, 0) == 3 && age(1) > 2"))
        assertTrue(validatePredicateFormula("age(2, 0) == 1")!!.contains("must be -1, 0 or 1"))
        assertNull(validatePredicateFormula("age(1) == 1"))
        assertTrue(validatePredicateFormula("age(1, 1, 1) == 1")!!.contains("1 argument"))
        assertTrue(validatePredicateFormula("ageAt(1) == 1")!!.contains("ageAt expects 2 arguments"))
        assertTrue(validateNumericFormula("age(1, 0)")!!.contains("only available in the condition of a behaviour"))
    }

    @Test
    fun testTheReactiveFormKeepsItsMeaning() {
        val e = evaluator(IntArray(9) { 9 })
        e.ages = listOf(7, 3)
        assertEquals(7, e.evaluate("age(1)".parseExpression()).int)
        assertEquals(3, e.evaluate("age(2)".parseExpression()).int)
        assertEquals(0, e.evaluate("age(9)".parseExpression()).int)
    }

    @Test
    fun testTheArityOfBothFormsIsChecked() {
        val e = evaluator(IntArray(9) { 1 })
        assertTrue(assertFailsWith<EvaluationException> {
            e.evaluate("age(1, 0, 1)".parseExpression())
        }.message!!.contains("1 argument"))
        assertTrue(assertFailsWith<EvaluationException> {
            e.evaluate("ageAt(1)".parseExpression())
        }.message!!.contains("ageAt expects 2 arguments"))
    }

    @Test
    fun testAbsoluteCoordinatesAreIgnoredDuringValidation() {
        // sans simulateur, la formule est en cours de validation : l'arité est vérifiée, la
        // lecture est ignorée (même règle que onAgent, qui répond faux dans ce cas)
        assertEquals(0, NetbioDynEvaluator(null).evaluate("ageAt(1, 2)".parseExpression()).int)
    }

    @Test
    fun testAgeAtReadsAnAbsoluteCell() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            behaviours = emptyList()
        )
        val simulation = createSimulation(size = 10) { if (it == 3 + 7 * 10) 0 else -1 }
        val simulator = Simulator(model, simulation)
        simulator.ages[3 + 7 * 10] = 42
        val e = NetbioDynEvaluator(simulator)
        assertEquals(42, e.evaluate("ageAt(3, 7)".parseExpression()).int)
        // enroulement torique : (13, 17) est la même case
        assertEquals(42, e.evaluate("ageAt(13, 17)".parseExpression()).int)
        assertEquals(0, e.evaluate("ageAt(0, 0)".parseExpression()).int)
    }

    @Test
    fun testTheCentreIsTheAgeOfTheMainAgent() {
        // « age(0, 0) == 3 » doit se déclencher au même pas que « age(1) == 3 »
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A"), Entity(id = 1, name = "B")),
            behaviours = listOf(
                Behaviour(name = "A->B at age 3", mainReactiveId = 0, mainProductId = 1,
                    sourceReactive = 0, formula = "age(0, 0) == 3", probability = 1.0)
            )
        )
        val simulation = createSimulation(size = 10) { if (it == 0) 0 else -1 }
        val simulator = Simulator(model, simulation)
        simulator.oneStep() // âge lu : 1
        simulator.oneStep() // âge lu : 2
        assertEquals(0, simulator.agents[0])
        simulator.oneStep() // âge lu : 3
        assertEquals(1, simulator.agents[0])
    }

    @Test
    fun testAnOffsetReadsTheNeighbourOfTheCell() {
        // A en (1, 1) ; au 2e appel A ajoute B en (2, 1) — soit le voisin de droite, (dx, dy) = (1, 0).
        // B a alors un pas de moins que A : « age(1, 0) == 2 » ne doit se déclencher qu'ensuite.
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A"), Entity(id = 1, name = "B"), Entity(id = 2, name = "C")),
            behaviours = listOf(
                Behaviour(name = "seed B", mainReactiveId = 0, mainProductId = 0, sourceReactive = 0,
                    formula = "step == 1", actions = "AddProduct(1, 1, 0)", probability = 1.0),
                Behaviour(name = "A->C when the right neighbour is 2", mainReactiveId = 0,
                    mainProductId = 2, sourceReactive = 0, formula = "age(1, 0) == 2", probability = 1.0)
            )
        )
        val simulation = createSimulation(size = 10) { if (it == 1 + 1 * 10) 0 else -1 }
        val simulator = Simulator(model, simulation)
        val right = 2 + 1 * 10
        simulator.oneStep() // appel 1 (step == 1) : B apparaît, âge 0
        assertEquals(1, simulator.agents[right])
        assertEquals(0, simulator.agents[1 + 1 * 10])
        simulator.oneStep() // appel 2 : B a l'âge 1
        assertEquals(0, simulator.agents[1 + 1 * 10])
        simulator.oneStep() // appel 3 : B a l'âge 2 -> A devient C
        assertEquals(2, simulator.agents[1 + 1 * 10])
    }
}
