package com.centyllion.model

import com.centyllion.i18n.English
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Exports de données personnalisés : format JSON, diagnostic, échantillonnage (sources,
 * prédicat, activation, méta-actions, rewind) et génération CSV.
 */
class ExportTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private fun modelWithExport(export: Export): EntityModel {
        val entity = Entity(
            id = 0, name = "Proie", movementProbability = 0.0,
            properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "10")),
        )
        val measure = Measure(
            id = 0, name = "Bordure",
            shapes = listOf(MeasureShape.Rect(0, 0, 3, 3)),
            properties = listOf(MeasureProperty("proies", MeasureOperation.COUNT, entity = 0)),
        )
        return EntityModel(
            name = "exports",
            entities = listOf(entity),
            fields = listOf(Field(id = 0, name = "signal")),
            measures = listOf(measure),
            exports = listOf(export),
        )
    }

    private fun simulatorWith(export: Export): Simulator {
        val model = modelWithExport(export)
        val simulation = createSimulation(size = 10) { index ->
            when (index) {
                11 -> 0 // (1, 1)
                12 -> 0 // (2, 1)
                else -> -1
            }
        }
        val simulator = Simulator(model, simulation)
        simulator.setPropertyValue(11, "masse", PropertyValue.Real(10.0))
        simulator.setPropertyValue(12, "masse", PropertyValue.Real(20.0))
        simulator.setInitialField(0, 11, 0.5f)
        return simulator
    }

    @Test
    fun anOldFileWithoutExportsLoadsWithNoExport() {
        val raw = """{"name":"ancien","grains":[]}"""
        val model = json.decodeFromString(EntityModel.serializer(), raw)
        assertTrue(model.exports.isEmpty(), "clé exports absente = aucun export")
    }

    @Test
    fun anExportRoundTripsThroughJsonWithItsDefaultsOmitted() {
        val export = Export(
            id = 2, name = "Bilan", fileName = "bilan.csv", description = "desc",
            enabled = false, separator = ExportSeparator.Semicolon,
            decimalSeparator = ExportDecimalSeparator.Comma,
            predicate = "step >= 2",
            columns = listOf(
                ExportColumn("masse_moy", ExportColumnType.NUMBER, ExportSource.AGENT_PROPERTY, aggregate = MeasureOperation.MEAN, property = "masse"),
                ExportColumn("vivant", ExportColumnType.BOOLEAN, ExportSource.FORMULA, formula = "count(0) > 0"),
            )
        )
        val model = EntityModel(exports = listOf(export))
        val text = json.encodeToString(EntityModel.serializer(), model)
        val obj = Json.parseToJsonElement(text).jsonObject
        val encoded = obj["exports"]!!.toString()
        assertFalse(encoded.contains("\"uuid\""), "uuid transient")
        val loaded = json.decodeFromString(EntityModel.serializer(), text)
        val back = loaded.exports.single()
        assertEquals(export.copy(uuid = back.uuid), back)
        assertEquals(ExportDecimalSeparator.Comma, back.decimalSeparator)
        assertEquals("step >= 2", back.predicate)
    }

    @Test
    fun defaultFieldsAreNotWritten() {
        val export = Export(id = 0, name = "E", fileName = "e.csv")
        val obj = json.encodeToJsonElement(Export.serializer(), export).jsonObject
        assertNull(obj["enabled"])
        assertNull(obj["separator"])
        assertNull(obj["decimalSeparator"])
        assertNull(obj["predicate"])
        assertNull(obj["description"])
        assertEquals("e.csv", obj["fileName"]!!.jsonPrimitive.content)
    }

    @Test
    fun namesAndFileNamesFollowTheRule() {
        assertTrue(isExportColumnName("masse_moy"))
        assertTrue(isExportColumnName("_x.1-2"))
        assertFalse(isExportColumnName("1masse"))
        assertFalse(isExportColumnName("masse moyenne"))
        assertFalse(isExportColumnName("masse+"))
        assertFalse(isExportFileName(""))
        assertTrue(isExportFileName("bilan.csv"))
    }

    @Test
    fun diagnosisReportsBadNamesColumnsAndSources() {
        val bad = Export(
            id = 0, name = "", fileName = "bad name.csv", separator = ExportSeparator.Comma,
            decimalSeparator = ExportDecimalSeparator.Comma,
            predicate = "step >",
            columns = listOf(
                ExportColumn("1col", ExportColumnType.NUMBER, ExportSource.FORMULA, formula = ""),
                ExportColumn("a", ExportColumnType.BOOLEAN, ExportSource.FORMULA, formula = "step"),
                ExportColumn("a", ExportColumnType.NUMBER, ExportSource.MEASURE, measure = 99),
            )
        )
        val model = EntityModel(exports = listOf(bad))
        val problems = model.diagnose(English)
        val messages = problems.joinToString("\n") { it.message }
        assertTrue(messages.contains("no name"), messages)
        assertTrue(messages.contains("file name"), messages)
        assertTrue(messages.contains("same character"), messages)
        assertTrue(messages.contains("invalid"), messages)
        assertTrue(messages.contains("twice"), messages)
        assertTrue(messages.contains("empty formula"), messages)
        assertTrue(messages.contains("must return a boolean") || messages.contains("logical predicate"), messages)
        assertTrue(messages.contains("sensor 99"), messages)
        assertTrue(messages.contains("Invalid predicate"), messages)
    }

    @Test
    fun columnFormulasAreValidatedInTheExportContext() {
        assertNull(validateExportFormula("step + rand(0, 1)", ExportColumnType.NUMBER))
        assertNull(validateExportFormula("count(0) > 1 && count(-1) >= 2", ExportColumnType.BOOLEAN))
        assertNull(validateExportFormula("count({0, 1}) >= 2", ExportColumnType.BOOLEAN), "count({ids}) global")
        assertNull(validateExportFormula("\"ok\"", ExportColumnType.STRING))
        assertNotNull(validateExportFormula("step", ExportColumnType.BOOLEAN), "type mismatch")
        assertNotNull(validateExportFormula("get(\"masse\") > 1", ExportColumnType.BOOLEAN), "get refused")
        assertNotNull(validateExportFormula("age(1)", ExportColumnType.NUMBER), "age(n) refused")
        assertNull(validateExportPredicate("step >= 2 && measure(0, \"proies\") > 0"))
        assertNotNull(validateExportPredicate("step"), "predicate must be boolean")
    }

    @Test
    fun theRowIsSampledAtTheEndOfEachStepAndThePredicateFiltersIt() {
        val export = Export(
            id = 0, name = "E", fileName = "e.csv", enabled = true,
            predicate = "step >= 2",
            columns = listOf(
                ExportColumn("pas", ExportColumnType.NUMBER, ExportSource.STEP),
                ExportColumn("proies", ExportColumnType.NUMBER, ExportSource.AGENT_COUNT, entity = 0),
                ExportColumn("total", ExportColumnType.NUMBER, ExportSource.TOTAL_AGENTS),
                ExportColumn("x_moy", ExportColumnType.NUMBER, ExportSource.AGENT_POSITION_X),
                ExportColumn("y_moy", ExportColumnType.NUMBER, ExportSource.AGENT_POSITION_Y),
                ExportColumn("masse", ExportColumnType.NUMBER, ExportSource.AGENT_PROPERTY, aggregate = MeasureOperation.MEAN, property = "masse"),
                ExportColumn("mesure", ExportColumnType.NUMBER, ExportSource.MEASURE, measure = 0, measureProperty = "proies"),
                ExportColumn("formule", ExportColumnType.NUMBER, ExportSource.FORMULA, formula = "measure(0, \"proies\") + count(0)"),
                ExportColumn("vivant", ExportColumnType.BOOLEAN, ExportSource.FORMULA, formula = "count(-1) > 0"),
                ExportColumn("texte", ExportColumnType.STRING, ExportSource.FORMULA, formula = "\"ok\""),
            )
        )
        val simulator = simulatorWith(export)
        simulator.oneStep()
        assertTrue(simulator.exportHistory(export).isEmpty(), "predicate false at step 1")

        simulator.oneStep()
        val rows = simulator.exportHistory(export)
        assertEquals(1, rows.size)
        val entry = rows.first()
        assertEquals(2, entry.step)
        assertEquals(
            listOf("2", "2", "2", "1.5", "1", "15", "2", "4", "TRUE", "ok"),
            entry.values.map { formatExportValue(it, ExportDecimalSeparator.Dot) }
        )
        assertEquals(ExportValue.Bool(true), entry.values[8])
        assertEquals(ExportValue.Text("ok"), entry.values[9])
        assertEquals(ExportValue.Number(15.0), entry.values[5], "masse moyenne : (10 + 20) / 2")
    }

    @Test
    fun aFieldAggregateReadsTheWholeGrid() {
        val export = Export(
            id = 0, name = "E", fileName = "e.csv",
            columns = listOf(
                ExportColumn("champ", ExportColumnType.NUMBER, ExportSource.FIELD, field = 0, aggregate = MeasureOperation.SUM)
            )
        )
        val simulator = simulatorWith(export)
        simulator.oneStep()
        val row = simulator.exportHistory(export).single()
        val value = (row.values.single() as ExportValue.Number).value
        assertTrue(value > 0.0, "la somme du champ est positive : $value")
    }

    @Test
    fun anExportTurnedOffStopsSamplingAndRewindClearsItsHistory() {
        val export = Export(
            id = 0, name = "E", fileName = "e.csv",
            columns = listOf(ExportColumn("pas", ExportColumnType.NUMBER, ExportSource.STEP))
        )
        val model = modelWithExport(export).copy(
            modifiers = listOf(
                SimulationModifier(name = "coupe", id = 0, formula = "step == 2", actions = "Set(X, 0, OFF)"),
                SimulationModifier(name = "sonde", id = 1, formula = "IsActive(X, 0)", actions = "Pause()"),
            )
        )
        val simulation = createSimulation(size = 10) { index -> if (index == 11) 0 else -1 }
        val simulator = Simulator(model, simulation)
        simulator.oneStep()
        assertEquals(1, simulator.exportHistory(model.exports.single()).size)
        simulator.oneStep()
        assertFalse(simulator.isExportActive(0), "le modificateur éteint l'export au pas 2")
        assertTrue(simulator.journal.entries.any { it.message.contains("Pause()") }, "IsActive(X, 0) lu faux après extinction")
        val count = simulator.exportHistory(model.exports.single()).size
        simulator.oneStep()
        assertEquals(count, simulator.exportHistory(model.exports.single()).size, "éteint : aucune ligne ajoutée")

        simulator.reset()
        assertTrue(simulator.isExportActive(0), "le rewind rallume l'export")
        assertTrue(simulator.exportHistory(model.exports.single()).isEmpty(), "le rewind vide l'historique")
    }

    @Test
    fun legacyPopulationFormulasMigrateToCount() {
        val export = Export(
            id = 0, name = "E", fileName = "e.csv",
            predicate = "population(0) > 1 && totalAgents() >= 2 && step > 0",
            columns = listOf(
                ExportColumn("a", ExportColumnType.NUMBER, ExportSource.FORMULA, formula = "population(0) + totalAgents()"),
                ExportColumn("b", ExportColumnType.STRING, ExportSource.FORMULA, formula = "\"population(0)\""),
            ),
        )
        val model = EntityModel(exports = listOf(export)).migrated()
        val migrated = model.exports.single()
        assertEquals("count(0) > 1 && count(-1) >= 2 && step > 0", migrated.predicate)
        assertEquals("count(0) + count(-1)", migrated.columns[0].formula)
        assertEquals("\"population(0)\"", migrated.columns[1].formula, "les chaînes sont conservées")
        assertEquals(migrated, model.migrated().exports.single(), "migration idempotente")
        assertNull(validateExportPredicate(migrated.predicate, model))
    }

    @Test
    fun exportGraphicalPredicatesUseCount() {
        val atoms = listOf(
            ExportAtom(ExportAtomKind.POPULATION, entity = 0, op = Operator.GreaterThan, constant = 3.0),
            ExportAtom(ExportAtomKind.TOTAL_AGENTS, op = Operator.GreaterThanOrEquals, constant = 5.0),
        )
        val formula = ExportPredicates.toFormula(atoms)
        assertEquals("count(0) > 3 && count(-1) >= 5", formula)
        assertEquals(atoms, ExportPredicates.fromFormula(formula))
        assertEquals(atoms, ExportPredicates.fromFormula("population(0) > 3 && totalAgents() >= 5"))
    }

    @Test
    fun writeExportQueuesARequestAndUnknownIdIsIgnored() {
        val export = Export(id = 3, name = "E", fileName = "e.csv")
        val model = modelWithExport(export).copy(
            modifiers = listOf(
                SimulationModifier(name = "ecrit", id = 0, formula = "step == 1", actions = "WriteExport(3); WriteExport(99)")
            )
        )
        val simulation = createSimulation(size = 10) { index -> if (index == 11) 0 else -1 }
        val simulator = Simulator(model, simulation)
        simulator.oneStep()
        assertEquals(listOf(3), simulator.consumeExportWriteRequests())
        assertTrue(simulator.consumeExportWriteRequests().isEmpty())
    }

    @Test
    fun csvUsesTheChosenSeparatorDecimalMarkOrderAndTypes() {
        val export = Export(
            id = 0, name = "E", fileName = "e.csv",
            separator = ExportSeparator.Semicolon, decimalSeparator = ExportDecimalSeparator.Comma,
            columns = listOf(
                ExportColumn("n", ExportColumnType.NUMBER),
                ExportColumn("b", ExportColumnType.BOOLEAN),
                ExportColumn("s", ExportColumnType.STRING),
            )
        )
        val history = listOf(
            ExportHistoryEntry(1, listOf(ExportValue.Number(1.5), ExportValue.Bool(true), ExportValue.Text("a;b"))),
            ExportHistoryEntry(2, listOf(ExportValue.Number(2.0), ExportValue.Bool(false), ExportValue.Text("x"))),
        )
        val csv = exportCsv(export, history)
        val lines = csv.split("\n")
        assertEquals("step;n;b;s", lines[0])
        assertEquals("1;1,5;TRUE;\"a;b\"", lines[1])
        assertEquals("2;2;FALSE;x", lines[2])
    }

    @Test
    fun csvFileNameAddsCsvOnlyWhenMissing() {
        assertEquals("bilan.csv", Export(fileName = "bilan").csvFileName)
        assertEquals("bilan.csv", Export(fileName = "bilan.csv").csvFileName)
        assertEquals("export_4.csv", Export(id = 4, fileName = "").csvFileName)
    }

    @Test
    fun graphicalPredicateRoundTripsOnConjunctionsAndRefusesTheRest() {
        val atoms = listOf(
            ExportAtom(ExportAtomKind.STEP, op = Operator.GreaterThanOrEquals, constant = 2.0),
            ExportAtom(ExportAtomKind.POPULATION, entity = 0, op = Operator.LessThan, constant = 10.0),
            ExportAtom(ExportAtomKind.TOTAL_AGENTS, op = Operator.NotEquals, constant = 0.0),
            ExportAtom(ExportAtomKind.MEASURE, measure = 0, property = "proies", op = Operator.GreaterThan, constant = 1.5),
        )
        val formula = ExportPredicates.toFormula(atoms)
        assertEquals(atoms, ExportPredicates.fromFormula(formula))
        assertNull(ExportPredicates.fromFormula("step > 2 || step < 0"), "disjonction non graphique")
        assertEquals(emptyList(), ExportPredicates.fromFormula(""))
    }

    @Test
    fun duplicateExportGetsANewIdUuidNameAndFileName() {
        val source = Export(id = 0, name = "Bilan", fileName = "bilan.csv")
        val model = EntityModel(exports = listOf(source, Export(id = 1, name = "Autre", fileName = "autre.csv")))
        val copy = model.duplicateExport(source)
        assertEquals("Bilan_1", copy.name)
        assertEquals("bilan_1.csv", copy.fileName)
        assertEquals(2, copy.id)
        assertTrue(copy.uuid != source.uuid)
    }
}