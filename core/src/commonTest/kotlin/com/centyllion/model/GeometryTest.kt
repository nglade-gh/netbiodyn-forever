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

/** Géométries : masque, table de cibles, contrat de fichier (GEOMETRY.md). */
class GeometryTest {

    private val wall = Geometry(
        id = 0, name = "cloison",
        shapes = listOf(MeasureShape.Line(3, 0, 0, 4)),
        targets = listOf(
            BoundaryTarget.Agent(entity = 0, open = true),
            BoundaryTarget.Field(field = 1, mode = BoundaryFieldMode.DIRICHLET, value = 0.5),
        ),
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    @Test
    fun aGeometryFoldsItsShapesIntoAMask() {
        assertEquals(5, wall.mask(5, 5).count { it }, "une ligne de cinq cases")
    }

    @Test
    fun aHollowShapeCoversOnlyItsBorder() {
        val frame = Geometry(id = 1, name = "cadre", shapes = listOf(MeasureShape.Rect(0, 0, 4, 4, fill = false)))
        assertEquals(16, frame.mask(10, 10).count { it }, "contour d'un 5 × 5")
        val full = Geometry(id = 2, name = "plein", shapes = listOf(MeasureShape.Rect(0, 0, 4, 4)))
        assertEquals(25, full.mask(10, 10).count { it })
    }

    @Test
    fun theTargetTableSaysWhoIsBlockedAndHowAFieldSeesTheWall() {
        assertFalse(wall.agentBlocked(0), "le type 0 est ouvert")
        assertTrue(wall.agentBlocked(1), "sans cible, un type est bloqué")
        assertEquals(BoundaryFieldMode.DIRICHLET to 0.5, wall.fieldState(1))
        assertEquals(BoundaryFieldMode.NEUMANN to 0.0, wall.fieldState(0), "champ non nommé : Neumann")
    }

    @Test
    fun differentAgentsAndFieldsInOneGeometryGetDifferentRules() {
        val geometry = Geometry(
            id = 0, name = "G", shapes = listOf(MeasureShape.Point(2, 2)),
            targets = listOf(
                // tous ouverts, puis le type 1 fermé : la dernière cible nommée l'emporte
                BoundaryTarget.Agent(entity = null, open = true),
                BoundaryTarget.Agent(entity = 1, open = false),
                // tous les champs en Dirichlet 1.0, sauf le champ 1 transparent
                BoundaryTarget.Field(field = null, mode = BoundaryFieldMode.DIRICHLET, value = 1.0),
                BoundaryTarget.Field(field = 1, mode = BoundaryFieldMode.TRANSPARENT),
            ),
        )
        assertFalse(geometry.agentBlocked(0), "le type 0 suit la cible « tous ouverts »")
        assertTrue(geometry.agentBlocked(1), "le type 1 est refermé par sa cible explicite")
        assertEquals(BoundaryFieldMode.DIRICHLET to 1.0, geometry.fieldState(0), "champ 0 : la cible « tous »")
        assertEquals(BoundaryFieldMode.TRANSPARENT to 0.0, geometry.fieldState(1), "champ 1 : sa cible explicite")

        val model = EntityModel(
            name = "g",
            entities = listOf(
                Entity(id = 0, name = "Proie", movementProbability = 1.0),
                Entity(id = 1, name = "Prédateur", movementProbability = 1.0),
            ),
            fields = listOf(Field(id = 0, name = "A"), Field(id = 1, name = "B")),
            geometries = listOf(geometry),
        )
        val simulator = Simulator(model, createSimulation(size = 5) { -1 })
        assertEquals(12, 2 * 5 + 2)
        assertFalse(simulator.boundaryBlocked(12, 0), "le type 0 traverse la case-frontière")
        assertTrue(simulator.boundaryBlocked(12, 1), "le type 1 y est bloqué")
        assertEquals(BoundaryFieldMode.DIRICHLET to 1.0, simulator.boundaryFieldState(12, 0))
        assertEquals(BoundaryFieldMode.TRANSPARENT to 0.0, simulator.boundaryFieldState(12, 1))
    }

    @Test
    fun aGeometryIsAnOptionalKeyOfTheModel() {
        val entity = Entity(id = 0, name = "Proie")
        val bare = EntityModel(name = "vide", entities = listOf(entity))
        val encodedBare = json.encodeToJsonElement(EntityModel.serializer(), bare).jsonObject
        assertNull(encodedBare["geometries"], "sans géométrie, pas de clé")

        val model = bare.copy(geometries = listOf(wall))
        val element = json.encodeToJsonElement(EntityModel.serializer(), model)
        val encoded = element.jsonObject["geometries"]!!.jsonArray[0].jsonObject
        assertEquals(1, encoded["shapes"]!!.jsonArray.size)
        assertEquals(2, encoded["targets"]!!.jsonArray.size)
        assertNull(encoded["boundaries"], "l'ancienne clé boundaries n'est jamais écrite")
        val loaded = json.decodeFromString(EntityModel.serializer(), element.toString())
        assertEquals("cloison", loaded.geometries.single().name)
        assertEquals(wall.shapes, loaded.geometries.single().shapes, "aller-retour des formes")
        assertEquals(wall.targets, loaded.geometries.single().targets, "aller-retour des cibles")
    }

    @Test
    fun aLegacyBoundariesGeometryIsFoldedIntoOneMaskAndOneTable() {
        val legacy = Geometry(
            id = 0, name = "Membrane",
            boundaries = listOf(
                LegacyBoundary(
                    name = "cloison",
                    shapes = listOf(MeasureShape.Rect(0, 0, 4, 4)),
                    targets = listOf(BoundaryTarget.Agent(entity = 0, open = true)),
                ),
                LegacyBoundary(
                    name = "trou",
                    shapes = listOf(MeasureShape.Circle(2, 2, 1, mode = MeasureShapeMode.SUB)),
                    targets = listOf(BoundaryTarget.Agent(entity = 0, open = false)),
                ),
            ),
        )
        val model = EntityModel(name = "g", entities = listOf(Entity(id = 0, name = "Proie")), geometries = listOf(legacy))
        val text = json.encodeToString(EntityModel.serializer(), model)
        val loaded = json.decodeFromString(EntityModel.serializer(), text).migrated()
        val geometry = loaded.geometries.single()
        assertEquals(
            listOf(MeasureShape.Rect(0, 0, 4, 4), MeasureShape.Circle(2, 2, 1, mode = MeasureShapeMode.SUB)),
            geometry.shapes, "formes des boundaries à la suite, dans l'ordre"
        )
        assertEquals(
            listOf(BoundaryTarget.Agent(entity = 0, open = true), BoundaryTarget.Agent(entity = 0, open = false)),
            geometry.targets, "cibles à la suite : la dernière boundary garde sa priorité"
        )
        assertTrue(geometry.boundaries.isEmpty(), "les boundaries n'ont plus lieu d'être")
        assertTrue(geometry.agentBlocked(0), "la cible de la seconde boundary l'emporte")
        assertTrue(geometry.mask(10, 10).isNotEmpty(), "le masque se calcule depuis les formes migrées")
        assertEquals(geometry, geometry.migrated(), "migration idempotente")
    }

    @Test
    fun aSubShapeCarvesAHoleInTheGeometry() {
        val geometry = Geometry(
            id = 0, name = "G",
            shapes = listOf(
                MeasureShape.Rect(10, 10, 29, 29),
                MeasureShape.Circle(20, 20, 5, mode = MeasureShapeMode.SUB),
            ),
        )
        var disc = 0
        MeasureShape.Circle(20, 20, 5).forEachCell(40, 40) { disc += 1 }
        val mask = geometry.mask(40, 40)
        assertEquals(400 - disc, mask.count { it }, "rectangle moins le disque en retrait")

        val model = EntityModel(
            name = "g", entities = listOf(Entity(id = 0, name = "Proie", movementProbability = 0.0)),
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
        val measure = Measure(id = 0, name = "m", shapes = listOf(MeasureShape.Rect(0, 0, 4, 4)))
        measure.designMask(10, 10) // remplit le cache
        val geometry = Geometry(id = 0, name = "G", shapes = listOf(MeasureShape.Rect(0, 0, 4, 4)))
        geometry.mask(10, 10)
        val model = EntityModel(
            name = "g", entities = listOf(Entity(id = 0, name = "Proie")),
            measures = listOf(measure), geometries = listOf(geometry),
        )
        val text = json.encodeToString(EntityModel.serializer(), model)
        assertTrue(
            "designMaskCache" !in text && "designWidth" !in text && "designCellsCache" !in text,
            "caches de design hors du fichier : ${text.take(200)}"
        )
        val loaded = json.decodeFromString(EntityModel.serializer(), text)
        assertEquals(25, loaded.measures.single().designMask(10, 10).count { it })
        assertEquals(25, loaded.geometries.single().mask(10, 10).count { it })
    }

    @Test
    fun anAgentOnABoundaryCellIsKeptAndStaysPut() {
        // mur : la colonne x = 2 sur toute la hauteur
        val wall = Geometry(id = 0, name = "G", shapes = listOf(MeasureShape.Line(2, 0, 0, 4)))
        val model = EntityModel(
            name = "g", entities = listOf(Entity(id = 0, name = "Proie", movementProbability = 1.0)),
            geometries = listOf(wall),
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
        val wall = Geometry(
            id = 0, name = "G",
            shapes = listOf(MeasureShape.Line(2, 0, 0, 4)),
            targets = listOf(BoundaryTarget.Agent(entity = 0, open = true)),
        )
        val model = EntityModel(
            name = "g", entities = listOf(Entity(id = 0, name = "Proie", movementProbability = 1.0)),
            geometries = listOf(wall),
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
        val model = EntityModel(
            name = "g", entities = listOf(Entity(id = 0, name = "Proie")),
            behaviours = listOf(Behaviour(name = "gen", id = 0, mainReactiveId = -1, mainProductId = 0)),
            geometries = listOf(
                Geometry(id = 0, name = "G", shapes = listOf(MeasureShape.Point(2, 2)))
            ),
        )
        val simulator = Simulator(model, createSimulation(size = 5) { -1 })
        simulator.oneStep()
        assertEquals(-1, simulator.agents[12], "pas de naissance sur une frontière fermée")
        assertEquals(0, simulator.agents[3], "les cases ordinaires reçoivent leur produit")
    }

    @Test
    fun aScriptedMoveCannotLeaveAClosedBoundary() {
        val wall = Geometry(id = 0, name = "G", shapes = listOf(MeasureShape.Line(2, 0, 0, 4)))
        val model = EntityModel(
            name = "g", entities = listOf(Entity(id = 0, name = "Proie", movementProbability = 0.0)),
            behaviours = listOf(
                Behaviour(
                    name = "move", id = 0, mainReactiveId = 0, mainProductId = 0,
                    actions = "Move(0, 0, 0, 0, 1)"
                )
            ),
            geometries = listOf(wall),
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
            shapes = listOf(MeasureShape.Point(2, 1)),
        )
        val model = EntityModel(
            name = "g", entities = listOf(Entity(id = 0, name = "Proie", movementProbability = 0.0)),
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
        val open = listOf(BoundaryTarget.Agent(entity = 0, open = true))
        val geometry = Geometry(id = 0, name = "G", shapes = listOf(MeasureShape.Rect(0, 0, 1, 0)), targets = open)
        val other = Geometry(id = 1, name = "H", shapes = listOf(MeasureShape.Point(0, 0)))
        val model = EntityModel(
            name = "g", entities = listOf(Entity(id = 0, name = "Proie", movementProbability = 0.0)),
            geometries = listOf(geometry, other),
        )
        val problems = model.diagnose(English, width = 5, height = 5)
        val overlap = problems.filter { it.message.contains("overlap") }
        assertTrue(
            overlap.any { it.message.contains("'G'") && it.message.contains("'H'") && it.message.contains("lower in the explorer") },
            "recouvrement de deux géométries aux conditions différentes"
        )
        assertTrue(problems.none { it.message.contains("Initial agents") }, "plus d'avertissement de retrait : les agents restent")
        // mêmes conditions : le recouvrement ne mérite pas d'avertissement
        val twins = EntityModel(
            name = "t", entities = model.entities,
            geometries = listOf(
                Geometry(id = 0, name = "T", shapes = listOf(MeasureShape.Point(1, 1)), targets = open),
                Geometry(id = 1, name = "U", shapes = listOf(MeasureShape.Point(1, 1)), targets = open),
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
            shapes = listOf(MeasureShape.Circle(2, 2, 0)),
            targets = listOf(
                BoundaryTarget.Agent(entity = 7),
                BoundaryTarget.Field(field = 7, mode = BoundaryFieldMode.DIRICHLET),
            ),
        )
        val model = EntityModel(
            name = "g", entities = listOf(Entity(id = 0, name = "Proie")), fields = emptyList(),
            geometries = listOf(empty, broken),
        )
        val problems = model.diagnose(English)
        assertTrue(problems.any { it.source === empty && it.warning }, "géométrie sans forme : avertissement")
        val messages = problems.filter { it.source === broken }.map { it.message }
        assertTrue(messages.any { it.contains("radius") }, "cercle dégénéré")
        assertTrue(messages.any { it.contains("agent type 7") }, "type d'agent inexistant")
        assertTrue(messages.any { it.contains("field 7") }, "champ inexistant")
        assertTrue(messages.any { it.contains("Dirichlet") && it.contains("value") }, "D sans valeur")
    }
}
