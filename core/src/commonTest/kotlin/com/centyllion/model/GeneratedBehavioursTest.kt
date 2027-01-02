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

    private fun entity(speed: Double = 0.0, halfLife: Int = 0) = Entity(
        id = 0, name = "A", movementProbability = speed, halfLife = halfLife,
        allowedDirection = Direction.default
    )

    private fun model(g: Entity = entity(), behaviours: List<Behaviour> = emptyList()) =
        EntityModel(name = "M", entities = listOf(g), behaviours = behaviours)

    @Test
    fun migrationMaterialisesBothProxiesInTheImplicitBlock() {
        val g = entity(speed = 0.5, halfLife = 4)
        val migrated = model(g).migrated()
        val movement = migrated.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)
        val halfLife = migrated.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE)

        assertNotNull(movement)
        assertNotNull(halfLife)
        assertEquals("[From A (A,0)] Movement", movement.name)
        assertEquals(0.5, movement.probability)
        assertEquals(0, movement.mainReactiveId)
        assertEquals(-1, movement.mainProductId)
        assertEquals(1, movement.reaction.size)
        assertEquals(-1, movement.reaction.single().reactiveId)
        assertEquals(0, movement.reaction.single().productId)
        assertEquals(Direction.default, movement.reaction.single().allowedDirection)

        assertEquals("[From A (A,0)] Half-life", halfLife.name)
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
        val migrated = model(entity(speed = 0.5, halfLife = 4)).migrated()
        val encoded = json.encodeToString(EntityModel.serializer(), migrated.forSerialization())
        assertTrue(encoded.contains("grainProxy"))
        val decoded = json.decodeFromString(EntityModel.serializer(), encoded).migrated()
        assertEquals(migrated.behaviours.map { it.name to it.id }, decoded.behaviours.map { it.name to it.id })
        assertEquals(migrated.behaviours.map { it.entityProxy }, decoded.behaviours.map { it.entityProxy })

        val ordinary = Behaviour(name = "b")
        val ordinaryJson = json.encodeToString(Behaviour.serializer(), ordinary)
        assertTrue(!ordinaryJson.contains("grainProxy"))
    }

    @Test
    fun editingTheAgentCreatesUpdatesAndRemovesItsBehaviours() {
        var current = model(entity()).migrated()
        assertTrue(current.behaviours.isEmpty())

        current = current.updateEntity(current.entities[0], current.entities[0].copy(movementProbability = 0.7))
        val move = current.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)
        assertNotNull(move)
        assertEquals("[From A (A,0)] Movement", move.name)
        assertEquals(0.7, move.probability)
        assertEquals(Direction.default, move.reaction.single().allowedDirection)

        current = current.updateEntity(current.entities[0], current.entities[0].copy(halfLife = 5))
        val half = current.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE)
        assertNotNull(half)
        assertEquals("[From A (A,0)] Half-life", half.name)
        assertEquals(current.entities[0].deathProbability, half.probability)

        val directions = setOf(Direction.Left, Direction.Up)
        current = current.updateEntity(
            current.entities[0],
            current.entities[0].copy(name = "B", movementProbability = 0.2, allowedDirection = directions, halfLife = 8)
        )
        val moved = current.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!
        assertEquals("[From B (A,0)] Movement", moved.name)
        assertEquals(0.2, moved.probability)
        assertEquals(directions, moved.reaction.single().allowedDirection)
        val renamedHalf = current.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE)!!
        assertEquals("[From B (A,0)] Half-life", renamedHalf.name)
        assertEquals(current.entities[0].deathProbability, renamedHalf.probability)

        val noMove = current.updateEntity(current.entities[0], current.entities[0].copy(movementProbability = 0.0))
        assertNull(noMove.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT))
        assertNotNull(noMove.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE))
        val noHalf = noMove.updateEntity(noMove.entities[0], noMove.entities[0].copy(halfLife = 0))
        assertTrue(noHalf.behaviours.isEmpty())
    }

    @Test
    fun editingTheBehaviourUpdatesTheAgentAndZeroProbabilityWaitsForClosure() {
        var current = model(entity(speed = 0.5, halfLife = 4)).migrated()
        val move = current.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!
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
        val afterMove = current.entities[0]
        assertEquals(0.25, afterMove.movementProbability)
        assertEquals(directions, afterMove.allowedDirection)
        assertEquals(influences, afterMove.fieldInfluences)

        val half = current.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE)!!
        // changer un champ sans toucher la probabilité garde la demi-vie entière
        current = current.updateBehaviour(half, half.copy(formula = "age > 1"))
        assertEquals(4, current.entities[0].halfLife)

        val quarter = current.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE)!!
        current = current.updateBehaviour(quarter, quarter.copy(probability = 0.25))
        assertEquals(halfLifeFromDeathProbability(0.25), current.entities[0].halfLife)
        assertEquals(2, current.entities[0].halfLife)

        val zeroMove = current.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!
        val pending = current.updateBehaviour(zeroMove, zeroMove.copy(probability = 0.0))
        assertEquals(0.0, pending.entities[0].movementProbability)
        // la ligne reste tant que l'éditeur est ouvert
        assertNotNull(pending.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT))
        val closed = pending.finalizeGeneratedBehaviours()
        assertNull(closed.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT))
        assertNotNull(closed.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE))
    }

    @Test
    fun droppingAGeneratedBehaviourClearsItsProxyAndDroppingTheEntityRemovesIt() {
        val migrated = model(entity(speed = 0.5, halfLife = 4)).migrated()
        val move = migrated.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!
        val droppedMove = migrated.dropBehaviour(move)
        assertEquals(0.0, droppedMove.entities[0].movementProbability)
        assertNull(droppedMove.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT))
        assertEquals(4, droppedMove.entities[0].halfLife)

        val half = droppedMove.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE)!!
        val droppedHalf = droppedMove.dropBehaviour(half)
        assertEquals(0, droppedHalf.entities[0].halfLife)
        assertTrue(droppedHalf.behaviours.isEmpty())

        val droppedEntity = migrated.dropEntity(migrated.entities[0])
        assertTrue(droppedEntity.behaviours.isEmpty())
    }

    @Test
    fun duplicatingAGeneratedBehaviourGivesAnOrdinaryCopy() {
        val migrated = model(entity(speed = 0.5)).migrated()
        val move = migrated.behaviours.single()
        val copy = migrated.duplicateBehaviour(move)
        assertNull(copy.entityProxy)
        assertTrue(copy.id != move.id)
        assertTrue(!copy.name.startsWith(ENTITY_PROXY_PREFIX), "la copie ne garde pas le préfixe du proxy")
    }

    @Test
    fun theSimulatorRunsTheExplicitMovementAndHalfLifeOnce() {
        val moved = model(entity(speed = 1.0)).migrated()
        val movement = moved.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!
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

        val dying = model(entity(halfLife = 1)).migrated()
        val halfLife = dying.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE)!!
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
        val base = EntityModel(
            name = "M",
            entities = listOf(entity(speed = 0.5, halfLife = 4)),
            behaviours = listOf(existing, other),
            executionBlocks = listOf(
                ExecutionBlock(behaviours = listOf(existing)),
                ExecutionBlock(behaviours = listOf(other))
            )
        )
        val migrated = base.migrated()
        val movement = migrated.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!
        val halfLife = migrated.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE)!!
        val first = migrated.executionBlocks[0].behaviours.mapTo(HashSet()) { it.uuid }
        val second = migrated.executionBlocks[1].behaviours.mapTo(HashSet()) { it.uuid }
        assertTrue(movement.uuid in first && halfLife.uuid in first)
        assertTrue(movement.uuid !in second && halfLife.uuid !in second)

        val g = migrated.entities[0]
        val changed = migrated.updateEntity(g, g.copy(movementProbability = 0.25))
        val updatedMove = changed.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!
        assertEquals(0.25, changed.executionBlocks[0].behaviours.first { it.uuid == updatedMove.uuid }.probability)

        val b = changed.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!
        val edited = changed.updateBehaviour(b, b.copy(probability = 0.4))
        assertEquals(0.4, edited.entities[0].movementProbability)
        assertEquals(0.4, edited.executionBlocks[0].behaviours.first { it.uuid == b.uuid }.probability)

        val pending = edited.updateBehaviour(
            edited.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!,
            edited.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!.copy(probability = 0.0)
        )
        val closed = pending.finalizeGeneratedBehaviours()
        assertNull(closed.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT))
        assertTrue(closed.executionBlocks[0].behaviours.none { it.uuid == b.uuid })
        assertNotNull(closed.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE))

        val halted = closed.entities[0]
        val moved = closed.updateEntity(halted, halted.copy(movementProbability = 0.3))
        val dropped = moved.dropBehaviour(moved.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!)
        assertEquals(0.0, dropped.entities[0].movementProbability)
        assertTrue(dropped.executionBlocks[0].behaviours.none { it.entityProxy?.kind == EntityProxyKind.MOVEMENT })
    }

    @Test
    fun editsOutsideTheProxyAreDetectedAndAllowedOnesAreNot() {
        val migrated = model(entity(speed = 0.5, halfLife = 4)).migrated()
        val move = migrated.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!
        val half = migrated.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE)!!

        // métadonnées, probabilité, directions et influences de champs restent liés
        assertTrue(!move.editsOutsideEntityProxy(move.copy(name = "Mon déplacement")))
        assertTrue(!move.editsOutsideEntityProxy(move.copy(description = "desc", probability = 0.3, enabled = false)))
        assertTrue(!move.editsOutsideEntityProxy(
            move.copy(
                reaction = listOf(move.reaction[0].copy(allowedDirection = setOf(Direction.Left))),
                fieldInfluences = mapOf(2 to 0.4f)
            )
        ))
        assertTrue(!half.editsOutsideEntityProxy(half.copy(name = "Ma demi-vie", description = "d", probability = 0.2, enabled = false)))

        // prédicats, formule, actions, produits, réactions, propriétés et parois coupent le lien
        assertTrue(move.editsOutsideEntityProxy(move.copy(formula = "age > 1")))
        assertTrue(move.editsOutsideEntityProxy(move.copy(actions = "AddProduct(0, 1, 0)")))
        assertTrue(move.editsOutsideEntityProxy(move.copy(agePredicates = listOf(Predicate(Operator.GreaterThan, 2)))))
        assertTrue(move.editsOutsideEntityProxy(move.copy(agentCountPredicates = listOf(AgentCountPredicate(0, Operator.GreaterThan, 1)))))
        assertTrue(move.editsOutsideEntityProxy(move.copy(fieldPredicates = listOf(1 to Predicate(Operator.GreaterThan, 0.2f)))))
        assertTrue(move.editsOutsideEntityProxy(move.copy(mainProductId = 0)))
        assertTrue(move.editsOutsideEntityProxy(move.copy(mainReactiveId = -1)))
        assertTrue(move.editsOutsideEntityProxy(move.copy(sourceReactive = 0)))
        assertTrue(move.editsOutsideEntityProxy(move.copy(transfers = listOf(PropertyTransfer("age", PropertyOperation.COPY)))))
        assertTrue(move.editsOutsideEntityProxy(move.copy(boundaryConditions = BoundaryConditions(left = false))))
        assertTrue(move.editsOutsideEntityProxy(move.copy(reaction = emptyList())))
        assertTrue(move.editsOutsideEntityProxy(move.copy(reaction = move.reaction + Reaction(productId = 0))))
        assertTrue(move.editsOutsideEntityProxy(move.copy(reaction = listOf(move.reaction[0].copy(productId = 1)))))
        assertTrue(move.editsOutsideEntityProxy(move.copy(reaction = listOf(move.reaction[0].copy(reactiveId = 0)))))
        assertTrue(half.editsOutsideEntityProxy(half.copy(formula = "age > 1")))
        assertTrue(half.editsOutsideEntityProxy(half.copy(mainProductId = 0)))
        assertTrue(half.editsOutsideEntityProxy(half.copy(fieldInfluences = mapOf(1 to 0.2f))))
        assertTrue(half.editsOutsideEntityProxy(half.copy(reaction = listOf(Reaction(productId = 0)))))
    }

    @Test
    fun detachingAGeneratedBehaviourClearsItsProxyAndKeepsTheEdit() {
        val migrated = model(entity(speed = 0.5, halfLife = 4)).migrated()
        val move = migrated.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!
        val edited = move.copy(formula = "age > 1", actions = "AddProduct(0, 1, 0)", mainProductId = 0)
        assertTrue(move.editsOutsideEntityProxy(edited))
        val detachedModel = migrated.detachEntityProxy(move, edited)
        assertEquals(0.0, detachedModel.entities[0].movementProbability)
        assertEquals(4, detachedModel.entities[0].halfLife)
        val kept = detachedModel.behaviours.first { it.uuid == move.uuid }
        assertNull(kept.entityProxy)
        assertEquals("Movement", kept.name)
        assertEquals("age > 1", kept.formula)
        assertEquals("AddProduct(0, 1, 0)", kept.actions)
        assertEquals(0, kept.mainProductId)
        assertNotNull(detachedModel.generatedBehaviourFor(0, EntityProxyKind.HALF_LIFE))
        assertEquals(0.5, migrated.generatedBehaviourFor(0, EntityProxyKind.MOVEMENT)!!.probability)
    }

}
