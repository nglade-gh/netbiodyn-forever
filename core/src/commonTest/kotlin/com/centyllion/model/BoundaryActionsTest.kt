package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Méta-actions de parois : `SetBoundary(A|B|F, [id,] L|R|U|D, N|T|D[, valeur])` et ses getters.
 *
 * Le changement est propre à la simulation : le modèle garde ses parois, et un rembobinage
 * repart des valeurs du modèle.
 */
class BoundaryActionsTest {

    private fun action(formula: String) = formula.parseActionFormula().single() as Action.SetBoundary

    @Test
    fun setBoundaryIsParsedWithCodesAndOptionalIdentifier() {
        val all = action("SetBoundary(A, L, N)")
        assertEquals(BoundaryKind.Agent, all.kind)
        assertNull(all.target, "sans identifiant, toute la famille est visée")
        assertEquals(BoundarySide.Left, all.side)
        assertEquals(BoundaryMode.Neumann, all.mode)
        assertNull(all.value)

        val one = action("SetBoundary(F, 0, R, D, 0.4)")
        assertEquals(BoundaryKind.Field, one.kind)
        assertNotNull(one.target)
        assertEquals(BoundarySide.Right, one.side)
        assertEquals(BoundaryMode.Dirichlet, one.mode)
        assertNotNull(one.value, "une paroi de Dirichlet porte sa valeur")
    }

    @Test
    fun dirichletIsRefusedForAnAgentAndForABehaviour() {
        assertFailsWith<IllegalArgumentException> { "SetBoundary(A, 0, L, D, 0.5)".parseActionFormula() }
        assertFailsWith<IllegalArgumentException> { "SetBoundary(B, 1, U, D, 0.5)".parseActionFormula() }
    }

    @Test
    fun aValueNeedsADirichletWall() {
        assertFailsWith<IllegalArgumentException> { "SetBoundary(F, 0, L, T, 0.5)".parseActionFormula() }
    }

    private fun model() = EntityModel(
        entities = listOf(Entity(id = 0, name = "A")),
        fields = listOf(Field(id = 0, name = "F", speed = 0.2f, halfLife = 0)),
        modifiers = listOf(
            SimulationModifier(
                name = "mur", id = 0, formula = "step == 1",
                actions = "SetBoundary(F, 0, L, D, 0.9)"
            )
        )
    )

    @Test
    fun setBoundaryWallsAFieldAtRuntime() {
        val model = model()
        val simulator = Simulator(model, createSimulation(size = 5))

        // la méta-action s'applique à la fin du pas : la paroi agit au pas suivant
        simulator.oneStep()
        simulator.oneStep()

        val field = simulator.fields[0]!!
        for (y in 0 until 5) {
            assertEquals(0.9f, field[y * 5], 1e-5f, "cellule de bord gauche (y = $y)")
        }
        // le modèle affiché dans l'éditeur n'est pas touché
        assertEquals(FieldWallState.TORIC, model.fields[0].effectiveWalls.left)
        // le getter relit la paroi effective
        assertEquals(BoundaryMode.Dirichlet, simulator.boundaryMode(BoundaryKind.Field, 0, BoundarySide.Left))
        assertEquals(0.9f, simulator.boundaryValue(0, BoundarySide.Left), 1e-5f)
    }

    @Test
    fun aRewindComesBackToTheModelWalls() {
        val simulator = Simulator(model(), createSimulation(size = 5))
        simulator.oneStep()
        simulator.oneStep()
        assertEquals(0.9f, simulator.fields[0]!![0], 1e-5f)

        simulator.reset()

        // au rembobinage, la surcharge disparaît : la paroi redevient celle du modèle
        assertEquals(BoundaryMode.Toric, simulator.boundaryMode(BoundaryKind.Field, 0, BoundarySide.Left))
        // le modificateur se réapplique à la fin du pas suivant, comme au premier pas
        simulator.oneStep()
        assertEquals(
            BoundaryMode.Dirichlet,
            simulator.boundaryMode(BoundaryKind.Field, 0, BoundarySide.Left),
            "la méta-action se réapplique après le rembobinage"
        )
    }

    @Test
    fun aToricWallIsReportedAsToricAndAClosedOneAsNeumann() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "F"))
        )
        val simulator = Simulator(model, createSimulation(size = 5))

        assertEquals(BoundaryMode.Toric, simulator.boundaryMode(BoundaryKind.Agent, 0, BoundarySide.Left))

        val closed = EntityModel(
            entities = listOf(Entity(id = 0, name = "A", boundaryConditions = BoundaryConditions(left = false))),
            fields = listOf(Field(id = 0, name = "F"))
        )
        val other = Simulator(closed, createSimulation(size = 5))
        assertEquals(BoundaryMode.Neumann, other.boundaryMode(BoundaryKind.Agent, 0, BoundarySide.Left))
        assertEquals(BoundaryMode.Toric, other.boundaryMode(BoundaryKind.Agent, 0, BoundarySide.Right))
    }
}
