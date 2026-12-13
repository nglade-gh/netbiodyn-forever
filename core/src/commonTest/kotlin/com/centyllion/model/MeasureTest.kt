package com.centyllion.model

import com.centyllion.expression.parseExpression
import com.centyllion.expression.v
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Essai — une mesure de type zone : comptage, somme, densité, surface, et lecture depuis une
 * formule par `measure(id, "propriété")`.
 */
class MeasureTest {

    private fun zone() = Measure(
        id = 0,
        name = "Bordure",
        shapes = listOf(MeasureShape.Rect(0, 0, 4, 4)),
        properties = listOf(
            MeasureProperty("proies", MeasureOperation.COUNT, grain = 0),
            MeasureProperty("masse", MeasureOperation.SUM, property = "masse"),
            MeasureProperty("masse_moy", MeasureOperation.MEAN, property = "masse"),
            MeasureProperty("densite", MeasureOperation.DENSITY, grain = 0),
            MeasureProperty("surface", MeasureOperation.AREA),
        ),
    )

    private fun simulator(): Simulator {
        val grain = Grain(
            id = 0, name = "Proie", movementProbability = 0.0,
            properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "10")),
        )
        val model = GrainModel(
            name = "mesures", grains = listOf(grain), behaviours = emptyList(), measures = listOf(zone())
        )
        // deux proies dans le rectangle, une dehors (en (8, 8))
        val simulation = createSimulation(size = 10) { index ->
            when (index) {
                11 -> 0   // (1, 1)
                12 -> 0   // (2, 1)
                88 -> 0   // (8, 8)
                else -> -1
            }
        }
        val simulator = Simulator(model, simulation)
        simulator.setPropertyValue(11, "masse", PropertyValue.Real(10.0))
        simulator.setPropertyValue(12, "masse", PropertyValue.Real(20.0))
        simulator.setPropertyValue(88, "masse", PropertyValue.Real(99.0))
        return simulator
    }

    @Test
    fun theZoneCountsOnlyTheAgentsInsideIt() {
        val simulator = simulator()
        val measure = simulator.model.measures.first()
        assertEquals(2.0, measure.value(simulator, "proies"), "deux proies dans le rectangle")
    }

    @Test
    fun theZoneSumsAndAveragesThePropertiesInsideIt() {
        val simulator = simulator()
        val measure = simulator.model.measures.first()
        assertEquals(30.0, measure.value(simulator, "masse"), "10 + 20, la proie du dehors exclue")
        assertEquals(15.0, measure.value(simulator, "masse_moy"))
    }

    @Test
    fun theZoneKnowsItsDensityAndItsArea() {
        val simulator = simulator()
        val measure = simulator.model.measures.first()
        assertEquals(25.0, measure.value(simulator, "surface"), "un rectangle 5 x 5")
        assertEquals(2.0 / 25.0, measure.value(simulator, "densite"))
    }

    /**
     * Une formule lit le **dernier échantillon**, pas un calcul à la volée : avant le premier pas
     * il n'y a pas d'observation, donc 0, et l'échantillon du pas 1 décrit la fin du pas 1.
     */
    @Test
    fun aFormulaReadsTheLastSample() {
        val simulator = simulator()
        val evaluator = NetbioDynEvaluator(simulator)
        evaluator.x = 1.v
        evaluator.y = 1.v
        evaluator.z = 0.v
        assertEquals(0f, evaluator.evaluate("""measure(0, "proies")""".parseExpression()).float,
            "aucun échantillon avant le premier pas")

        simulator.oneStep()
        assertEquals(1, simulator.measureSampleStep, "l'échantillon est estampillé du pas terminé")
        assertEquals(2f, evaluator.evaluate("""measure(0, "proies")""".parseExpression()).float)
        assertEquals(25f,
            evaluator.evaluate("""measure("Bordure", "surface")""".parseExpression()).float,
            "la mesure se lit aussi par son nom")
    }
}
