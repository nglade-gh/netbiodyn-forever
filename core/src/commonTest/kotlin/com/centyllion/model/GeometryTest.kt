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
    fun aHollowShapeBoundaryCoversOnlyItsBorder() {
        val frame = Boundary(name = "cadre", shapes = listOf(MeasureShape.Rect(0, 0, 4, 4, fill = false)))
        assertEquals(16, frame.designMask(10, 10).count { it }, "contour d'un 5 × 5")
        val full = Boundary(name = "plein", shapes = listOf(MeasureShape.Rect(0, 0, 4, 4)))
        assertEquals(25, full.designMask(10, 10).count { it })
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
    fun aSubShapeInALaterBoundaryCarvesAHoleInTheGeometry() {
        val rect = Boundary(name = "plein", shapes = listOf(MeasureShape.Rect(10, 10, 29, 29)))
        val hole = Boundary(
            name = "trou",
            shapes = listOf(MeasureShape.Circle(20, 20, 5, mode = MeasureShapeMode.SUB)),
        )
        val geometry = Geometry(id = 0, name = "G", boundaries = listOf(rect, hole))
        var disc = 0
        MeasureShape.Circle(20, 20, 5).forEachCell(40, 40) { disc += 1 }
        val mask = geometry.mask(40, 40)
        assertEquals(400 - disc, mask.count { it }, "rectangle moins le disque en retrait")

        val model = GrainModel(
            name = "g", grains = listOf(Grain(id = 0, name = "Proie", movementProbability = 0.0)),
            geometries = listOf(geometry),
        )
        val simulator = Simulator(model, createSimulation(size = 40) { -1 })
        val centre = 20 * 40 + 20
        assertFalse(simulator.isBoundaryCell(centre), "le disque en retrait ouvre un trou")
        assertFalse(simulator.boundaryBlocked(centre, 0))
        assertTrue(simulator.isBoundaryCell(10 * 40 + 10), "le rectangle reste une frontière")
        assertTrue(simulator.boundaryBlocked(10 * 40 + 10, 0), "défaut : imperméable")
    }

    @Test
    fun theDesignCachesAreNotWrittenToTheFile() {
        val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
        val measure = Measure(id = 0, name = "m", shapes = listOf(MeasureShape.Rect(0, 0, 4, 4)))
        measure.designMask(10, 10) // remplit le cache
        val boundary = Boundary(shapes = listOf(MeasureShape.Rect(0, 0, 4, 4)))
        boundary.designMask(10, 10)
        val geometry = Geometry(id = 0, name = "G", boundaries = listOf(boundary))
        geometry.mask(10, 10)
        val model = GrainModel(
            name = "g", grains = listOf(Grain(id = 0, name = "Proie")),
            measures = listOf(measure), geometries = listOf(geometry),
        )
        val text = json.encodeToString(GrainModel.serializer(), model)
        assertTrue(
            "designMaskCache" !in text && "designWidth" !in text && "designCellsCache" !in text,
            "caches de design hors du fichier : ${text.take(200)}"
        )
        val loaded = json.decodeFromString(GrainModel.serializer(), text)
        assertEquals(25, loaded.measures.single().designMask(10, 10).count { it })
        assertEquals(25, loaded.geometries.single().mask(10, 10).count { it })
    }

    @Test
    fun aCacheReadFromAnOldFileDoesNotOverrideTheShapes() {
        val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
        val legacy = """{"shapes":[{"type":"point","x":1,"y":1}],"targets":[],"designWidth":10,"designHeight":10,"designMaskCache":[true,true,true,true]}"""
        val boundary = json.decodeFromString(Boundary.serializer(), legacy)
        assertEquals(1, boundary.designMask(10, 10).count { it }, "le masque se recalcule depuis les formes")
    }

    @Test
    fun anAgentOnABoundaryCellIsKeptAndStaysPut() {
        // mur : la colonne x = 2 sur toute la hauteur
        val wall = Boundary(shapes = listOf(MeasureShape.Line(2, 0, 0, 4)))
        val model = GrainModel(
            name = "g", grains = listOf(Grain(id = 0, name = "Proie", movementProbability = 1.0)),
            geometries = listOf(Geometry(id = 0, name = "G", boundaries = listOf(wall))),
        )
        // un agent sur la frontière (2,2) et un à côté (1,2)
        val simulation = createSimulation(size = 5) { index -> if (index == 12 || index == 11) 0 else -1 }
        val simulator = Simulator(model, simulation)
        assertTrue(simulator.hasGeometry)
        assertTrue(simulator.isBoundaryCell(12))
        assertTrue(simulator.boundaryBlocked(12, 0), "défaut : imperméable")
        assertEquals(0, simulator.agents[12], "l'agent posé sur la frontière n'est pas retiré")
        repeat(40) {
            simulator.oneStep()
            assertEquals(0, simulator.agents[12], "l'agent de la frontière reste immobile")
            for (cell in listOf(2, 7, 17, 22)) {
                assertEquals(-1, simulator.agents[cell], "aucun agent n'entre sur le mur (case $cell)")
            }
            assertEquals(2, simulator.agents.count { it == 0 }, "toujours deux agents")
        }
    }

    @Test
    fun anOpenBoundaryLetsAgentsPass() {
        val wall = Boundary(
            shapes = listOf(MeasureShape.Line(2, 0, 0, 4)),
            targets = listOf(BoundaryTarget.Agent(grain = 0, open = true)),
        )
        val model = GrainModel(
            name = "g", grains = listOf(Grain(id = 0, name = "Proie", movementProbability = 1.0)),
            geometries = listOf(Geometry(id = 0, name = "G", boundaries = listOf(wall))),
        )
        val simulator = Simulator(model, createSimulation(size = 5) { if (it == 11) 0 else -1 })
        assertFalse(simulator.boundaryBlocked(12, 0), "type ouvert : la case laisse passer")
        val visited = mutableSetOf<Int>()
        repeat(60) {
            simulator.oneStep()
            simulator.agents.indexOf(0).let { if (it >= 0) visited.add(it) }
        }
        assertTrue(visited.any { it in listOf(2, 7, 12, 17, 22) }, "l'agent traverse la colonne ouverte : $visited")
    }

    @Test
    fun nothingIsBornOnAClosedBoundaryCell() {
        val model = GrainModel(
            name = "g", grains = listOf(Grain(id = 0, name = "Proie")),
            behaviours = listOf(Behaviour(name = "gen", id = 0, mainReactiveId = -1, mainProductId = 0)),
            geometries = listOf(
                Geometry(id = 0, name = "G", boundaries = listOf(Boundary(shapes = listOf(MeasureShape.Point(2, 2)))))
            ),
        )
        val simulator = Simulator(model, createSimulation(size = 5) { -1 })
        simulator.oneStep()
        assertEquals(-1, simulator.agents[12], "pas de naissance sur une frontière fermée")
        assertEquals(0, simulator.agents[3], "les cases ordinaires reçoivent leur produit")
    }

    @Test
    fun aScriptedMoveCannotLeaveAClosedBoundary() {
        val wall = Boundary(shapes = listOf(MeasureShape.Line(2, 0, 0, 4)))
        val model = GrainModel(
            name = "g", grains = listOf(Grain(id = 0, name = "Proie", movementProbability = 0.0)),
            behaviours = listOf(
                Behaviour(
                    name = "move", id = 0, mainReactiveId = 0, mainProductId = 0,
                    actions = "Move(0, 0, 0, 0, 1)"
                )
            ),
            geometries = listOf(Geometry(id = 0, name = "G", boundaries = listOf(wall))),
        )
        // l'agent est sur la frontière (2,2) ; il veut descendre en (2,3), libre mais hors de sa case bloquée
        val simulator = Simulator(model, createSimulation(size = 5) { if (it == 12) 0 else -1 })
        simulator.oneStep()
        assertEquals(0, simulator.agents[12], "un Move scripté ne sort pas d'une case-frontière fermée")
        assertEquals(-1, simulator.agents[17])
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
        assertFalse(simulator.hasGeometry, "plus aucune case-frontière : le drapeau retombe")
        simulator.reset()
        assertTrue(simulator.isGeometryActive(0))
        assertTrue(simulator.isBoundaryCell(7))
        assertTrue(simulator.hasGeometry)
    }

    @Test
    fun theDiagnosticWarnsOnOverlap() {
        val open = listOf(BoundaryTarget.Agent(grain = 0, open = true))
        val first = Boundary(name = "A", shapes = listOf(MeasureShape.Rect(0, 0, 1, 0)))
        val second = Boundary(name = "B", shapes = listOf(MeasureShape.Point(1, 0)), targets = open)
        val geometry = Geometry(id = 0, name = "G", boundaries = listOf(first, second))
        val other = Geometry(
            id = 1, name = "H",
            boundaries = listOf(Boundary(name = "D", shapes = listOf(MeasureShape.Point(0, 0)), targets = open)),
        )
        val model = GrainModel(
            name = "g", grains = listOf(Grain(id = 0, name = "Proie", movementProbability = 0.0)),
            geometries = listOf(geometry, other),
        )
        val problems = model.diagnose(English, width = 5, height = 5)
        val overlap = problems.filter { it.message.contains("overlap") }
        assertTrue(overlap.any { it.message.contains("'A'") && it.message.contains("'B'") }, "recouvrement dans une géométrie")
        assertTrue(overlap.any { it.message.contains("'A'") && it.message.contains("'D'") }, "recouvrement entre géométries")
        assertTrue(problems.none { it.message.contains("Initial agents") }, "plus d'avertissement de retrait : les agents restent")
        // mêmes conditions : le recouvrement ne mérite pas d'avertissement
        val twins = GrainModel(
            name = "t", grains = model.grains,
            geometries = listOf(
                Geometry(id = 0, name = "T", boundaries = listOf(
                    Boundary(name = "E", shapes = listOf(MeasureShape.Point(1, 1)), targets = open),
                    Boundary(name = "F", shapes = listOf(MeasureShape.Point(1, 1)), targets = open),
                ))
            ),
        )
        assertTrue(twins.diagnose(English, 5, 5).none { it.message.contains("overlap") })
        // sans taille de grille, ces contrôles n'ont pas lieu
        assertTrue(model.diagnose(English).none { it.message.contains("overlap") })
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
