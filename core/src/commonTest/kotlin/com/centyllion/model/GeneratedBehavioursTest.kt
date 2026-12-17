package com.centyllion.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Déplacement et demi-vie d'un agent sont des proxies saisissants qui engendrent des
 * comportements explicites dans la liste : création, synchronisation dans les deux sens,
 * suppression croisée, sérialisation et exécution unique.
 */
class GeneratedBehavioursTest {

    private fun grain(speed: Double = 0.0, halfLife: Int = 0) = Grain(
        id = 0, name = "A", movementProbability = speed, halfLife = halfLife,
        allowedDirection = Direction.default
    )

    private fun model(g: Grain = grain(), behaviours: List<Behaviour> = emptyList()) =
        GrainModel(name = "M", grains = listOf(g), behaviours = behaviours)

    @Test
    fun migrationMaterialisesBothProxiesInTheImplicitBlock() {
        val g = grain(speed = 0.5, halfLife = 4)
        val migrated = model(g).migrated()
        val movement = migrated.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)
        val halfLife = migrated.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE)

        assertNotNull(movement)
        assertNotNull(halfLife)
        assertEquals("[From proxy A (A,0)] Déplacement", movement.name)
        assertEquals(0.5, movement.probability)
        assertEquals(0, movement.mainReactiveId)
        assertEquals(-1, movement.mainProductId)
        assertEquals(1, movement.reaction.size)
        assertEquals(-1, movement.reaction.single().reactiveId)
        assertEquals(0, movement.reaction.single().productId)
        assertEquals(Direction.default, movement.reaction.single().allowedDirection)

        assertEquals("[From proxy A (A,0)] Demi-vie", halfLife.name)
        assertEquals(g.deathProbability, halfLife.probability)
        assertEquals(0, halfLife.mainReactiveId)
        assertEquals(-1, halfLife.mainProductId)
        assertTrue(halfLife.reaction.isEmpty())

        assertEquals(migrated.behaviours, migrated.executionBlocks.single().behaviours)
        assertEquals(migrated, migrated.migrated())
        assertEquals(2, migrated.behaviours.size)
    }

    @Test
    fun roundTripCarriesTheProxyLinkAndOldFilesStayWithoutIt() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }
        val migrated = model(grain(speed = 0.5, halfLife = 4)).migrated()
        val encoded = json.encodeToString(GrainModel.serializer(), migrated.forSerialization())
        assertTrue(encoded.contains("grainProxy"))
        val decoded = json.decodeFromString(GrainModel.serializer(), encoded).migrated()
        assertEquals(migrated.behaviours.map { it.name to it.id }, decoded.behaviours.map { it.name to it.id })
        assertEquals(migrated.behaviours.map { it.grainProxy }, decoded.behaviours.map { it.grainProxy })

        val ordinary = Behaviour(name = "b")
        val ordinaryJson = json.encodeToString(Behaviour.serializer(), ordinary)
        assertTrue(!ordinaryJson.contains("grainProxy"))
    }

    @Test
    fun editingTheAgentCreatesUpdatesAndRemovesItsBehaviours() {
        var current = model(grain()).migrated()
        assertTrue(current.behaviours.isEmpty())

        current = current.updateGrain(current.grains[0], current.grains[0].copy(movementProbability = 0.7))
        val move = current.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)
        assertNotNull(move)
        assertEquals("[From proxy A (A,0)] Déplacement", move.name)
        assertEquals(0.7, move.probability)
        assertEquals(Direction.default, move.reaction.single().allowedDirection)

        current = current.updateGrain(current.grains[0], current.grains[0].copy(halfLife = 5))
        val half = current.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE)
        assertNotNull(half)
        assertEquals("[From proxy A (A,0)] Demi-vie", half.name)
        assertEquals(current.grains[0].deathProbability, half.probability)

        val directions = setOf(Direction.Left, Direction.Up)
        current = current.updateGrain(
            current.grains[0],
            current.grains[0].copy(name = "B", movementProbability = 0.2, allowedDirection = directions, halfLife = 8)
        )
        val moved = current.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!
        assertEquals("[From proxy B (A,0)] Déplacement", moved.name)
        assertEquals(0.2, moved.probability)
        assertEquals(directions, moved.reaction.single().allowedDirection)
        val renamedHalf = current.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE)!!
        assertEquals("[From proxy B (A,0)] Demi-vie", renamedHalf.name)
        assertEquals(current.grains[0].deathProbability, renamedHalf.probability)

        val noMove = current.updateGrain(current.grains[0], current.grains[0].copy(movementProbability = 0.0))
        assertNull(noMove.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT))
        assertNotNull(noMove.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE))
        val noHalf = noMove.updateGrain(noMove.grains[0], noMove.grains[0].copy(halfLife = 0))
        assertTrue(noHalf.behaviours.isEmpty())
    }

    @Test
    fun editingTheBehaviourUpdatesTheAgentAndZeroProbabilityWaitsForClosure() {
        var current = model(grain(speed = 0.5, halfLife = 4)).migrated()
        val move = current.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!
        val directions = setOf(Direction.Right, Direction.Down)
        val influences = mapOf(2 to 0.4f)
        current = current.updateBehaviour(
            move,
            move.copy(
                probability = 0.25,
                reaction = listOf(Reaction(productId = 0, sourceReactive = 0, allowedDirection = directions)),
                fieldInfluences = influences
            )
        )
        val afterMove = current.grains[0]
        assertEquals(0.25, afterMove.movementProbability)
        assertEquals(directions, afterMove.allowedDirection)
        assertEquals(influences, afterMove.fieldInfluences)

        val half = current.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE)!!
        // changer un champ sans toucher la probabilité garde la demi-vie entière
        current = current.updateBehaviour(half, half.copy(formula = "age > 1"))
        assertEquals(4, current.grains[0].halfLife)

        val quarter = current.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE)!!
        current = current.updateBehaviour(quarter, quarter.copy(probability = 0.25))
        assertEquals(halfLifeFromDeathProbability(0.25), current.grains[0].halfLife)
        assertEquals(2, current.grains[0].halfLife)

        val zeroMove = current.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!
        val pending = current.updateBehaviour(zeroMove, zeroMove.copy(probability = 0.0))
        assertEquals(0.0, pending.grains[0].movementProbability)
        // la ligne reste tant que l'éditeur est ouvert
        assertNotNull(pending.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT))
        val closed = pending.finalizeGeneratedBehaviours()
        assertNull(closed.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT))
        assertNotNull(closed.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE))
    }

    @Test
    fun droppingAGeneratedBehaviourClearsItsProxyAndDroppingTheGrainRemovesIt() {
        val migrated = model(grain(speed = 0.5, halfLife = 4)).migrated()
        val move = migrated.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!
        val droppedMove = migrated.dropBehaviour(move)
        assertEquals(0.0, droppedMove.grains[0].movementProbability)
        assertNull(droppedMove.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT))
        assertEquals(4, droppedMove.grains[0].halfLife)

        val half = droppedMove.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE)!!
        val droppedHalf = droppedMove.dropBehaviour(half)
        assertEquals(0, droppedHalf.grains[0].halfLife)
        assertTrue(droppedHalf.behaviours.isEmpty())

        val droppedGrain = migrated.dropGrain(migrated.grains[0])
        assertTrue(droppedGrain.behaviours.isEmpty())
    }

    @Test
    fun duplicatingAGeneratedBehaviourGivesAnOrdinaryCopy() {
        val migrated = model(grain(speed = 0.5)).migrated()
        val move = migrated.behaviours.single()
        val copy = migrated.duplicateBehaviour(move)
        assertNull(copy.grainProxy)
        assertTrue(copy.id != move.id)
        assertTrue(!copy.name.startsWith(GRAIN_PROXY_PREFIX), "la copie ne garde pas le préfixe du proxy")
    }

    @Test
    fun theSimulatorRunsTheExplicitMovementAndHalfLifeOnce() {
        val moved = model(grain(speed = 1.0)).migrated()
        val movement = moved.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!
        val simulated = Simulator(moved, createSimulation("Move", size = 5) { if (it == 12) 0 else -1 })
        try {
            simulated.oneStep()
            assertTrue(simulated.agents[12] == -1, "le proxy de mouvement doit avoir déplacé l'agent")
            assertEquals(1, simulated.agents.count { it == 0 })
        } finally {
            simulated.close()
        }
        val frozenModel = moved.updateBehaviour(movement, movement.copy(enabled = false))
        val frozen = Simulator(frozenModel, createSimulation("Move", size = 5) { if (it == 12) 0 else -1 })
        try {
            repeat(3) { frozen.oneStep() }
            assertEquals(0, frozen.agents[12], "un comportement désactivé ne doit pas être remplacé par le repli")
        } finally {
            frozen.close()
        }

        val dying = model(grain(halfLife = 1)).migrated()
        val halfLife = dying.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE)!!
        val aliveModel = dying.updateBehaviour(halfLife, halfLife.copy(enabled = false))
        val alive = Simulator(aliveModel, createSimulation("Die", size = 5) { if (it == 12) 0 else -1 })
        try {
            repeat(30) { alive.oneStep() }
            assertEquals(0, alive.agents[12], "demi-vie désactivée : l'agent reste vivant")
        } finally {
            alive.close()
        }
        val mortal = Simulator(dying, createSimulation("Die", size = 5) { if (it == 12) 0 else -1 })
        try {
            repeat(30) { mortal.oneStep() }
            assertEquals(0, mortal.agents.count { it == 0 }, "la demi-vie explicite doit tuer l'agent")
        } finally {
            mortal.close()
        }
    }
    @Test
    fun generatedBehavioursAreInstantiatedInTheFirstExecutionBlock() {
        val existing = Behaviour(id = 0, name = "B0", mainReactiveId = 0, mainProductId = 0)
        val other = Behaviour(id = 1, name = "B1", mainReactiveId = 0, mainProductId = 0)
        val base = GrainModel(
            name = "M",
            grains = listOf(grain(speed = 0.5, halfLife = 4)),
            behaviours = listOf(existing, other),
            executionBlocks = listOf(
                ExecutionBlock(behaviours = listOf(existing)),
                ExecutionBlock(behaviours = listOf(other))
            )
        )
        val migrated = base.migrated()
        val movement = migrated.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!
        val halfLife = migrated.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE)!!
        val first = migrated.executionBlocks[0].behaviours.mapTo(HashSet()) { it.uuid }
        val second = migrated.executionBlocks[1].behaviours.mapTo(HashSet()) { it.uuid }
        assertTrue(movement.uuid in first && halfLife.uuid in first)
        assertTrue(movement.uuid !in second && halfLife.uuid !in second)

        val g = migrated.grains[0]
        val changed = migrated.updateGrain(g, g.copy(movementProbability = 0.25))
        val updatedMove = changed.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!
        assertEquals(0.25, changed.executionBlocks[0].behaviours.first { it.uuid == updatedMove.uuid }.probability)

        val b = changed.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!
        val edited = changed.updateBehaviour(b, b.copy(probability = 0.4))
        assertEquals(0.4, edited.grains[0].movementProbability)
        assertEquals(0.4, edited.executionBlocks[0].behaviours.first { it.uuid == b.uuid }.probability)

        val pending = edited.updateBehaviour(
            edited.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!,
            edited.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!.copy(probability = 0.0)
        )
        val closed = pending.finalizeGeneratedBehaviours()
        assertNull(closed.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT))
        assertTrue(closed.executionBlocks[0].behaviours.none { it.uuid == b.uuid })
        assertNotNull(closed.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE))

        val halted = closed.grains[0]
        val moved = closed.updateGrain(halted, halted.copy(movementProbability = 0.3))
        val dropped = moved.dropBehaviour(moved.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!)
        assertEquals(0.0, dropped.grains[0].movementProbability)
        assertTrue(dropped.executionBlocks[0].behaviours.none { it.grainProxy?.kind == GrainProxyKind.MOVEMENT })
    }

    @Test
    fun editsOutsideTheProxyAreDetectedAndAllowedOnesAreNot() {
        val migrated = model(grain(speed = 0.5, halfLife = 4)).migrated()
        val move = migrated.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!
        val half = migrated.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE)!!

        // métadonnées, probabilité, directions et influences de champs restent liés
        assertTrue(!move.editsOutsideGrainProxy(move.copy(name = "Mon déplacement")))
        assertTrue(!move.editsOutsideGrainProxy(move.copy(description = "desc", probability = 0.3, enabled = false)))
        assertTrue(!move.editsOutsideGrainProxy(
            move.copy(
                reaction = listOf(move.reaction[0].copy(allowedDirection = setOf(Direction.Left))),
                fieldInfluences = mapOf(2 to 0.4f)
            )
        ))
        assertTrue(!half.editsOutsideGrainProxy(half.copy(name = "Ma demi-vie", description = "d", probability = 0.2, enabled = false)))

        // prédicats, formule, actions, produits, réactions, propriétés et parois coupent le lien
        assertTrue(move.editsOutsideGrainProxy(move.copy(formula = "age > 1")))
        assertTrue(move.editsOutsideGrainProxy(move.copy(actions = "AddProduct(0, 1, 0)")))
        assertTrue(move.editsOutsideGrainProxy(move.copy(agePredicates = listOf(Predicate(Operator.GreaterThan, 2)))))
        assertTrue(move.editsOutsideGrainProxy(move.copy(agentCountPredicates = listOf(AgentCountPredicate(0, Operator.GreaterThan, 1)))))
        assertTrue(move.editsOutsideGrainProxy(move.copy(fieldPredicates = listOf(1 to Predicate(Operator.GreaterThan, 0.2f)))))
        assertTrue(move.editsOutsideGrainProxy(move.copy(mainProductId = 0)))
        assertTrue(move.editsOutsideGrainProxy(move.copy(mainReactiveId = -1)))
        assertTrue(move.editsOutsideGrainProxy(move.copy(sourceReactive = 0)))
        assertTrue(move.editsOutsideGrainProxy(move.copy(transfers = listOf(PropertyTransfer("age", PropertyOperation.COPY)))))
        assertTrue(move.editsOutsideGrainProxy(move.copy(boundaryConditions = BoundaryConditions(left = false))))
        assertTrue(move.editsOutsideGrainProxy(move.copy(reaction = emptyList())))
        assertTrue(move.editsOutsideGrainProxy(move.copy(reaction = move.reaction + Reaction(productId = 0))))
        assertTrue(move.editsOutsideGrainProxy(move.copy(reaction = listOf(move.reaction[0].copy(productId = 1)))))
        assertTrue(move.editsOutsideGrainProxy(move.copy(reaction = listOf(move.reaction[0].copy(reactiveId = 0)))))
        assertTrue(half.editsOutsideGrainProxy(half.copy(formula = "age > 1")))
        assertTrue(half.editsOutsideGrainProxy(half.copy(mainProductId = 0)))
        assertTrue(half.editsOutsideGrainProxy(half.copy(fieldInfluences = mapOf(1 to 0.2f))))
        assertTrue(half.editsOutsideGrainProxy(half.copy(reaction = listOf(Reaction(productId = 0)))))
    }

    @Test
    fun detachingAGeneratedBehaviourClearsItsProxyAndKeepsTheEdit() {
        val migrated = model(grain(speed = 0.5, halfLife = 4)).migrated()
        val move = migrated.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!
        val edited = move.copy(formula = "age > 1", actions = "AddProduct(0, 1, 0)", mainProductId = 0)
        assertTrue(move.editsOutsideGrainProxy(edited))
        val detachedModel = migrated.detachGrainProxy(move, edited)
        assertEquals(0.0, detachedModel.grains[0].movementProbability)
        assertEquals(4, detachedModel.grains[0].halfLife)
        val kept = detachedModel.behaviours.first { it.uuid == move.uuid }
        assertNull(kept.grainProxy)
        assertEquals("Déplacement", kept.name)
        assertEquals("age > 1", kept.formula)
        assertEquals("AddProduct(0, 1, 0)", kept.actions)
        assertEquals(0, kept.mainProductId)
        assertNotNull(detachedModel.generatedBehaviourFor(0, GrainProxyKind.HALF_LIFE))
        assertEquals(0.5, migrated.generatedBehaviourFor(0, GrainProxyKind.MOVEMENT)!!.probability)
    }

}
