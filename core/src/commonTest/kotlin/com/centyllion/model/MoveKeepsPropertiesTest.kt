package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** Un agent qui se déplace doit emporter la valeur de ses propriétés. */
class MoveKeepsPropertiesTest {

    @Test
    fun aMovingAgentKeepsItsPropertyValues() {
        val model = EntityModel(
            entities = listOf(
                Entity(
                    id = 0, name = "P",
                    properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "7.5")),
                    movementProbability = 1.0
                )
            )
        )
        val simulator = Simulator(model, createSimulation(size = 10) { if (it == 0) 0 else -1 })
        assertEquals(7.5, (simulator.propertyValue(0, "masse") as PropertyValue.Real).value, 1e-9)

        simulator.oneStep()

        val position = simulator.agents.indexOfFirst { it == 0 }
        assertEquals(true, position >= 0, "l'agent a bougé, quelque part")
        assertEquals(
            7.5, (simulator.propertyValue(position, "masse") as PropertyValue.Real).value, 1e-9,
            "la masse doit suivre l'agent, trouvé en $position"
        )
    }
}
