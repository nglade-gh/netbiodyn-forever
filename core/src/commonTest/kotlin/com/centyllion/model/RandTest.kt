package com.centyllion.model

import com.centyllion.expression.EvaluationException
import com.centyllion.expression.StringValue
import com.centyllion.expression.parseExpression
import com.centyllion.expression.v
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * `rand` : mêmes tirages pour une même graine, bornes entières incluses, et lois conformes à
 * leurs moments (moyenne et écart-type, tolérance large, sur quelques milliers de tirages).
 */
class RandTest {

    private fun evaluator(): NetbioDynEvaluator {
        val entity = Entity(id = 0, name = "A", movementProbability = 0.0)
        val model = EntityModel(name = "rand", entities = listOf(entity), behaviours = emptyList())
        val simulation = createSimulation(size = 10) { if (it == 55) 0 else -1 }
        val simulator = Simulator(model, simulation)
        val evaluator = NetbioDynEvaluator(simulator)
        evaluator.x = 5.v
        evaluator.y = 5.v
        evaluator.z = 0.v
        return evaluator
    }

    private fun NetbioDynEvaluator.draw(expression: String) = evaluate(expression.parseExpression())

    @Test
    fun theSameSeedGivesTheSameDraws() {
        val first = evaluator()
        val second = evaluator()
        repeat(20) {
            assertEquals(first.draw("rand()").float, second.draw("rand()").float)
        }
    }

    @Test
    fun anIntegerUniformIncludesBothBounds() {
        val evaluator = evaluator()
        val values = (1..600).map { evaluator.draw("""rand("int", "uniform", 1, 6)""").float.toInt() }
        assertTrue(values.all { it in 1..6 }, "les bornes sont incluses : $values")
        assertTrue(values.contains(1) && values.contains(6), "les deux bornes sortent : $values")
    }

    @Test
    fun aGaussianDrawHasTheAskedMoments() {
        val evaluator = evaluator()
        val values = (1..4000).map { evaluator.draw("""rand("double", "gauss", 10, 2)""").float.toDouble() }
        val mean = values.average()
        val deviation = kotlin.math.sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
        assertTrue(abs(mean - 10.0) < 0.2, "moyenne attendue 10, obtenue $mean")
        assertTrue(abs(deviation - 2.0) < 0.2, "écart-type attendu 2, obtenu $deviation")
    }

    @Test
    fun anExponentialDrawTakesItsRate() {
        val evaluator = evaluator()
        // le paramètre est le taux : moyenne = 1 / lambda
        val values = (1..4000).map { evaluator.draw("""rand("double", "exponential", 2)""").float.toDouble() }
        val mean = values.average()
        assertTrue(abs(mean - 0.5) < 0.05, "moyenne attendue 0,5 pour un taux de 2, obtenue $mean")
    }

    @Test
    fun aPoissonDrawAndABinomialDrawHaveTheAskeMeans() {
        val poisson = evaluator()
        val counts = (1..2000).map { poisson.draw("""rand("int", "poisson", 4)""").float.toDouble() }
        assertTrue(abs(counts.average() - 4.0) < 0.25, "moyenne de Poisson 4, obtenue ${counts.average()}")

        val binomial = evaluator()
        val successes = (1..2000).map { binomial.draw("""rand("int", "binomial", 10, 0.3)""").float.toDouble() }
        assertTrue(abs(successes.average() - 3.0) < 0.25, "moyenne de B(10, 0.3) = 3, obtenue ${successes.average()}")
    }

    @Test
    fun aBooleanIsABernoulliDraw() {
        val evaluator = evaluator()
        val trues = (1..2000).count { evaluator.draw("""rand("bool", "binomial", 0.3)""").boolean }
        assertTrue(abs(trues / 2000.0 - 0.3) < 0.05, "proportion attendue 0,3, obtenue ${trues / 2000.0}")
    }

    @Test
    fun bernoulliIsTheNameOfTheOneTrialBinomial() {
        val evaluator = evaluator()
        val trues = (1..2000).count { evaluator.draw("""rand("bool", "bernoulli", 0.3)""").boolean }
        assertTrue(abs(trues / 2000.0 - 0.3) < 0.05, "proportion attendue 0,3, obtenue ${trues / 2000.0}")
        assertFailsWith<EvaluationException> { evaluator.draw("""rand("int", "bernoulli", 0.3)""") }
    }

    @Test
    fun aStringIsDrawnFromTheAlphabet() {
        val evaluator = evaluator()
        val word = (evaluator.draw("""rand("string", 12, "ACGT")""") as StringValue).value
        assertEquals(12, word.length)
        assertTrue(word.all { it in "ACGT" }, "les symboles viennent de l'alphabet : $word")
    }

    @Test
    fun aFieldFormulaRefusesTheDraw() {
        // refus à la validation : le message est visible dans l'éditeur
        assertTrue(validateNumericFormula("rand()") != null, "un champ ne tire pas au hasard")
        // et refus à l'exécution, pour un modèle déjà enregistré
        assertFailsWith<EvaluationException> {
            FormulaFieldEvaluator(Field(name = "temperature"), "rand()", evaluator()).evaluateField(0f)
        }
    }

    @Test
    fun anUnknownDistributionOrTypeIsRefused() {
        val evaluator = evaluator()
        assertFailsWith<EvaluationException> { evaluator.draw("""rand("int", "cauchy", 1)""") }
        assertFailsWith<EvaluationException> { evaluator.draw("""rand("complex", "uniform", 0, 1)""") }
    }
}
