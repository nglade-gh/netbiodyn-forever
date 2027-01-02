package com.centyllion.model

import com.centyllion.expression.parseExpression
import com.centyllion.expression.v
import com.centyllion.i18n.English
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Essai — une mesure de type zone : comptage, somme, densité, surface, et lecture depuis une
 * formule par `measure(id, "propriété")`.
 */
class MeasureTest {

    private fun zone() = Measure(
        id = 0,
        name = "Bordure",
        shapes = listOf(MeasureShape.Rect(0, 0, 4, 4)),
        properties = listOf(
            MeasureProperty("proies", MeasureOperation.COUNT, entity = 0),
            MeasureProperty("masse", MeasureOperation.SUM, property = "masse"),
            MeasureProperty("masse_moy", MeasureOperation.MEAN, property = "masse"),
            MeasureProperty("densite", MeasureOperation.DENSITY, entity = 0),
            MeasureProperty("surface", MeasureOperation.AREA),
            MeasureProperty("age_somme", MeasureOperation.SUM, property = "age"),
        ),
    )

    private fun simulator(): Simulator {
        val entity = Entity(
            id = 0, name = "Proie", movementProbability = 0.0,
            properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "10")),
        )
        val model = EntityModel(
            name = "mesures", entities = listOf(entity), behaviours = emptyList(), measures = listOf(zone())
        )
        // deux proies dans le rectangle, une dehors (en (8, 8))
        val simulation = createSimulation(size = 10) { index ->
            when (index) {
                11 -> 0   // (1, 1)
                12 -> 0   // (2, 1)
                88 -> 0   // (8, 8)
                else -> -1
            }
        }
        val simulator = Simulator(model, simulation)
        simulator.setPropertyValue(11, "masse", PropertyValue.Real(10.0))
        simulator.setPropertyValue(12, "masse", PropertyValue.Real(20.0))
        simulator.setPropertyValue(88, "masse", PropertyValue.Real(99.0))
        return simulator
    }

    @Test
    fun theZoneCountsOnlyTheAgentsInsideIt() {
        val simulator = simulator()
        val measure = simulator.model.measures.first()
        assertEquals(2.0, measure.value(simulator, "proies"), "deux proies dans le rectangle")
    }

    @Test
    fun theZoneSumsAndAveragesThePropertiesInsideIt() {
        val simulator = simulator()
        val measure = simulator.model.measures.first()
        assertEquals(30.0, measure.value(simulator, "masse"), "10 + 20, la proie du dehors exclue")
        assertEquals(15.0, measure.value(simulator, "masse_moy"))
    }

    @Test
    fun theZoneKnowsItsDensityAndItsArea() {
        val simulator = simulator()
        val measure = simulator.model.measures.first()
        assertEquals(25.0, measure.value(simulator, "surface"), "un rectangle 5 x 5")
        assertEquals(2.0 / 25.0, measure.value(simulator, "densite"))
    }

    /**
     * L'âge est une propriété comme les autres pour les agrégats, alors qu'il n'a pas de magasin
     * de propriétés : il se lit par `ageAt`, sinon `sum("age")` rendrait toujours null.
     */
    @Test
    fun theZoneAggregatesTheAgeLikeAnyOtherProperty() {
        val simulator = simulator()
        val measure = simulator.model.measures.first()
        assertEquals(0.0, measure.value(simulator, "age_somme"), "âge initial nul, deux proies")

        simulator.oneStep()
        assertEquals(2.0, measure.value(simulator, "age_somme"), "un pas : deux proies d'âge 1")
    }

    /**
     * Une formule lit le **dernier échantillon**, pas un calcul à la volée : avant le premier pas
     * il n'y a pas d'observation, donc 0, et l'échantillon du pas 1 décrit la fin du pas 1.
     */
    @Test
    fun aFormulaReadsTheLastSample() {
        val simulator = simulator()
        val evaluator = NetbioDynEvaluator(simulator)
        evaluator.x = 1.v
        evaluator.y = 1.v
        evaluator.z = 0.v
        assertEquals(0f, evaluator.evaluate("""measure(0, "proies")""".parseExpression()).float,
            "aucun échantillon avant le premier pas")

        simulator.oneStep()
        assertEquals(1, simulator.measureSampleStep, "l'échantillon est estampillé du pas terminé")
        assertEquals(2f, evaluator.evaluate("""measure(0, "proies")""".parseExpression()).float)
        assertEquals(25f,
            evaluator.evaluate("""measure("Bordure", "surface")""".parseExpression()).float,
            "la mesure se lit aussi par son nom")
    }

    /**
     * Une cadence de `k` pas ne recalcule la mesure qu'aux pas multiples de `k` : entre deux
     * échantillons, la valeur **et** la date restent celles du dernier échantillon (MESURES.md §8).
     * Le test change la masse à la main entre deux pas : si la valeur suivait l'état courant, elle
     * bougerait à chaque pas.
     */
    @Test
    fun aCadenceKeepsTheLastSampleBetweenTwoObservations() {
        val slow = zone().copy(cadence = 2)
        val entity = Entity(
            id = 0, name = "Proie", movementProbability = 0.0,
            properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "10")),
        )
        val model = EntityModel(name = "cadence", entities = listOf(entity), measures = listOf(slow))
        val simulation = createSimulation(size = 10) { index -> if (index == 11) 0 else -1 }
        val simulator = Simulator(model, simulation)
        simulator.setPropertyValue(11, "masse", PropertyValue.Real(10.0))

        simulator.oneStep()
        assertEquals(-1, simulator.measureSampleStep, "pas encore d'observation")
        assertNull(simulator.measureSample(0, "masse"), "aucun échantillon : la mesure vaut 0 dans une formule")

        simulator.setPropertyValue(11, "masse", PropertyValue.Real(50.0))
        simulator.oneStep()
        assertEquals(2, simulator.measureSampleStep)
        assertEquals(50.0, simulator.measureSample(0, "masse"))

        simulator.setPropertyValue(11, "masse", PropertyValue.Real(100.0))
        simulator.oneStep()
        assertEquals(2, simulator.measureSampleStep, "le pas 3 n'échantillonne pas : la date ne bouge pas")
        assertEquals(50.0, simulator.measureSample(0, "masse"), "la valeur du pas 2 est conservée")

        simulator.oneStep()
        assertEquals(4, simulator.measureSampleStep)
        assertEquals(100.0, simulator.measureSample(0, "masse"))
    }

    /** Les mesures sont des éléments de modèle : identité stable, ajout, mise à jour, retrait. */
    @Test
    fun aMeasureIsAnElementOfTheModel() {
        val model = EntityModel(name = "m", entities = listOf(Entity(id = 0, name = "Proie")))
        val measure = model.newMeasure()
        assertEquals("Sensor", measure.name, "nom libre proposé")
        assertEquals(0, measure.id)

        val added = model.copy(measures = model.measures + measure)
        val second = added.newMeasure()
        assertEquals(1, second.id, "l'identifiant libre suit les mesures existantes")
        assertEquals("Sensor 1", second.name)

        val renamed = measure.copy(name = "Bordure")
        val updated = added.updateMeasure(measure, renamed)
        assertEquals(1, updated.measures.size)
        assertEquals("Bordure", updated.measures.first().name)
        assertEquals(measure.uuid, updated.measures.first().uuid, "l'identité survit à la mise à jour")

        assertEquals(emptyList(), updated.dropMeasure(renamed).measures.map { it.name })
    }

    /**
     * Contrat de fichier : un modèle sans mesure n'écrit pas la clé `measures` (rétrocompatibilité
     * avec les `.nbd2` antérieurs), et une mesure écrite se relit à l'identique — formes comprises,
     * avec leur discriminant `type`.
     */
    @Test
    fun measuresAreWrittenOnlyWhenTheyExistAndRoundTrip() {
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }
        val withoutMeasures = EntityModel(name = "vide", entities = listOf(Entity(id = 0, name = "Proie")))
        val encoded = json.encodeToJsonElement(EntityModel.serializer(), withoutMeasures).jsonObject
        assertNull(encoded["measures"], "un modèle sans mesure ne doit pas écrire la clé")

        val model = withoutMeasures.copy(measures = listOf(
            zone().copy(shapes = listOf(
                MeasureShape.Rect(0, 0, 4, 4),
                MeasureShape.Circle(cx = 20, cy = 20, radius = 5),
            ))
        ))
        val element = json.encodeToJsonElement(EntityModel.serializer(), model)
        val shapes = element.jsonObject["measures"]!!.jsonArray[0].jsonObject["shapes"]!!.jsonArray
        assertEquals("rect", shapes[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("circle", shapes[1].jsonObject["type"]!!.jsonPrimitive.content)

        val loaded = json.decodeFromString(EntityModel.serializer(), element.toString())
        assertEquals(model.measures.first().shapes, loaded.measures.first().shapes)
        assertEquals(model.measures.first().properties, loaded.measures.first().properties)
        assertEquals(model.measures.first().cadence, loaded.measures.first().cadence)
    }

    /**
     * Le diagnostic signale ce qui produirait une courbe plate sans rien dire : une forme qui
     * n'observe aucune case, une propriété sans argument, un agent ou une propriété d'agent
     * inexistants. Une mesure neuve, sans forme, n'est qu'un avertissement.
     */
    @Test
    fun theDiagnosticReportsTheMeasuresThatCannotMeasure() {
        val entity = Entity(
            id = 0, name = "Proie",
            properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "10")),
        )
        val empty = Measure(id = 0, name = "Vide")
        val broken = Measure(
            id = 1, name = "Cassée",
            shapes = listOf(MeasureShape.Circle(cx = 2, cy = 2, radius = 0)),
            properties = listOf(
                MeasureProperty("sans_grain", MeasureOperation.COUNT),
                MeasureProperty("sans_propriete", MeasureOperation.SUM),
                MeasureProperty("inconnue", MeasureOperation.MEAN, property = "masse_absente"),
            ),
            cadence = 0,
        )
        val model = EntityModel(name = "d", entities = listOf(entity), measures = listOf(empty, broken))
        val problems = model.diagnose(English)

        val emptyProblems = problems.filter { it.source === empty }
        assertEquals(1, emptyProblems.size, "une seule remarque : pas de forme")
        assertTrue(emptyProblems.first().warning, "une mesure sans forme est un avertissement")

        val messages = problems.filter { it.source === broken }.map { it.message }
        assertTrue(messages.any { it.contains("radius") && it.contains("at least 1") }, "cercle de rayon nul")
        assertTrue(messages.any { it.contains("needs an agent type") }, "count sans type d'agent")
        assertTrue(messages.any { it.contains("needs an agent property name") }, "sum sans propriété")
        assertTrue(messages.any { it.contains("does not exist") || it.contains("declares the property") },
            "propriété d'agent inconnue")
        assertTrue(messages.any { it.contains("cadence must be at least") }, "cadence nulle")
    }

    /**
     * Le masque d'une mesure est un repli ordonné : une forme Sub retire ce que les formes
     * précédentes ont posé, et l'ordre de la liste compte (MESURES.md §20).
     */
    @Test
    fun aShapeAddsOrRemovesItsCellsInOrder() {
        val add = MeasureShape.Rect(0, 0, 4, 4)
        val sub = MeasureShape.Rect(1, 1, 2, 2, mode = MeasureShapeMode.SUB)
        val punched = zone().copy(shapes = listOf(add, sub))
        val reversed = zone().copy(shapes = listOf(sub, add))
        assertEquals(21.0, punched.value(simulatorWith(punched), "surface"), "25 cases moins les 4 retirées")
        assertEquals(25.0, reversed.value(simulatorWith(reversed), "surface"),
            "en ordre inverse, le retrait précède l'ajout et ne retire rien")
    }

    /** Point, ligne et stencil composent le masque comme le rectangle et le cercle. */
    @Test
    fun aPointALineAndAStencilCoverTheirCells() {
        val point = Measure(id = 0, name = "p", shapes = listOf(MeasureShape.Point(3, 3)), properties = listOf(MeasureProperty("s", MeasureOperation.AREA)))
        assertEquals(1.0, point.value(simulatorWith(point), "s"))

        val line = point.copy(shapes = listOf(MeasureShape.Line(0, 0, 4, 0)))
        assertEquals(5.0, line.value(simulatorWith(line), "s"), "cinq cases de (0,0) à (4,0)")

        val stencil = point.copy(shapes = listOf(MeasureShape.Stencil(0, 0, "O.\n.O")))
        assertEquals(2.0, stencil.value(simulatorWith(stencil), "s"), "deux cases pleines du motif")
    }

    /** Rectangle et cercle : pleins quand la clé manque, contour ou anneau seuls quand fill vaut false. */
    @Test
    fun aRectangleAndACircleCanBeHollow() {
        val rect = Measure(
            id = 0, name = "r", shapes = listOf(MeasureShape.Rect(0, 0, 4, 4, fill = false)),
            properties = listOf(MeasureProperty("s", MeasureOperation.AREA))
        )
        assertEquals(16.0, rect.value(simulatorWith(rect), "s"), "contour d'un 5 × 5 : 25 cases moins les 9 intérieures")
        val full = Measure(
            id = 0, name = "c", shapes = listOf(MeasureShape.Circle(5, 5, 3)),
            properties = listOf(MeasureProperty("s", MeasureOperation.AREA))
        )
        val inner = full.copy(shapes = listOf(MeasureShape.Circle(5, 5, 2)))
        val ring = full.copy(shapes = listOf(MeasureShape.Circle(5, 5, 3, fill = false)))
        assertEquals(
            full.value(simulatorWith(full), "s")!! - inner.value(simulatorWith(inner), "s")!!,
            ring.value(simulatorWith(ring), "s"),
            "l'anneau est le disque plein moins le disque intérieur"
        )
    }

    /** Le drapeau fill ne s'écrit que pour une forme vide ; un ancien fichier reste plein. */
    @Test
    fun theFillFlagIsWrittenOnlyWhenTheShapeIsHollow() {
        val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
        val model = EntityModel(
            name = "m", entities = listOf(Entity(id = 0, name = "Proie")),
            measures = listOf(zone().copy(shapes = listOf(
                MeasureShape.Rect(0, 0, 4, 4),
                MeasureShape.Rect(0, 0, 4, 4, fill = false),
                MeasureShape.Circle(cx = 5, cy = 5, radius = 3),
                MeasureShape.Circle(cx = 5, cy = 5, radius = 3, fill = false),
            )))
        )
        val encoded = json.encodeToJsonElement(EntityModel.serializer(), model)
        val shapes = encoded.jsonObject["measures"]!!.jsonArray[0].jsonObject["shapes"]!!.jsonArray
        assertNull(shapes[0].jsonObject["fill"], "plein : le défaut ne s'écrit pas")
        assertEquals("false", shapes[1].jsonObject["fill"]!!.jsonPrimitive.content)
        assertNull(shapes[2].jsonObject["fill"])
        assertEquals("false", shapes[3].jsonObject["fill"]!!.jsonPrimitive.content)
        val loaded = json.decodeFromString(EntityModel.serializer(), encoded.toString())
        assertEquals(model.measures.first().shapes, loaded.measures.first().shapes)

        // un fichier écrit avant le drapeau : le rectangle est plein
        val legacy = """{"type":"rect","x1":0,"y1":0,"x2":4,"y2":4}"""
        assertTrue((json.decodeFromString(MeasureShape.serializer(), legacy) as MeasureShape.Rect).fill)
    }

    private fun simulatorWith(measure: Measure): Simulator = Simulator(
        EntityModel(name = "masques", entities = listOf(Entity(id = 0, name = "Proie")), measures = listOf(measure)),
        createSimulation(size = 10) { -1 }
    )

    /**
     * Le masque d'exécution est un état du simulateur : un modificateur le modifie, et le rewind
     * le ramène au design (MESURES.md §20).
     */
    @Test
    fun theRuntimeMaskCanBeEditedAndComesBackAtRewind() {
        val simulator = simulator()
        val measure = simulator.model.measures.first()
        assertEquals(2.0, measure.value(simulator, "proies"))

        simulator.sensorMask(measure).set(88, true)
        assertEquals(3.0, measure.value(simulator, "proies"), "la case (8, 8) captée voit sa proie")

        simulator.reset()
        assertEquals(2.0, measure.value(simulator, "proies"), "le rewind ramène le masque au design")
    }

    /**
     * `Set(S, id, OFF)` arrête l'échantillonnage sans figer le masque : la mesure garde son dernier
     * échantillon et reste éditable — la simulation peut servir de stencil (MESURES.md §20).
     */
    @Test
    fun aDisabledSensorStopsSamplingButKeepsItsMaskEditable() {
        val entity = Entity(id = 0, name = "Proie", movementProbability = 0.0)
        val modifier = SimulationModifier(id = 0, name = "éteint", formula = "", actions = "Set(S, 0, OFF)")
        val model = EntityModel(
            name = "éteinte", entities = listOf(entity), modifiers = listOf(modifier),
            measures = listOf(zone()),
        )
        val simulation = createSimulation(size = 10) { index -> if (index == 11) 0 else -1 }
        val simulator = Simulator(model, simulation)

        simulator.oneStep()
        assertTrue(!simulator.isMeasureActive(0), "la mesure est éteinte dès le premier pas")
        assertNull(simulator.measureSample(0, "proies"), "éteinte : aucun échantillon")

        val measure = simulator.model.measures.first()
        // la case (8, 8) est hors du rectangle : la capturer étend le masque, même éteinte
        simulator.sensorMask(measure).set(88, true)
        assertTrue(simulator.sensorMask(measure).contains(88), "le masque reste éditable")
        assertEquals(26, simulator.sensorMask(measure).count, "25 cases du design plus celle-ci")

        simulator.reset()
        assertTrue(simulator.isMeasureActive(0), "le rewind rallume ce que le modèle allumait")
        assertEquals(25, simulator.sensorMask(measure).count, "et ramène le masque au design")
    }
}
