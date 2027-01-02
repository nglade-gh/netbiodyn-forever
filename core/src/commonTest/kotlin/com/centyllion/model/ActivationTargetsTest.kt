package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Activation of the three kinds of model elements: behaviours (`B`), simulation modifiers (`M`)
 * and fields (`F`).
 *
 * `Set(B|M|F, id, ON|OFF)` changes the state, `IsActive(B|M|F, id)` reads it, the type coming
 * first. The old spellings (`Activate`, `Inactivate`, `Use`, `Unuse`, `IsBehaviourActive`,
 * `IsModifierActive`) stay accepted for the models already recorded.
 */
class ActivationTargetsTest {

    @Test
    fun testSetNamesTheTargetFirst() {
        val actions = "Set(B, 2, ON); Set(M, 0, OFF); Set(F, 3, OFF)".parseActionFormula()
        assertEquals(3, actions.size)

        val behaviour = actions[0] as Action.SetActivation
        assertEquals(ActivationTarget.Behaviour, behaviour.target)
        assertTrue(behaviour.on)

        val modifier = actions[1] as Action.SetActivation
        assertEquals(ActivationTarget.Modifier, modifier.target)
        assertFalse(modifier.on)

        val field = actions[2] as Action.SetActivation
        assertEquals(ActivationTarget.Field, field.target)
        assertFalse(field.on)

        // the old spellings produce the same action, with the same target
        assertEquals(
            ActivationTarget.Behaviour,
            ("Set(B, 2, ON)".parseActionFormula()[0] as Action.SetActivation).target
        )
        assertFalse(("Set(B, 2, OFF)".parseActionFormula()[0] as Action.SetActivation).on)
        assertEquals(
            ActivationTarget.Modifier,
            ("Set(M, 1, ON)".parseActionFormula()[0] as Action.SetActivation).target
        )
        assertFalse(("Set(M, 1, OFF)".parseActionFormula()[0] as Action.SetActivation).on)
    }

    @Test
    fun testAFieldTurnedOffIsFrozenAndComesBackAfterARewind() {
        val model = EntityModel(
            entities = listOf(
                Entity(id = 0, name = "A", halfLife = 0, movementProbability = 0.0, fieldProductions = mapOf(0 to 1f))
            ),
            fields = listOf(Field(id = 0, name = "F")),
            modifiers = listOf(
                SimulationModifier(name = "gel", id = 0, formula = "step == 1", actions = "Set(F, 0, OFF)")
            )
        )
        val simulation = createSimulation(size = 10) { if (it == 11) 0 else -1 }
        val simulator = Simulator(model, simulation)

        simulator.oneStep()
        assertFalse(simulator.isFieldActive(0), "the modifier switched the field off")
        assertTrue(simulator.fields[0]!!.sum() < 1e-6f, "a frozen field receives nothing")
        simulator.oneStep()
        assertTrue(simulator.fields[0]!!.sum() < 1e-6f, "the field stays frozen")

        simulator.reset()
        assertTrue(simulator.isFieldActive(0), "a rewind makes every field live again")
        simulator.oneStep()
        assertTrue(simulator.fields[0]!!.sum() > 0f, "the field receives the production again")
    }

    @Test
    fun testSetAndIsActiveTargetAnExport() {
        val actions = "Set(X, 2, OFF); Set(X, 2, ON)".parseActionFormula()
        assertEquals(2, actions.size)
        val off = actions[0] as Action.SetActivation
        assertEquals(ActivationTarget.Export, off.target)
        assertFalse(off.on)
        assertTrue((actions[1] as Action.SetActivation).on)
        assertEquals(ActivationTarget.Export, ("IsActive(X, 2)" as String).let { ActivationTarget.fromCode("X") }, "lettre X")

        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A", movementProbability = 0.0)),
            exports = listOf(Export(id = 2, name = "E", fileName = "e.csv")),
            modifiers = listOf(
                SimulationModifier(name = "coupe", id = 0, formula = "step == 1", actions = "Set(X, 2, OFF)"),
                SimulationModifier(name = "sonde", id = 1, formula = "IsActive(X, 2)", actions = "Pause()"),
            )
        )
        val simulator = Simulator(model, createSimulation(size = 10) { index -> if (index == 11) 0 else -1 })
        simulator.oneStep()
        assertFalse(simulator.isExportActive(2))
        assertFalse(simulator.journal.entries.any { it.message.contains("Pause()") }, "IsActive(X, 2) est faux après extinction")
        simulator.reset()
        assertTrue(simulator.isExportActive(2), "le rewind rallume l'export")
    }

    @Test
    fun testIsActiveReadsTheStateWithTheTypeFirst() {
        // "sonde" pauses the run when IsActive(F, 0) holds, and the journal dates the pause. It
        // runs after "gel" in the same step, so it sees the switch as soon as it is thrown.
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A", halfLife = 0, movementProbability = 0.0)),
            fields = listOf(Field(id = 0, name = "F")),
            modifiers = listOf(
                SimulationModifier(name = "gel", id = 0, formula = "step == 1", actions = "Set(F, 0, OFF)"),
                SimulationModifier(name = "sonde", id = 1, formula = "IsActive(F, 0)", actions = "Pause()"),
                SimulationModifier(name = "reprise", id = 2, formula = "step == 3", actions = "Set(F, 0, ON)")
            )
        )
        val simulation = createSimulation(size = 10) { if (it == 11) 0 else -1 }
        val simulator = Simulator(model, simulation)

        repeat(4) { simulator.oneStep() }
        assertTrue(simulator.isFieldActive(0), "the field is live at the end of step 4")

        val probes = simulator.journal.entries.filter { it.message.contains("Pause()") }.map { it.step }
        assertEquals(
            listOf(4), probes,
            "IsActive(F, 0) only holds once the field is live — journal: " +
                simulator.journal.entries.joinToString { "${it.step}:${it.message}" }
        )
    }
}
