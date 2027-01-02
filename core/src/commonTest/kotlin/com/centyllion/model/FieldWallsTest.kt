package com.centyllion.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Conditions aux limites d'un champ, paroi par paroi.
 *
 * Trois états : Neumann (imperméable), Torique (reboucle) et Dirichlet (valeur imposée sur la
 * paroi). Ces tests fixent le comportement du moteur et la lecture des anciens fichiers, qui ne
 * connaissaient que le booléen `toric`.
 */
class FieldWallsTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun simulator(walls: FieldWalls?, size: Int = 5, toric: Boolean = true): Simulator {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(
                Field(id = 0, name = "F", speed = 0.25f, halfLife = 0, toric = toric, walls = walls)
            )
        )
        return Simulator(model, createSimulation(size = size))
    }

    /** Valeur du champ 0 en (x, y) sur une grille de côté 5. */
    private fun Simulator.at(x: Int, y: Int): Float = fields[0]!![y * 5 + x]

    private fun Simulator.fill(column: Int, value: Float) {
        val f = fields[0]!!
        for (y in 0 until 5) f[y * 5 + column] = value
    }

    @Test
    fun dirichletImposesItsValueOnTheWallCells() {
        val sim = simulator(FieldWalls(left = FieldWallState.DIRICHLET, leftValue = 0.7f))
        sim.oneStep()

        for (y in 0 until 5) {
            assertEquals(0.7f, sim.at(0, y), 1e-5f, "cellule de bord gauche (x = 0, y = $y)")
        }
        // la valeur imposée ne remplit pas l'intérieur en un pas : le champ y diffuse ensuite
        assertTrue(sim.at(2, 2) < 0.7f, "l'intérieur ne doit pas être imposé")
    }

    @Test
    fun dirichletValueStaysOnTheBottomWall() {
        val sim = simulator(FieldWalls(bottom = FieldWallState.DIRICHLET, bottomValue = 0.3f))
        repeat(5) { sim.oneStep() }

        for (x in 0 until 5) {
            assertEquals(0.3f, sim.fields[0]!![4 * 5 + x], 1e-5f, "cellule de bord bas (x = $x, y = 4)")
        }
    }

    @Test
    fun neumannWallDoesNotReceiveFromTheOppositeSide() {
        val sim = simulator(FieldWalls(left = FieldWallState.NEUMANN))
        sim.fill(column = 4, value = 1f)

        sim.oneStep()

        assertEquals(0f, sim.at(0, 0), 1e-6f, "une paroi imperméable ne reçoit pas du côté opposé")
    }

    @Test
    fun toricWallStillReceivesFromTheOppositeSide() {
        val sim = simulator(FieldWalls())
        sim.fill(column = 4, value = 1f)

        sim.oneStep()

        assertTrue(sim.at(0, 0) > 0f, "une paroi torique ramène bien la valeur du côté opposé")
    }

    @Test
    fun cornerOfTwoDirichletWallsTakesTheAverage() {
        // haut = 1, gauche = 0 : le coin haut-gauche appartient aux deux parois. La moyenne
        // (0,5) est la seule valeur qui ne dépend pas de l'ordre de parcours des parois.
        val sim = simulator(
            FieldWalls(
                left = FieldWallState.DIRICHLET, leftValue = 0f,
                top = FieldWallState.DIRICHLET, topValue = 1f
            )
        )
        sim.oneStep()

        assertEquals(0.5f, sim.at(0, 0), 1e-5f, "coin haut-gauche (x = 0, y = 0)")
        assertEquals(0f, sim.at(0, 2), 1e-5f, "bord gauche, hors du coin")
        assertEquals(1f, sim.at(3, 0), 1e-5f, "bord haut, hors du coin")
    }

    @Test
    fun legacyToricFlagIsReadWithoutConversion() {
        // ancien fichier : un seul booléen pour les quatre parois
        assertEquals(FieldWalls(), Field(id = 0).effectiveWalls)
        assertEquals(FieldWalls.impermeable, Field(id = 0, toric = false).effectiveWalls)
        assertTrue(!Field(id = 0).hasCustomWalls)
        assertTrue(Field(id = 0, toric = false).hasCustomWalls)
    }

    @Test
    fun wallsSurviveARoundTripAndOldFilesKeepTheirMeaning() {
        val field = Field(
            id = 3, name = "F",
            walls = FieldWalls(
                left = FieldWallState.DIRICHLET, leftValue = 0.4f,
                top = FieldWallState.NEUMANN
            )
        )

        val text = json.encodeToString(Field.serializer(), field)
        val back = json.decodeFromString(Field.serializer(), text)

        assertEquals(field.effectiveWalls, back.effectiveWalls)

        val legacy = json.decodeFromString(Field.serializer(), """{"id":0,"name":"F","toric":false}""")
        assertEquals(FieldWalls.impermeable, legacy.effectiveWalls)
    }
}
