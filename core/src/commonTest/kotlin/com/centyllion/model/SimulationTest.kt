package com.centyllion.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SimulationTest {

    @Test
    fun testUpdatePlanSerialization() {
        val model = EntityModel(
            name = "Fourmis",
            description = "Agent bleus et rouges",
            updatePlan = SEQUENTIAL_UPDATE_PLAN
        )
        val simulation = Simulation.empty

        // Sequential is serialized in the model section
        val sequentialJson = Json.encodeToString(ModelAndSimulation.serializer(), ModelAndSimulation(model, simulation))
        assertTrue(sequentialJson.contains("\"updatePlan\":\"Sequential\""), "Sequential plan should be serialized")

        // Parallel (default) is not serialized
        val parallelJson = Json.encodeToString(
            ModelAndSimulation.serializer(),
            ModelAndSimulation(model.copy(updatePlan = PARALLEL_UPDATE_PLAN), simulation)
        )
        assertFalse(parallelJson.contains("updatePlan"), "Parallel plan should not be serialized")

        // Loading applies the plan to the simulation
        val loaded = Json.decodeFromString(ModelAndSimulation.serializer(), sequentialJson).applyUpdatePlan()
        assertTrue(loaded.model.isSequentialUpdate)
        assertFalse(loaded.simulation.parallelUpdate)
    }

    @Test
    fun testBugSimpleOne2OneTransfo() {
        // creates the simulations
        val one2oneModel = EntityModel(
            "one2one", "Test one 2 one behaviour",
            entities = listOf(Entity(0, "Source", movementProbability = 0.0), Entity(1, "Target")),
            behaviours = listOf(Behaviour("one2one", mainReactiveId = 0, mainProductId = 1))
        )

        val one2oneSimulation = createSimulation("Test one 2 one") { if (it % 20 == 0) 0 else -1}

        val simulator = Simulator(one2oneModel, one2oneSimulation)
        simulator.entitiesCounts().let { counts ->
            assertEquals(500, counts[0])
            assertEquals(0, counts[1] ?: 0)
        }

        // runs the simulator
        simulator.oneStep()

        simulator.entitiesCounts().let { counts ->
            assertEquals(0, counts[0] ?: 0)
            assertEquals(500, counts[1] ?: 0)
        }
    }

    @Test
    fun testGenerationBehaviour() {
        // Test: None -> Agent (spontaneous generation)
        val model = EntityModel(
            "generation", "Test generation behaviour",
            entities = listOf(Entity(0, "AgentA"), Entity(1, "AgentB")),
            behaviours = listOf(
                Behaviour(
                    "generate A",
                    mainReactiveId = -1,  // None
                    mainProductId = 0,    // AgentA
                    agentCountPredicates = listOf(
                        AgentCountPredicate(entityId = 1, op = Operator.GreaterThan, count = 2)
                    )
                )
            )
        )

        // Create a simulation with some AgentB but no AgentA
        val simulation = createSimulation("Test generation", size = 10) { index ->
            // Place AgentB at positions 0, 1, 2 (neighbours of position 5)
            when (index) {
                0, 1, 2 -> 1
                else -> -1
            }
        }

        val simulator = Simulator(model, simulation)
        simulator.entitiesCounts().let { counts ->
            assertEquals(0, counts[0] ?: 0)
            assertEquals(3, counts[1] ?: 0)
        }

        // Run the simulator - AgentA should be generated where there are > 2 AgentB neighbours
        simulator.oneStep()

        simulator.entitiesCounts().let { counts ->
            // Some AgentA should have been generated
            val agentACount = counts[0] ?: 0
            assertTrue(agentACount > 0, "Expected some AgentA to be generated, but got $agentACount")
        }
    }

    @Test
    fun testConditionExpression() {
        // Test: AgentA -> None only when count(1) > 2 AND count(2) == 1
        val model = EntityModel(
            "condition expression", "Test condition expression",
            entities = listOf(Entity(0, "AgentA"), Entity(1, "AgentB"), Entity(2, "AgentC")),
            behaviours = listOf(
                Behaviour(
                    "A dies near B and C",
                    mainReactiveId = 0,  // AgentA
                    mainProductId = -1,  // None (dies)
                    formula = "count(1) > 2 && count(2) == 1"
                )
            )
        )

        // AgentA at 0, AgentB at 1,10,11, AgentC at 19 (neighbour LeftDown of 0)
        val simulation = createSimulation("Test condition expression", size = 10) { index ->
            when (index) {
                0 -> 0    // AgentA
                1, 10, 11 -> 1  // AgentB (3 neighbours)
                19 -> 2  // AgentC (1 neighbour: LeftDown)
                else -> -1
            }
        }

        val simulator = Simulator(model, simulation)
        simulator.oneStep()

        simulator.entitiesCounts().let { counts ->
            assertEquals(0, counts[0] ?: 0)  // AgentA should be dead
            assertEquals(3, counts[1] ?: 0)  // AgentB unchanged
            assertEquals(1, counts[2] ?: 0)  // AgentC unchanged
        }
    }

    @Test
    fun testConditionExpressionFalse() {
        // Same but condition is false: count(2) == 5 (false)
        val model = EntityModel(
            "condition expression false", "Test condition expression false",
            entities = listOf(Entity(0, "AgentA"), Entity(1, "AgentB"), Entity(2, "AgentC")),
            behaviours = listOf(
                Behaviour(
                    "A dies near many C",
                    mainReactiveId = 0,
                    mainProductId = -1,
                    formula = "count(2) == 5"
                )
            )
        )

        val simulation = createSimulation("Test condition false", size = 10) { index ->
            when (index) {
                0 -> 0
                1, 10, 11 -> 1
                19 -> 2
                else -> -1
            }
        }

        val simulator = Simulator(model, simulation)
        simulator.oneStep()

        simulator.entitiesCounts().let { counts ->
            assertEquals(1, counts[0] ?: 0)  // AgentA should survive (condition false)
        }
    }

    @Test
    fun testParallelUpdate() {
        // B becomes C unconditionally; A becomes C when at least 1 B neighbour is present.
        // Parallel mode: both are computed from the initial state, so A sees B and becomes C.
        // Sequential mode: if B is transformed first, A no longer sees B and stays A.
        val model = EntityModel(
            "parallel", "Test parallel update",
            entities = listOf(Entity(0, "A"), Entity(1, "B"), Entity(2, "C")),
            behaviours = listOf(
                Behaviour(
                    "B becomes C",
                    mainReactiveId = 1,
                    mainProductId = 2
                ),
                Behaviour(
                    "A becomes C near B",
                    mainReactiveId = 0,
                    mainProductId = 2,
                    agentCountPredicates = listOf(
                        AgentCountPredicate(entityId = 1, op = Operator.GreaterThanOrEquals, count = 1)
                    )
                )
            )
        )

        val baseSimulation = createSimulation("Test parallel", size = 10) { index ->
            when (index) {
                0 -> 0  // A
                1 -> 1  // B
                else -> -1
            }
        }

        // Parallel mode: A sees B at the start of the step, so both become C
        val parallelSim = Simulator(model.copy(updatePlan = PARALLEL_UPDATE_PLAN), baseSimulation)
        parallelSim.oneStep()
        assertEquals(2, parallelSim.idAtIndex(0), "A should become C in parallel mode")
        assertEquals(2, parallelSim.idAtIndex(1), "B should become C in parallel mode")

        // Sequential mode: order matters; A may stay A if B is transformed first
        val sequentialSim = Simulator(model.copy(updatePlan = SEQUENTIAL_UPDATE_PLAN), baseSimulation)
        sequentialSim.oneStep()
        val pos0 = sequentialSim.idAtIndex(0)
        val pos1 = sequentialSim.idAtIndex(1)
        val valid = (pos0 == 2 && pos1 == 2) || (pos0 == 0 && pos1 == 2)
        assertTrue(valid, "Sequential mode should give (C,C) or (A,C), got ($pos0,$pos1)")
    }

    @Test
    fun testAgentCountPredicate() {
        // Test: AgentA -> None only when AgentB count > 2
        val model = EntityModel(
            "count predicate", "Test agent count predicate",
            entities = listOf(Entity(0, "AgentA"), Entity(1, "AgentB")),
            behaviours = listOf(
                Behaviour(
                    "A dies near many B",
                    mainReactiveId = 0,  // AgentA
                    mainProductId = -1,  // None (dies)
                    agentCountPredicates = listOf(
                        AgentCountPredicate(entityId = 1, op = Operator.GreaterThan, count = 2)
                    )
                )
            )
        )

        // Create a simulation with AgentA at position 0 and AgentB at its 3 neighbours (indices 1, 10, 11)
        val simulation = createSimulation("Test count predicate", size = 10) { index ->
            when (index) {
                0 -> 0  // AgentA
                1, 10, 11 -> 1  // AgentB (neighbours of 0: Right, Down, RightDown)
                else -> -1
            }
        }

        val simulator = Simulator(model, simulation)
        simulator.entitiesCounts().let { counts ->
            assertEquals(1, counts[0] ?: 0)
            assertEquals(3, counts[1] ?: 0)
        }

        // Run the simulator - AgentA should die because it has 3 AgentB neighbours (> 2)
        simulator.oneStep()

        simulator.entitiesCounts().let { counts ->
            assertEquals(0, counts[0] ?: 0)  // AgentA should be dead
            assertEquals(3, counts[1] ?: 0)  // AgentB unchanged
        }
    }

    @Test
    fun testAnyAgentCountPredicate() {
        // entityId < 0 counts ANY neighbouring agent (occupied neighbour cells, 8 directions)
        val model = EntityModel(
            "any count predicate", "Test any-agent count predicate",
            entities = listOf(Entity(0, "AgentA"), Entity(1, "AgentB"), Entity(2, "AgentC")),
            behaviours = listOf(
                Behaviour(
                    "A dies with at least 3 neighbours",
                    mainReactiveId = 0,  // AgentA
                    mainProductId = -1,  // None (dies)
                    agentCountPredicates = listOf(
                        AgentCountPredicate(entityId = -1, op = Operator.GreaterThanOrEquals, count = 3)
                    )
                )
            )
        )

        // 3 occupied neighbours (two AgentB, one AgentC) -> AgentA dies
        val busySimulation = createSimulation("Test any count busy", size = 10) { index ->
            when (index) {
                0 -> 0       // AgentA
                1, 10 -> 1   // AgentB (neighbours of 0: Right, Down)
                11 -> 2      // AgentC (neighbour of 0: RightDown)
                else -> -1
            }
        }
        val busy = Simulator(model, busySimulation)
        busy.oneStep()
        assertEquals(0, busy.entitiesCounts()[0] ?: 0, "A should die with 3 neighbours of any type")

        // 2 occupied neighbours -> AgentA survives
        val quietSimulation = createSimulation("Test any count quiet", size = 10) { index ->
            when (index) {
                0 -> 0       // AgentA
                1, 10 -> 1   // AgentB (neighbours of 0: Right, Down)
                else -> -1
            }
        }
        val quiet = Simulator(model, quietSimulation)
        quiet.oneStep()
        assertEquals(1, quiet.entitiesCounts()[0] ?: 0, "A should survive with only 2 neighbours")
    }

    @Test
    fun testBoundaryConditionsBlockMovement() {
        // Walker at the left edge (0,5) can only move Left, but crossing the
        // left wall is not authorised: the agent must stay at (0,5) and no
        // agent may appear at (9,5).
        val model = EntityModel(
            "boundary block", "Test boundary conditions block movement",
            entities = listOf(
                Entity(
                    0, "Walker",
                    movementProbability = 1.0,
                    allowedDirection = setOf(Direction.Left),
                    boundaryConditions = BoundaryConditions(left = false)
                )
            )
        )

        val simulation = createSimulation("Test boundary block", size = 10) { index ->
            if (index == 50) 0 else -1  // (0,5): left edge
        }

        val simulator = Simulator(model, simulation)
        simulator.oneStep()

        assertEquals(0, simulator.idAtIndex(50), "agent must stay at (0,5), the left wall is closed")
        assertEquals(-1, simulator.idAtIndex(59), "no agent may wrap to (9,5)")
    }

    @Test
    fun testBoundaryConditionsToricDefault() {
        // Same model but default boundary conditions (toric everywhere):
        // the walker at (0,5) moves Left and wraps to (9,5) — control.
        val model = EntityModel(
            "boundary toric", "Test boundary conditions default (toric)",
            entities = listOf(
                Entity(
                    0, "Walker",
                    movementProbability = 1.0,
                    allowedDirection = setOf(Direction.Left)
                )
            )
        )

        val simulation = createSimulation("Test boundary toric", size = 10) { index ->
            if (index == 50) 0 else -1  // (0,5): left edge
        }

        val simulator = Simulator(model, simulation)
        simulator.oneStep()

        assertEquals(-1, simulator.idAtIndex(50), "agent must have left (0,5)")
        assertEquals(0, simulator.idAtIndex(59), "agent must have wrapped to (9,5)")
    }

    @Test
    fun testBoundaryConditionsDoNotBlockInnerMovement() {
        // Moving Right from (0,5) does not cross any wall: the closed left
        // wall must not affect a move that stays inside the grid.
        val model = EntityModel(
            "boundary inner", "Test boundary conditions do not block inner movement",
            entities = listOf(
                Entity(
                    0, "Walker",
                    movementProbability = 1.0,
                    allowedDirection = setOf(Direction.Right),
                    boundaryConditions = BoundaryConditions(left = false)
                )
            )
        )

        val simulation = createSimulation("Test boundary inner", size = 10) { index ->
            if (index == 50) 0 else -1  // (0,5): left edge
        }

        val simulator = Simulator(model, simulation)
        simulator.oneStep()

        assertEquals(-1, simulator.idAtIndex(50), "agent must have left (0,5)")
        assertEquals(0, simulator.idAtIndex(51), "agent must have moved normally to (1,5)")
    }

    @Test
    fun testImpermeableFieldNoWrap() {
        // A field with toric = false must not diffuse across the closed walls.
        fun modelFor(toric: Boolean) = EntityModel(
            "boundary field", "Test impermeable field",
            fields = listOf(Field(id = 0, name = "F", speed = 1.0f, halfLife = 0, toric = toric))
        )

        fun run(toric: Boolean): FloatArray {
            val simulation = createSimulation("Test impermeable field", size = 10) { -1 }
            val simulator = Simulator(modelFor(toric), simulation)
            simulator.setInitialField(0, 0, 1.0f) // seed cell (0,0)
            simulator.oneStep()
            return simulator.field(0)
        }

        val width = 10
        // impermeable: the wrapped neighbours of (0,0) must stay at minField
        val impermeable = run(false)
        assertEquals(minField, impermeable[0 * width + 9], "no diffusion across the wall to (9,0)")
        assertEquals(minField, impermeable[9 * width + 0], "no diffusion across the wall to (0,9)")

        // toric (default): the same wrapped neighbours receive some value
        val toric = run(true)
        assertTrue(toric[0 * width + 9] > minField, "toric field must diffuse to (9,0)")
        assertTrue(toric[9 * width + 0] > minField, "toric field must diffuse to (0,9)")
    }

    @Test
    fun testBoundaryConditionsBlockTopWall() {
        // Walker at the top edge (5,0) can only move Up, but crossing the top
        // wall is not authorised: the agent must stay at (5,0) and no agent
        // may appear at (5,9).
        val model = EntityModel(
            "boundary top", "Test boundary conditions block top wall",
            entities = listOf(
                Entity(
                    0, "Walker",
                    movementProbability = 1.0,
                    allowedDirection = setOf(Direction.Up),
                    boundaryConditions = BoundaryConditions(top = false)
                )
            )
        )

        val simulation = createSimulation("Test boundary top", size = 10) { index ->
            if (index == 5) 0 else -1  // (5,0): top edge
        }

        val simulator = Simulator(model, simulation)
        simulator.oneStep()

        assertEquals(0, simulator.idAtIndex(5), "agent must stay at (5,0), the top wall is closed")
        assertEquals(-1, simulator.idAtIndex(95), "no agent may wrap to (5,9)")
    }

    @Test
    fun testBoundaryConditionsDiagonalCorner() {
        // Walker at corner (0,0) moving LeftUp crosses BOTH the left and the
        // top wall in one step. With the left wall closed (top open), the
        // move must be blocked: any crossed wall closed blocks the move.
        val blocked = EntityModel(
            "boundary corner blocked", "Test diagonal corner with a closed wall",
            entities = listOf(
                Entity(
                    0, "Walker",
                    movementProbability = 1.0,
                    allowedDirection = setOf(Direction.LeftUp),
                    boundaryConditions = BoundaryConditions(left = false)
                )
            )
        )

        val sim1 = createSimulation("Test boundary corner blocked", size = 10) { index ->
            if (index == 0) 0 else -1  // (0,0): top-left corner
        }

        val sim1Sim = Simulator(blocked, sim1)
        sim1Sim.oneStep()

        assertEquals(0, sim1Sim.idAtIndex(0), "diagonal move must be blocked: the left wall is closed")
        assertEquals(-1, sim1Sim.idAtIndex(99), "no agent may wrap to (9,9)")

        // Same corner, same direction, default (toric) boundaries: the move
        // wraps to (9,9).
        val toric = EntityModel(
            "boundary corner toric", "Test diagonal corner toric",
            entities = listOf(
                Entity(
                    0, "Walker",
                    movementProbability = 1.0,
                    allowedDirection = setOf(Direction.LeftUp)
                )
            )
        )

        val sim2 = createSimulation("Test boundary corner toric", size = 10) { index ->
            if (index == 0) 0 else -1
        }

        val sim2Sim = Simulator(toric, sim2)
        sim2Sim.oneStep()

        assertEquals(-1, sim2Sim.idAtIndex(0), "agent must have left (0,0)")
        assertEquals(0, sim2Sim.idAtIndex(99), "agent must have wrapped to (9,9)")
    }

    @Test
    fun testBoundaryConditionsCrossedDirectly() {
        // Direct checks on the pure crossing predicate, including the corner
        // rule (a diagonal move crosses two walls: it is crossed when ANY of
        // them is closed).
        val leftClosed = BoundaryConditions(left = false)
        val topLeft = Position(0, 0)

        assertTrue(leftClosed.crossed(topLeft, Direction.Left, 10, 10),
            "Left at the left edge must cross the closed left wall")
        assertTrue(leftClosed.crossed(topLeft, Direction.LeftUp, 10, 10),
            "LeftUp at the corner must cross: the closed left wall is one of the crossed walls")
        assertTrue(!leftClosed.crossed(topLeft, Direction.Up, 10, 10),
            "Up at the top edge crosses only the open top wall")
        assertTrue(!leftClosed.crossed(Position(5, 5), Direction.LeftUp, 10, 10),
            "inner moves never cross a wall")

        val toric = BoundaryConditions()
        assertTrue(!toric.crossed(topLeft, Direction.LeftUp, 10, 10),
            "toric boundaries (all walls open) never block")
    }

}
