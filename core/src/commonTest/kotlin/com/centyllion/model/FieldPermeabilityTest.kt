package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** Dynamique de base d'un champ : diffusion conservée et barrière des agents imperméables. */
class FieldPermeabilityTest {

    private fun enclosedModel(): Pair<Simulator, List<Int>> {
        val size = 7
        val agents = IntArray(size * size) { -1 }
        // anneau d'agents imperméables (perméabilité 0) autour d'un intérieur 3 x 3
        for (y in 1..5) for (x in 1..5) {
            if (x == 1 || x == 5 || y == 1 || y == 5) agents[y * size + x] = 0
        }
        val model = EntityModel(
            name = "permeability",
            entities = listOf(
                Entity(
                    id = 0, name = "Wall", color = "Violet",
                    movementProbability = 0.0, fieldPermeable = mapOf(0 to 0f)
                )
            ),
            fields = listOf(
                Field(id = 0, name = "Champ", color = "Orange", speed = 0.8f, halfLife = 0)
            )
        )
        val simulation = createSimulation("permeability", size = size) { agents[it] }
        val simulator = Simulator(model, simulation)
        val inside = (2..4).flatMap { y -> (2..4).map { x -> y * size + x } }
        for (index in inside) simulator.setCurrentFieldValue(0, index, 1f)
        return simulator to inside
    }

    @Test
    fun impermeableAgentsKeepFieldInsideAndStayEmpty() {
        val (simulator, inside) = enclosedModel()
        simulator.oneStep()
        val field = simulator.field(0)
        for (index in inside) {
            assertEquals(1f, field[index], 1e-5f, "field inside the impermeable box must be conserved")
        }
        for (index in field.indices) {
            if (index !in inside) {
                assertEquals(0f, field[index], 1e-5f, "field must not enter or cross impermeable agents")
            }
        }
    }

    @Test
    fun uniformFieldWithoutHalfLifeIsConservedAcrossAWholeStep() {
        val model = EntityModel(
            name = "conservation",
            fields = listOf(Field(id = 0, name = "Champ", color = "Orange", speed = 0.8f, halfLife = 0))
        )
        val simulation = createSimulation("conservation", size = 5) { -1 }
        val simulator = Simulator(model, simulation)
        for (index in 0 until simulation.dataSize) simulator.setCurrentFieldValue(0, index, 0.5f)
        simulator.oneStep()
        val field = simulator.field(0)
        for (index in field.indices) {
            assertEquals(0.5f, field[index], 1e-5f, "a uniform field with halfLife 0 stays constant")
        }
    }
}
