package com.centyllion.model

import com.centyllion.i18n.English
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Géométries : masques des boundaries, table de cibles, contrat de fichier (GEOMETRY.md). */
class GeometryTest {

    private val wall = Boundary(
        name = "cloison",
        shapes = listOf(MeasureShape.Line(3, 0, 0, 4)),
        targets = listOf(
            BoundaryTarget.Agent(grain = 0, open = true),
            BoundaryTarget.Field(field = 1, mode = BoundaryFieldMode.DIRICHLET, value = 0.5),
        ),
    )

    @Test
    fun aBoundaryFoldsItsShapesIntoAMask() {
        assertTrue(wall.designMask(5, 5).count { it } == 5, "une ligne de cinq cases")
    }

    @Test
    fun theTargetTableSaysWhoIsBlockedAndHowAFieldSeesTheWall() {
        assertFalse(wall.agentBlocked(0), "le type 0 est ouvert")
        assertTrue(wall.agentBlocked(1), "sans cible, un type est bloqué")
        assertEquals(BoundaryFieldMode.DIRICHLET to 0.5, wall.fieldState(1))
        assertEquals(BoundaryFieldMode.NEUMANN to 0.0, wall.fieldState(0), "champ non nommé : Neumann")
    }

    @Test
    fun aGeometryIsAnOptionalKeyOfTheModel() {
        val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
        val grain = Grain(id = 0, name = "Proie")
        val bare = GrainModel(name = "vide", grains = listOf(grain))
        val encodedBare = json.encodeToJsonElement(GrainModel.serializer(), bare).jsonObject
        assertNull(encodedBare["geometries"], "sans géométrie, pas de clé")

        val model = bare.copy(geometries = listOf(Geometry(id = 0, name = "Membrane", boundaries = listOf(wall))))
        val element = json.encodeToJsonElement(GrainModel.serializer(), model)
        val boundaries = element.jsonObject["geometries"]!!.jsonArray[0].jsonObject["boundaries"]!!.jsonArray
        assertEquals(1, boundaries.size)
        val loaded = json.decodeFromString(GrainModel.serializer(), element.toString())
        assertEquals("Membrane", loaded.geometries.single().name)
        assertEquals(model.geometries.single().boundaries, loaded.geometries.single().boundaries,
            "aller-retour des boundaries (l'uuid est transient, donc recréé)")
    }

    @Test
    fun aBoundaryCellIsOutsideTheDomain() {
        val geometry = Geometry(
            id = 0, name = "G",
            boundaries = listOf(Boundary(shapes = listOf(MeasureShape.Point(2, 1)))),
        )
        val model = GrainModel(
            name = "g", grains = listOf(Grain(id = 0, name = "Proie", movementProbability = 0.0)),
            geometries = listOf(geometry),
        )
        val simulation = createSimulation(size = 5) { index ->
            when (index) { 7 -> 0 /* (2,1) sur la frontière */; 8 -> 0 /* (3,1) */; else -> -1 }
        }
        val simulator = Simulator(model, simulation)
        assertTrue(simulator.hasGeometry)
        assertTrue(simulator.isBoundaryCell(7))
        assertEquals(-1, simulator.agents[7], "un agent initial sur une case-frontière est retiré")
        assertEquals(0, simulator.agents[8], "son voisin reste en place")
        assertTrue(simulator.boundaryBlocked(7, 0), "défaut : imperméable")
        assertEquals(BoundaryFieldMode.NEUMANN, simulator.boundaryFieldState(7, 0)!!.first)
    }

    @Test
    fun aModifierTurnsAGeometryOffAndChangesAFieldState() {
        assertNull(validateModifierActions("Set(G, 0, OFF)"))
        assertNull(validateModifierActions("SetBoundary(G, 0, 1, D, 0.5)"))
        val geometry = Geometry(
            id = 0, name = "G",
            boundaries = listOf(Boundary(shapes = listOf(MeasureShape.Point(2, 1)))),
        )
        val model = GrainModel(
            name = "g", grains = listOf(Grain(id = 0, name = "Proie", movementProbability = 0.0)),
            modifiers = listOf(
                SimulationModifier(id = 0, name = "m", formula = "step == 1", actions = "SetBoundary(G, 0, 0, D, 0.5)", probability = 1.0),
                SimulationModifier(id = 1, name = "off", formula = "step == 2", actions = "Set(G, 0, OFF)", probability = 1.0),
            ),
            geometries = listOf(geometry),
        )
        val simulator = Simulator(model, createSimulation(size = 5) { -1 })
        assertTrue(simulator.isGeometryActive(0))
        assertEquals(BoundaryFieldMode.NEUMANN, simulator.boundaryFieldState(7, 0)!!.first)
        simulator.oneStep()
        assertEquals(BoundaryFieldMode.DIRICHLET to 0.5, simulator.boundaryFieldState(7, 0))
        simulator.oneStep()
        assertFalse(simulator.isGeometryActive(0), "la géométrie est éteinte au pas 2")
        assertFalse(simulator.isBoundaryCell(7), "ses cases reviennent au domaine")
        simulator.reset()
        assertTrue(simulator.isGeometryActive(0))
        assertTrue(simulator.isBoundaryCell(7))
    }

    @Test
    fun theDiagnosticReportsWhatAGeometryCannotDo() {
        val empty = Geometry(id = 0, name = "Vide")
        val broken = Geometry(
            id = 1, name = "Cassée",
            boundaries = listOf(
                Boundary(shapes = emptyList()),
                Boundary(
                    shapes = listOf(MeasureShape.Circle(2, 2, 0)),
                    targets = listOf(
                        BoundaryTarget.Agent(grain = 7),
                        BoundaryTarget.Field(field = 7, mode = BoundaryFieldMode.DIRICHLET),
                    ),
                ),
            ),
        )
        val model = GrainModel(
            name = "g", grains = listOf(Grain(id = 0, name = "Proie")), fields = emptyList(),
            geometries = listOf(empty, broken),
        )
        val problems = model.diagnose(English)
        assertTrue(problems.any { it.source === empty && it.warning }, "géométrie sans boundary : avertissement")
        val messages = problems.filter { it.source === broken }.map { it.message }
        assertTrue(messages.any { it.contains("boundary") && it.contains("no cell") }, "boundary sans forme")
        assertTrue(messages.any { it.contains("radius") }, "cercle dégénéré")
        assertTrue(messages.any { it.contains("agent type 7") }, "type d'agent inexistant")
        assertTrue(messages.any { it.contains("field 7") }, "champ inexistant")
        assertTrue(messages.any { it.contains("Dirichlet") && it.contains("value") }, "D sans valeur")
    }
}
