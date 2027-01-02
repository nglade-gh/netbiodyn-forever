package com.centyllion.model

import com.centyllion.i18n.English
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Prédicats des conditions aux limites (GEOMETRY.md §3) : une cible de la géométrie peut porter
 * une formule booléenne, lue sur la case de l'agent (ou de la case-frontière pour un champ).
 */
class BoundaryPredicateTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private fun wall(targets: List<BoundaryTarget>) = Geometry(
        id = 0, name = "G",
        shapes = listOf(MeasureShape.Line(2, 0, 0, 4)),
        targets = targets,
    )

    private val massEntity = Entity(
        id = 0, name = "Proie", movementProbability = 0.0,
        properties = listOf(AgentProperty(name = "mass", type = PropertyType.DOUBLE, default = "5")),
    )

    private val openHeavy = BoundaryTarget.Agent(
        entity = null, open = true, predicate = "get(\"mass\") < 20 && get(\"age\") > 10"
    )

    @Test
    fun anAgentPredicateDecidesWhoPassesTheWall() {
        val model = EntityModel(name = "g", entities = listOf(massEntity), geometries = listOf(wall(listOf(openHeavy))))
        val simulator = Simulator(model, createSimulation(size = 5) { if (it == 11) 0 else -1 })
        assertTrue(simulator.hasGeometryPredicates)
        val from = 11 // (1, 2), l'agent devant le mur x = 2

        simulator.setPropertyValue(from, "mass", PropertyValue.Real(10.0))
        simulator.ages[from] = 15
        assertFalse(simulator.boundaryBlocked(12, 0, from = from), "masse 10, âge 15 : la case laisse passer")

        simulator.setPropertyValue(from, "mass", PropertyValue.Real(30.0))
        assertTrue(simulator.boundaryBlocked(12, 0, from = from), "masse 30 : bloqué")

        simulator.setPropertyValue(from, "mass", PropertyValue.Real(10.0))
        simulator.ages[from] = 5
        assertTrue(simulator.boundaryBlocked(12, 0, from = from), "âge 5 : bloqué")

        // le même agent, une fois sur la case-frontière : ses propriétés sont lues sur place
        val onWall = Simulator(model, createSimulation(size = 5) { if (it == 12) 0 else -1 })
        onWall.setPropertyValue(12, "mass", PropertyValue.Real(10.0))
        onWall.ages[12] = 15
        assertFalse(onWall.boundaryBlocked(12, 0), "sur la frontière, masse 10 et âge 15 : il peut sortir")
        onWall.setPropertyValue(12, "mass", PropertyValue.Real(30.0))
        assertTrue(onWall.boundaryBlocked(12, 0), "sur la frontière, masse 30 : il reste immobile")
    }

    @Test
    fun thePredicateIsReadOnTheAgentAtItsSourceCellDuringASpontaneousMove() {
        val model = EntityModel(
            name = "g",
            entities = listOf(massEntity.copy(movementProbability = 1.0)),
            geometries = listOf(wall(listOf(openHeavy))),
        )
        val wallCells = listOf(2, 7, 12, 17, 22)
        val simulator = Simulator(model, createSimulation(size = 5) { if (it == 11) 0 else -1 })
        simulator.setPropertyValue(11, "mass", PropertyValue.Real(10.0))
        simulator.ages[11] = 15
        assertFalse(simulator.boundaryBlocked(12, 0, from = 11), "masse 10, âge 15 : entrée permise")
        var visitedWall = false
        repeat(60) {
            simulator.oneStep()
            if (simulator.agents.indexOf(0) in wallCells) visitedWall = true
        }
        assertTrue(visitedWall, "l'agent qui satisfait le prédicat franchit le mur ouvert")

        val heavy = Simulator(model, createSimulation(size = 5) { if (it == 11) 0 else -1 })
        heavy.setPropertyValue(11, "mass", PropertyValue.Real(50.0))
        heavy.ages[11] = 15
        repeat(60) {
            heavy.oneStep()
            assertFalse(heavy.agents.indexOf(0) in wallCells, "masse 50 : aucun passage sur le mur")
        }
    }

    @Test
    fun aClosedLineWithAPredicateIsTheExactMirrorOfAnOpenLineWithTheOppositePredicate() {
        val closedHeavy = BoundaryTarget.Agent(entity = null, open = false, predicate = "get(\"mass\") >= 16")
        val openLight = BoundaryTarget.Agent(entity = null, open = true, predicate = "get(\"mass\") < 16")
        fun passes(targets: List<BoundaryTarget>, mass: Double): Boolean {
            val model = EntityModel(name = "g", entities = listOf(massEntity), geometries = listOf(wall(targets)))
            val simulator = Simulator(model, createSimulation(size = 5) { if (it == 11) 0 else -1 })
            simulator.setPropertyValue(11, "mass", PropertyValue.Real(mass))
            return !simulator.boundaryBlocked(12, 0, from = 11)
        }
        // une seule ligne suffit : « fermé si masse >= 16 » bloque les lourds et laisse passer les autres
        assertTrue(passes(listOf(closedHeavy), 15.0), "masse 15 : passe")
        assertFalse(passes(listOf(closedHeavy), 25.0), "masse 25 : bloqué")
        // le miroir exact : « ouvert si masse < 16 » donne la même réponse aux mêmes masses
        assertTrue(passes(listOf(openLight), 15.0), "masse 15 : passe")
        assertFalse(passes(listOf(openLight), 25.0), "masse 25 : bloqué")
        // deux lignes : la dernière dont le type correspond décide ; ici Open pour tous l'emporte
        val openAll = BoundaryTarget.Agent(entity = null, open = true)
        assertTrue(passes(listOf(closedHeavy, openAll), 25.0), "la dernière ligne (Ouvert pour tous) l'emporte")
        assertFalse(passes(listOf(openAll, closedHeavy), 25.0), "dans l'autre ordre, la ligne Fermé l'emporte sur les lourds")
        assertTrue(passes(listOf(openAll, closedHeavy), 15.0), "et laisse passer les légers")
        // un type qu'aucune ligne ne nomme reste fermé
        val other = BoundaryTarget.Agent(entity = 1, open = true)
        assertFalse(passes(listOf(other), 15.0), "grain 0 non nommé : défaut fermé")
    }

    @Test
    fun aFieldLineWithAPredicateFlipsBetweenNeumannAndTransparent() {
        fun state(targets: List<BoundaryTarget>, value: Float): BoundaryFieldMode {
            val model = EntityModel(
                name = "g", entities = listOf(Entity(id = 0, name = "Proie")), fields = listOf(Field(id = 0, name = "F")),
                geometries = listOf(Geometry(id = 0, name = "G", shapes = listOf(MeasureShape.Point(2, 2)), targets = targets)),
            )
            val simulator = Simulator(model, createSimulation(size = 5) { -1 })
            simulator.fields[0]!![12] = value
            return simulator.boundaryFieldState(12, 0)!!.first
        }
        val closedWhereLow = BoundaryTarget.Field(field = 0, mode = BoundaryFieldMode.NEUMANN, predicate = "field(0) <= 0.66")
        assertEquals(BoundaryFieldMode.NEUMANN, state(listOf(closedWhereLow), 0.3f), "champ <= 0,66 : Neumann")
        assertEquals(BoundaryFieldMode.TRANSPARENT, state(listOf(closedWhereLow), 0.9f), "champ > 0,66 : l'inverse, transparent")
        // miroir exact de « transparent si le champ > 0,66 »
        val openWhereHigh = BoundaryTarget.Field(field = 0, mode = BoundaryFieldMode.TRANSPARENT, predicate = "field(0) > 0.66")
        assertEquals(BoundaryFieldMode.TRANSPARENT, state(listOf(openWhereHigh), 0.9f))
        assertEquals(BoundaryFieldMode.NEUMANN, state(listOf(openWhereHigh), 0.3f))
        // Dirichlet n'a pas de contraire : il ne s'applique que là où le prédicat est vrai
        val ghostHigh = BoundaryTarget.Field(field = 0, mode = BoundaryFieldMode.DIRICHLET, value = 0.5, predicate = "field(0) > 0.66")
        assertEquals(BoundaryFieldMode.DIRICHLET, state(listOf(ghostHigh), 0.9f))
        assertEquals(BoundaryFieldMode.NEUMANN, state(listOf(ghostHigh), 0.3f), "prédicat faux : la ligne ne décide pas, défaut Neumann")
    }

    @Test
    fun aFieldPredicateIsEvaluatedPerCell() {
        val field = Field(id = 0, name = "F")
        val boundaryCell = 12 // (2, 2) dans une grille 5 × 5
        val model = EntityModel(
            name = "g", entities = listOf(Entity(id = 0, name = "Proie")), fields = listOf(field),
            geometries = listOf(
                Geometry(
                    id = 0, name = "G", shapes = listOf(MeasureShape.Point(2, 2)),
                    targets = listOf(
                        BoundaryTarget.Field(field = 0, mode = BoundaryFieldMode.NEUMANN),
                        BoundaryTarget.Field(
                            field = 0, mode = BoundaryFieldMode.TRANSPARENT, predicate = "field(0) > 0.66"
                        ),
                    ),
                )
            ),
        )
        val simulator = Simulator(model, createSimulation(size = 5) { -1 })
        assertTrue(simulator.hasGeometryPredicates)
        val values = simulator.fields[0]!!
        values[boundaryCell] = 0.9f
        assertEquals(BoundaryFieldMode.TRANSPARENT, simulator.boundaryFieldState(boundaryCell, 0)!!.first,
            "champ > 0,66 : perméable")
        values[boundaryCell] = 0.3f
        assertEquals(BoundaryFieldMode.NEUMANN, simulator.boundaryFieldState(boundaryCell, 0)!!.first,
            "champ <= 0,66 : imperméable; la ligne précédente reprend la main")
        // une case ordinaire n'est jamais concernée
        assertNull(simulator.boundaryFieldState(0, 0))
    }

    @Test
    fun aBirthOnABoundaryCellReadsTheDefaultsOfItsEntity() {
        fun birthModel(default: String) = EntityModel(
            name = "g",
            entities = listOf(
                Entity(
                    id = 0, name = "Proie",
                    properties = listOf(AgentProperty(name = "mass", type = PropertyType.DOUBLE, default = default)),
                )
            ),
            behaviours = listOf(Behaviour(name = "gen", id = 0, mainReactiveId = -1, mainProductId = 0)),
            geometries = listOf(
                Geometry(
                    id = 0, name = "G", shapes = listOf(MeasureShape.Point(2, 2)),
                    targets = listOf(
                        BoundaryTarget.Agent(entity = 0, open = false),
                        BoundaryTarget.Agent(entity = 0, open = true, predicate = "get(\"mass\") < 20"),
                    ),
                )
            ),
        )
        val light = Simulator(birthModel("5"), createSimulation(size = 5) { -1 })
        light.oneStep()
        assertEquals(0, light.agents[12], "masse par défaut 5 : la naissance est permise sur la frontière")

        val heavy = Simulator(birthModel("50"), createSimulation(size = 5) { -1 })
        heavy.oneStep()
        assertEquals(-1, heavy.agents[12], "masse par défaut 50 : la naissance est refusée")
        // une case ordinaire reçoit son produit dans les deux cas
        assertEquals(0, heavy.agents[3])
    }

    @Test
    fun thePredicateIsRefusedWhereItWouldReadAContextItDoesNotHave() {
        assertNull(validateBoundaryPredicate("get(\"mass\") < 20 && get(\"age\") > 10"))
        assertNull(validateBoundaryPredicate("field(0) > 0.66"))
        assertNull(validateBoundaryPredicate("ageAt(x, y) >= 3 && field(1) < 0.5"))
        assertNotNull(validateBoundaryPredicate("count(0) > 2"), "count lit le voisinage d'un comportement")
        assertNotNull(validateBoundaryPredicate("age(1) > 3"), "age(n) lit les réactifs d'un comportement")
        assertNotNull(validateBoundaryPredicate("rand() > 0.5"), "un tirage aléatoire n'a pas lieu dans une condition")
        assertNotNull(validateBoundaryPredicate("IsActive(B, 0)"), "tests d'état réservés aux modificateurs")
        assertNotNull(validateBoundaryPredicate("get(\"mass\") + 1"), "la formule doit être booléenne")
        assertNotNull(validateBoundaryPredicate("get(\"mass\") <"), "formule illisible")
    }

    @Test
    fun theDiagnosticReportsAnInvalidPredicate() {
        val model = EntityModel(
            name = "g", entities = listOf(Entity(id = 0, name = "Proie")),
            geometries = listOf(wall(listOf(BoundaryTarget.Agent(entity = 0, open = true, predicate = "count(0) > 1")))),
        )
        val problems = model.diagnose(English)
        assertTrue(problems.any { it.message.contains("Invalid predicate") && it.message.contains("count()") },
            "le diagnostic nomme le prédicat fautif : ${problems.map { it.message }}")
        assertTrue(model.diagnose(English, 5, 5).none { it.message.contains("overlap") })
    }

    @Test
    fun aPredicateIsAbsentFromTheFileWhenEmptyAndSurvivesTheRoundTrip() {
        val empty = BoundaryTarget.Agent(entity = 0, open = true)
        val encoded = json.encodeToString(BoundaryTarget.serializer(), empty)
        val objectValue = json.parseToJsonElement(encoded).jsonObject
        assertNull(objectValue["predicate"], "sans prédicat, pas de clé")

        val geometry = Geometry(
            id = 0, name = "G",
            shapes = listOf(MeasureShape.Point(1, 1)),
            targets = listOf(
                BoundaryTarget.Agent(entity = 0, open = true, predicate = "get(\"mass\") < 20"),
                BoundaryTarget.Field(field = 0, mode = BoundaryFieldMode.DIRICHLET, value = 0.5,
                    predicate = "field(0) > 0.66"),
            ),
        )
        val model = EntityModel(name = "g", entities = listOf(Entity(id = 0, name = "Proie")), geometries = listOf(geometry))
        val text = json.encodeToString(EntityModel.serializer(), model)
        assertTrue("predicate" in text)
        val loaded = json.decodeFromString(EntityModel.serializer(), text).geometries.single()
        assertEquals(geometry.targets, loaded.targets, "aller-retour des cibles et de leurs prédicats")
    }

    @Test
    fun theGraphicalLinesAreAConjunctionOfAtomsAndNothingElse() {
        val atoms = BoundaryPredicates.fromFormula("get(\"mass\") < 20 && get(\"age\") > 10")
        assertEquals(
            listOf(
                BoundaryAtom(property = "mass", op = Operator.LessThan, constant = 20.0),
                BoundaryAtom(property = "age", op = Operator.GreaterThan, constant = 10.0),
            ),
            atoms,
        )
        assertEquals("get(\"mass\") < 20 && get(\"age\") > 10", BoundaryPredicates.toFormula(atoms!!))

        val fieldAtoms = BoundaryPredicates.fromFormula("field(1) > 0.66")
        assertEquals(listOf(BoundaryAtom(field = 1, op = Operator.GreaterThan, constant = 0.66)), fieldAtoms)
        assertEquals("field(1) > 0.66", BoundaryPredicates.toFormula(fieldAtoms!!))

        assertNull(BoundaryPredicates.fromFormula("get(\"mass\") < 20 || get(\"age\") > 10"), "disjonction : formule seule")
        assertNull(BoundaryPredicates.fromFormula("get(\"mass\") + 1 < 20"), "arithmétique : formule seule")
        assertNull(BoundaryPredicates.fromFormula("field(0, 1, 0) > 0.5"), "décalage : formule seule")
        assertNull(BoundaryPredicates.fromFormula("get(\"age\") > 10.5 || step > 3"))
        assertEquals(emptyList(), BoundaryPredicates.fromFormula("   "))
        assertEquals("", BoundaryPredicates.toFormula(emptyList()))
    }
}
