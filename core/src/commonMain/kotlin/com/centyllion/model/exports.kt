package com.centyllion.model

import com.benasher44.uuid.Uuid
import com.benasher44.uuid.uuid4
import com.centyllion.expression.Expression
import com.centyllion.expression.FloatValue
import com.centyllion.expression.IntegerValue
import com.centyllion.expression.StringValue
import com.centyllion.expression.Value
import com.centyllion.expression.inferType
import com.centyllion.expression.parseExpression
import com.centyllion.i18n.Locale
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.math.abs

/**
 * Exports de données personnalisés : un « objet Export » décrit un tableau (dataframe) dont les
 * colonnes sont calculées à la fin de chaque pas, puis écrit en CSV à la demande ou par la
 * méta-action `WriteExport(id)`.
 *
 * Règles :
 * - une colonne a un nom, un type unique (nombre, booléen ou chaîne) et une source : une formule
 *   libre ou une valeur prédéfinie (pas, nombre d'agents, position moyenne, agrégat de propriété
 *   d'agent, propriété de mesure, agrégat de champ) ;
 * - le prédicat global (facultatif) décide si une ligne est ajoutée au pas courant ;
 * - un séparateur de colonnes et un marqueur décimal sont propres à chaque export ;
 * - l'export est un [ModelElement] comme une mesure ou une géométrie : identité stable, témoin
 *   d'activation, méta-actions `Set(X, id, ON|OFF)` / `IsActive(X, id)`.
 */

/** Dossier (dans le dossier de travail) où sont écrits les CSV des exports. */
const val EXPORT_FOLDER = "exports"

/** Séparateur de colonnes autorisé pour un export. */
@Serializable
enum class ExportSeparator(val id: String, val character: Char) {
    @SerialName("tab") Tab("tab", '\t'),
    @SerialName("comma") Comma("comma", ','),
    @SerialName("semicolon") Semicolon("semicolon", ';'),
    @SerialName("pipe") Pipe("pipe", '|'),
    @SerialName("slash") Slash("slash", '/');

    companion object {
        fun fromId(raw: String?): ExportSeparator =
            entries.firstOrNull { it.id == raw?.trim()?.lowercase() } ?: Tab
    }
}

/** Marque décimale des nombres écrits dans le CSV d'un export. */
@Serializable
enum class ExportDecimalSeparator(val id: String, val character: Char) {
    @SerialName("dot") Dot("dot", '.'),
    @SerialName("comma") Comma("comma", ',');

    companion object {
        fun fromId(raw: String?): ExportDecimalSeparator =
            entries.firstOrNull { it.id == raw?.trim()?.lowercase() } ?: Dot
    }
}

/** Type unique d'une colonne d'export. */
@Serializable
enum class ExportColumnType {
    @SerialName("number") NUMBER,
    @SerialName("boolean") BOOLEAN,
    @SerialName("string") STRING
}

/** Source de la valeur d'une colonne. */
@Serializable
enum class ExportSource {
    @SerialName("formula") FORMULA,
    @SerialName("step") STEP,
    @SerialName("agent_count") AGENT_COUNT,
    @SerialName("total_agents") TOTAL_AGENTS,
    @SerialName("agent_position_x") AGENT_POSITION_X,
    @SerialName("agent_position_y") AGENT_POSITION_Y,
    @SerialName("agent_property") AGENT_PROPERTY,
    @SerialName("measure") MEASURE,
    @SerialName("field") FIELD
}

/**
 * Une colonne d'export : un nom obligatoire, un type unique et une source.
 *
 * Les champs facultatifs ne servent qu'à la source correspondante ; les autres sont ignorés.
 */
@Serializable
data class ExportColumn(
    val name: String = "",
    val type: ExportColumnType = ExportColumnType.NUMBER,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val source: ExportSource = ExportSource.FORMULA,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val formula: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val measure: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val measureProperty: String? = null,
    @SerialName("grain") @EncodeDefault(EncodeDefault.Mode.NEVER) val entity: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val property: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val aggregate: MeasureOperation? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val field: Int? = null,
)

/**
 * Un objet Export : identité, nom, nom de fichier CSV, séparateurs, prédicat d'ajout de ligne et
 * colonnes ordonnées.
 */
@Serializable
data class Export(
    val id: Int = 0,
    override val name: String = "",
    val fileName: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) override val description: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val enabled: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val separator: ExportSeparator = ExportSeparator.Tab,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val decimalSeparator: ExportDecimalSeparator = ExportDecimalSeparator.Dot,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val predicate: String = "",
    val columns: List<ExportColumn> = emptyList(),
    @Transient override val uuid: Uuid = uuid4(),
) : ModelElement {

    val label: String get() = name.ifBlank { "Export $id" }

    /** Nom réellement écrit : `.csv` est ajouté si l'utilisateur ne l'a pas écrit. */
    val csvFileName: String
        get() {
            val raw = fileName.trim()
            if (raw.isEmpty()) return "export_$id.csv"
            return if (raw.endsWith(".csv", ignoreCase = true)) raw else "$raw.csv"
        }
}

/**
 * Nom d'une colonne ou d'un fichier d'export : première lettre ou underscore, puis lettres,
 * chiffres, `.` ou `-` ; pas d'espace ni d'autre symbole.
 */
val exportColumnNamePattern = Regex("[A-Za-z_][A-Za-z0-9_.-]*")

fun isExportColumnName(name: String): Boolean = exportColumnNamePattern.matches(name)

/** Même règle que les colonnes ; le nom de fichier est obligatoire en plus. */
fun isExportFileName(name: String): Boolean = name.isNotBlank() && name != "." && name != ".." && isExportColumnName(name)

/**
 * Réécrit les anciennes écritures d'export `population(id)` et `totalAgents()` vers la
 * fonction unique `count(...)` : `population(id)` devient `count(id)`, `totalAgents()` devient
 * `count(-1)`. Les chaînes entre guillemets sont conservées telles quelles. Idempotent.
 */
fun migrateLegacyExportFormula(formula: String): String {
    if (formula.isEmpty()) return formula
    val out = StringBuilder(formula.length)
    var i = 0
    while (i < formula.length) {
        val c = formula[i]
        if (c == '"' || c == '\'') {
            val quote = c
            out.append(c)
            i++
            while (i < formula.length) {
                val d = formula[i]
                out.append(d)
                if (d == '\\' && i + 1 < formula.length) {
                    out.append(formula[i + 1])
                    i += 2
                    continue
                }
                i++
                if (d == quote) break
            }
            continue
        }
        if (c.isLetter() || c == '_') {
            val start = i
            i++
            while (i < formula.length && (formula[i].isLetterOrDigit() || formula[i] == '_')) i++
            val name = formula.substring(start, i)
            if (name == "population") {
                out.append("count")
                continue
            }
            if (name == "totalAgents") {
                var j = i
                while (j < formula.length && formula[j].isWhitespace()) j++
                if (j < formula.length && formula[j] == '(') {
                    var k = j + 1
                    while (k < formula.length && formula[k].isWhitespace()) k++
                    if (k < formula.length && formula[k] == ')') {
                        out.append("count(-1)")
                        i = k + 1
                        continue
                    }
                }
            }
            out.append(name)
            continue
        }
        out.append(c)
        i++
    }
    return out.toString()
}

/** Valeur typée d'une cellule d'export. */
sealed interface ExportValue {
    data class Number(val value: Double) : ExportValue
    data class Bool(val value: Boolean) : ExportValue
    data class Text(val value: String) : ExportValue
}

/** Une ligne de l'historique d'un export : le pas et les valeurs des colonnes, dans l'ordre. */
data class ExportHistoryEntry(val step: Int, val values: List<ExportValue?>)

/** Formate un nombre pour le CSV avec le marqueur décimal choisi. */
fun formatExportNumber(value: Double, decimalSeparator: ExportDecimalSeparator): String {
    if (value.isNaN()) return "NaN"
    if (value == Double.POSITIVE_INFINITY) return "Inf"
    if (value == Double.NEGATIVE_INFINITY) return "-Inf"
    val text = if (value == value.toLong().toDouble() && abs(value) < 1e15) value.toLong().toString()
    else value.toString().replace('.', decimalSeparator.character)
    return text
}

/** Formate une valeur de cellule ; une valeur absente donne une cellule vide. */
fun formatExportValue(value: ExportValue?, decimalSeparator: ExportDecimalSeparator): String = when (value) {
    null -> ""
    is ExportValue.Number -> formatExportNumber(value.value, decimalSeparator)
    is ExportValue.Bool -> if (value.value) "TRUE" else "FALSE"
    is ExportValue.Text -> value.value
}

/** Échappe une cellule CSV : guillemets si elle contient le séparateur, un guillemet ou un saut de ligne. */
fun csvExportField(value: String, separator: Char): String {
    val needsQuotes = value.any { it == separator || it == '"' || it == '\n' || it == '\r' }
    return if (needsQuotes) "\"${value.replace("\"", "\"\"")}\"" else value
}

/**
 * Texte CSV d'un export : en-tête `(step)` suivi des noms de colonnes dans l'ordre, puis une
 * ligne par entrée de l'historique.
 */
fun exportCsv(export: Export, history: List<ExportHistoryEntry>): String {
    val separator = export.separator.character
    val header = (listOf("step") + export.columns.map { it.name })
        .joinToString(separator.toString()) { csvExportField(it, separator) }
    val lines = history.map { entry ->
        val cells = ArrayList<String>(1 + entry.values.size)
        cells.add(entry.step.toString())
        entry.values.forEach { cells.add(formatExportValue(it, export.decimalSeparator)) }
        cells.joinToString(separator.toString()) { csvExportField(it, separator) }
    }
    return (listOf(header) + lines).joinToString("\n")
}

// ------------------------------------------------------------------ évaluation des sources

private fun propertyNumber(simulator: Simulator, cell: Int, name: String): Double? {
    if (name == AGE_PROPERTY) return simulator.ageAt(cell).toDouble()
    val value = simulator.propertyValue(cell, name)
    return when (value) {
        is PropertyValue.Real -> value.value
        is PropertyValue.Integer -> value.value.toDouble()
        is PropertyValue.Bool -> if (value.value) 1.0 else 0.0
        is PropertyValue.Vector -> value.x
        is PropertyValue.Matrix -> null
        is PropertyValue.Text -> null
        null -> null
    }
}

private fun aggregate(values: List<Double>, operation: MeasureOperation?): Double {
    if (values.isEmpty()) return 0.0
    return when (operation ?: MeasureOperation.SUM) {
        MeasureOperation.SUM -> values.sum()
        MeasureOperation.MEAN -> values.sum() / values.size
        MeasureOperation.MIN -> values.min()
        MeasureOperation.MAX -> values.max()
        else -> values.sum()
    }
}

private fun simulateValueToExport(value: Value, type: ExportColumnType): ExportValue? = when (type) {
    ExportColumnType.NUMBER -> when (value) {
        is IntegerValue -> ExportValue.Number(value.value.toDouble())
        is FloatValue -> ExportValue.Number(value.value.toDouble())
        else -> null
    }
    ExportColumnType.BOOLEAN -> when (value) {
        is com.centyllion.expression.BooleanValue -> ExportValue.Bool(value.value)
        else -> null
    }
    ExportColumnType.STRING -> when (value) {
        is StringValue -> ExportValue.Text(value.value)
        else -> null
    }
}

/**
 * Valeur d'une colonne à la fin du pas. [cache] garde les expressions analysées ; l'évaluateur
 * doit déjà être réglé en contexte d'export (coordonnées absolues, tests d'état et fonctions
 * globales autorisées).
 */
fun evaluateExportColumn(
    column: ExportColumn,
    simulator: Simulator,
    evaluator: NetbioDynEvaluator,
    cache: MutableMap<String, Expression>
): ExportValue? {
    return when (column.source) {
        ExportSource.FORMULA -> {
            if (column.formula.isBlank()) return null
            val expression = cache.getOrPut("formula:" + column.formula) {
                column.formula.parseExpression()
            }
            val value = runCatching { evaluator.evaluate(expression) }.getOrNull() ?: return null
            simulateValueToExport(value, column.type)
        }

        ExportSource.STEP -> ExportValue.Number(simulator.step.toDouble())

        ExportSource.AGENT_COUNT -> {
            val entity = column.entity ?: return ExportValue.Number(0.0)
            ExportValue.Number(simulator.agents.count { it == entity }.toDouble())
        }

        ExportSource.TOTAL_AGENTS ->
            ExportValue.Number(simulator.agents.count { it >= 0 }.toDouble())

        ExportSource.AGENT_POSITION_X, ExportSource.AGENT_POSITION_Y -> {
            val width = simulator.simulation.width.coerceAtLeast(1)
            val entity = column.entity
            var count = 0
            var sum = 0.0
            for (cell in simulator.agents.indices) {
                val agent = simulator.agents[cell]
                if (agent < 0) continue
                if (entity != null && agent != entity) continue
                val coordinate = if (column.source == ExportSource.AGENT_POSITION_X) cell % width else cell / width
                sum += coordinate
                count += 1
            }
            ExportValue.Number(if (count == 0) 0.0 else sum / count)
        }

        ExportSource.AGENT_PROPERTY -> {
            val property = column.property ?: return ExportValue.Number(0.0)
            val entity = column.entity
            val values = ArrayList<Double>()
            for (cell in simulator.agents.indices) {
                val agent = simulator.agents[cell]
                if (agent < 0) continue
                if (entity != null && agent != entity) continue
                val owner = simulator.model.entityForId(agent) ?: continue
                if (owner.property(property) == null) continue
                propertyNumber(simulator, cell, property)?.let { values.add(it) }
            }
            ExportValue.Number(aggregate(values, column.aggregate))
        }

        ExportSource.MEASURE -> {
            val id = column.measure
            val property = column.measureProperty
            val value = if (id != null && !property.isNullOrBlank()) simulator.measureSample(id, property) ?: 0.0 else 0.0
            ExportValue.Number(value)
        }

        ExportSource.FIELD -> {
            val fieldId = column.field
            val data = fieldId?.let { simulator.field(it) } ?: return ExportValue.Number(0.0)
            val values = ArrayList<Double>(data.size)
            for (value in data) values.add(value.toDouble())
            ExportValue.Number(aggregate(values, column.aggregate))
        }
    }
}

/** Évalue le prédicat global d'ajout de ligne ; un prédicat vide vaut vrai. */
fun evaluateExportPredicate(
    export: Export,
    simulator: Simulator,
    evaluator: NetbioDynEvaluator,
    cache: MutableMap<String, Expression>
): Boolean {
    if (export.predicate.isBlank()) return true
    val expression = cache.getOrPut("predicate:" + export.predicate) {
        export.predicate.parseExpression()
    }
    return runCatching { evaluator.evaluate(expression).boolean }.getOrDefault(false)
}

// ------------------------------------------------------------------ prédicat graphique

/** Atome du prédicat graphique d'un export (mode Avancé). */
enum class ExportAtomKind { STEP, POPULATION, TOTAL_AGENTS, MEASURE }

/**
 * Une ligne du prédicat graphique d'un export. La formule canonique correspondante est :
 * `step <op> n`, `count(id) <op> n` (id = -1 pour tous les agents), ou
 * `measure(id, "propriété") <op> n`. Les anciennes écritures `population(id)` et
 * `totalAgents()` sont migrées vers `count(...)` au chargement.
 */
data class ExportAtom(
    val kind: ExportAtomKind = ExportAtomKind.STEP,
    val entity: Int? = null,
    val measure: Int? = null,
    val property: String? = null,
    val op: Operator = Operator.GreaterThan,
    val constant: Double = 0.0,
)

/**
 * Conversions entre lignes graphiques et formule du prédicat d'export : même contrat que
 * `BoundaryPredicates` — la formule est la seule forme stockée, les lignes n'en sont qu'une
 * lecture en conjonction (`&&`). Toute autre formule s'édite en mode Expert.
 */
object ExportPredicates {

    private val stepAtom = Regex("""^step\s*(==|!=|<=|>=|<|>)\s*(-?\d+(?:\.\d+)?)$""")
    private val countAtom = Regex("""^count\(\s*(-?\d+)\s*\)\s*(==|!=|<=|>=|<|>)\s*(-?\d+(?:\.\d+)?)$""")
    // compatibilité de lecture des formules non encore migrées
    private val populationAtom = Regex("""^population\(\s*(\d+)\s*\)\s*(==|!=|<=|>=|<|>)\s*(-?\d+(?:\.\d+)?)$""")
    private val totalAtom = Regex("""^totalAgents\(\s*\)\s*(==|!=|<=|>=|<|>)\s*(-?\d+(?:\.\d+)?)$""")
    private val measureAtom = Regex("""^measure\(\s*(-?\d+)\s*,\s*"([^"]+)"\s*\)\s*(==|!=|<=|>=|<|>)\s*(-?\d+(?:\.\d+)?)$""")

    private fun Operator.token(): String = when (this) {
        Operator.Equals -> "=="
        Operator.NotEquals -> "!="
        Operator.LessThan -> "<"
        Operator.LessThanOrEquals -> "<="
        Operator.GreaterThan -> ">"
        Operator.GreaterThanOrEquals -> ">="
    }

    private fun tokenOperator(token: String): Operator = when (token) {
        "==" -> Operator.Equals
        "!=" -> Operator.NotEquals
        "<" -> Operator.LessThan
        "<=" -> Operator.LessThanOrEquals
        ">" -> Operator.GreaterThan
        else -> Operator.GreaterThanOrEquals
    }

    private fun number(value: Double): String =
        if (value % 1.0 == 0.0 && abs(value) < 1e15) value.toLong().toString() else value.toString()

    fun toFormula(atoms: List<ExportAtom>): String = atoms.joinToString(" && ") { atom ->
        val head = when (atom.kind) {
            ExportAtomKind.STEP -> "step"
            ExportAtomKind.POPULATION -> "count(${atom.entity ?: -1})"
            ExportAtomKind.TOTAL_AGENTS -> "count(-1)"
            ExportAtomKind.MEASURE -> "measure(${atom.measure ?: 0}, \"${atom.property ?: ""}\")"
        }
        "$head ${atom.op.token()} ${number(atom.constant)}"
    }

    fun fromFormula(formula: String): List<ExportAtom>? {
        if (formula.isBlank()) return emptyList()
        val atoms = mutableListOf<ExportAtom>()
        for (rawPart in formula.split("&&")) {
            val part = rawPart.trim().removeSurrounding("(", ")").trim()
            val step = stepAtom.matchEntire(part)
            if (step != null) {
                atoms += ExportAtom(
                    ExportAtomKind.STEP,
                    op = tokenOperator(step.groupValues[1]),
                    constant = step.groupValues[2].toDouble()
                )
                continue
            }
            val count = countAtom.matchEntire(part)
            if (count != null) {
                val id = count.groupValues[1].toIntOrNull()
                atoms += ExportAtom(
                    if (id == -1) ExportAtomKind.TOTAL_AGENTS
                    else ExportAtomKind.POPULATION,
                    entity = id?.takeIf { it >= 0 },
                    op = tokenOperator(count.groupValues[2]),
                    constant = count.groupValues[3].toDouble()
                )
                continue
            }
            val population = populationAtom.matchEntire(part)
            if (population != null) {
                atoms += ExportAtom(
                    ExportAtomKind.POPULATION, entity = population.groupValues[1].toIntOrNull()?.takeIf { it >= 0 },
                    op = tokenOperator(population.groupValues[2]), constant = population.groupValues[3].toDouble()
                )
                continue
            }
            val total = totalAtom.matchEntire(part)
            if (total != null) {
                atoms += ExportAtom(ExportAtomKind.TOTAL_AGENTS, op = tokenOperator(total.groupValues[1]), constant = total.groupValues[2].toDouble())
                continue
            }
            val measure = measureAtom.matchEntire(part)
            if (measure != null) {
                atoms += ExportAtom(
                    ExportAtomKind.MEASURE, measure = measure.groupValues[1].toIntOrNull(),
                    property = measure.groupValues[2], op = tokenOperator(measure.groupValues[3]),
                    constant = measure.groupValues[4].toDouble()
                )
                continue
            }
            // `population(-1)` n'a pas d'atome Population : c'est le total des agents
            if (part.startsWith("population(")) {
                val all = Regex("""^population\(\s*-1\s*\)\s*(==|!=|<=|>=|<|>)\s*(-?\d+(?:\.\d+)?)$""").matchEntire(part)
                if (all != null) {
                    atoms += ExportAtom(ExportAtomKind.TOTAL_AGENTS, op = tokenOperator(all.groupValues[1]), constant = all.groupValues[2].toDouble())
                    continue
                }
            }
            return null
        }
        return atoms
    }
}

// ------------------------------------------------------------------ diagnostic

/**
 * Ce que le diagnostic signale pour un export : nom ou fichier manquant/invalide/en double,
 * séparateur et marque décimale identiques, colonnes sans nom ou invalides/en double, sources
 * incomplètes ou citant un élément inexistant, formule vide ou de mauvais type, prédicat
 * invalide.
 */
fun Export.diagnose(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    if (name.isBlank()) {
        result.add(Problem(this, "Name", locale.i18n("An export has no name")))
    } else if (model.exports.count { it.name == name } > 1) {
        result.add(Problem(this, "Name", locale.i18n("The export name '%0' is used twice", name)))
    }
    when {
        fileName.isBlank() -> result.add(Problem(this, "File name", locale.i18n("An export needs a file name")))
        !isExportFileName(fileName.trim()) -> result.add(
            Problem(
                this, "File name",
                locale.i18n(
                    "The file name '%0' is invalid: a letter or _ first, then letters, digits, '.' or '-', no space",
                    fileName
                )
            )
        )
        model.exports.count { it.fileName.trim().equals(fileName.trim(), ignoreCase = true) } > 1 ->
            result.add(Problem(this, "File name", locale.i18n("The file name '%0' is used twice; one file would overwrite the other", fileName)))
    }
    if (separator.character == decimalSeparator.character) {
        result.add(
            Problem(
                this, "Separator",
                locale.i18n("The column separator and the decimal mark are the same character: the CSV will be ambiguous"),
                warning = true
            )
        )
    }
    if (columns.isEmpty()) {
        result.add(Problem(this, "Columns", locale.i18n("The export '%0' has no column", label), warning = true))
    }
    val names = mutableSetOf<String>()
    columns.forEach { column ->
        val label = column.name.ifBlank { "?" }
        when {
            column.name.isBlank() -> result.add(Problem(this, "Columns", locale.i18n("An export column has no name")))
            !isExportColumnName(column.name) -> result.add(
                Problem(
                    this, "Columns",
                    locale.i18n(
                        "The column name '%0' is invalid: a letter or _ first, then letters, digits, '.' or '-', no other character",
                        column.name
                    )
                )
            )
            !names.add(column.name) -> result.add(Problem(this, "Columns", locale.i18n("The export declares the column '%0' twice", column.name)))
        }
        when (column.source) {
            ExportSource.FORMULA -> {
                if (column.formula.isBlank()) {
                    result.add(Problem(this, "Columns", locale.i18n("The column '%0' has an empty formula", label)))
                } else {
                    validateExportFormula(column.formula, column.type, model)?.let { error ->
                        result.add(Problem(this, "Columns", locale.i18n("Column '%0': %1", label, error)))
                    }
                }
            }

            ExportSource.STEP, ExportSource.TOTAL_AGENTS -> {
                if (column.type != ExportColumnType.NUMBER) {
                    result.add(Problem(this, "Columns", locale.i18n("Column '%0' is a number: its type must be Number", label)))
                }
            }

            ExportSource.AGENT_COUNT -> {
                val entity = column.entity
                if (entity == null) result.add(Problem(this, "Columns", locale.i18n("Column '%0' needs an agent type", label)))
                else if (model.entityForId(entity) == null) result.add(
                    Problem(this, "Columns", locale.i18n("Column '%0' cites the agent type %1, which does not exist", label, entity))
                )
                if (column.type != ExportColumnType.NUMBER) result.add(
                    Problem(this, "Columns", locale.i18n("Column '%0' is a number: its type must be Number", label))
                )
            }

            ExportSource.AGENT_POSITION_X, ExportSource.AGENT_POSITION_Y -> {
                column.entity?.let { entity ->
                    if (model.entityForId(entity) == null) result.add(
                        Problem(this, "Columns", locale.i18n("Column '%0' cites the agent type %1, which does not exist", label, entity))
                    )
                }
                if (column.type != ExportColumnType.NUMBER) result.add(
                    Problem(this, "Columns", locale.i18n("Column '%0' is a number: its type must be Number", label))
                )
            }

            ExportSource.AGENT_PROPERTY -> {
                column.entity?.let { entity ->
                    if (model.entityForId(entity) == null) result.add(
                        Problem(this, "Columns", locale.i18n("Column '%0' cites the agent type %1, which does not exist", label, entity))
                    )
                }
                val property = column.property
                when {
                    property.isNullOrBlank() -> result.add(Problem(this, "Columns", locale.i18n("Column '%0' needs an agent property name", label)))
                    property != AGE_PROPERTY && model.entities.none { it.property(property) != null } ->
                        result.add(Problem(this, "Columns", locale.i18n("No agent type declares the property '%0', read by column '%1'", property, label)))
                }
                if (column.aggregate == null || column.aggregate !in setOf(
                        MeasureOperation.SUM, MeasureOperation.MEAN, MeasureOperation.MIN, MeasureOperation.MAX
                    )
                ) {
                    result.add(Problem(this, "Columns", locale.i18n("Column '%0' needs a numeric aggregate (sum, mean, min or max)", label)))
                }
                if (column.type != ExportColumnType.NUMBER) result.add(
                    Problem(this, "Columns", locale.i18n("Column '%0' is a number: its type must be Number", label))
                )
            }

            ExportSource.MEASURE -> {
                val measure = column.measure?.let { model.measures.firstOrNull { m -> m.id == it } }
                when {
                    column.measure == null -> result.add(Problem(this, "Columns", locale.i18n("Column '%0' needs a sensor", label)))
                    measure == null -> result.add(Problem(this, "Columns", locale.i18n("Column '%0' cites the sensor %1, which does not exist", label, column.measure)))
                    column.measureProperty.isNullOrBlank() -> result.add(Problem(this, "Columns", locale.i18n("Column '%0' needs a sensor property", label)))
                    measure.properties.none { it.name == column.measureProperty } ->
                        result.add(Problem(this, "Columns", locale.i18n("The sensor '%0' has no property '%1'", measure.label, column.measureProperty)))
                }
                if (column.type != ExportColumnType.NUMBER) result.add(
                    Problem(this, "Columns", locale.i18n("Column '%0' is a number: its type must be Number", label))
                )
            }

            ExportSource.FIELD -> {
                val fieldId = column.field
                when {
                    fieldId == null -> result.add(Problem(this, "Columns", locale.i18n("Column '%0' needs a field", label)))
                    model.fields.none { it.id == fieldId } ->
                        result.add(Problem(this, "Columns", locale.i18n("Column '%0' cites the field %1, which does not exist", label, fieldId)))
                }
                if (column.aggregate == null || column.aggregate !in setOf(
                        MeasureOperation.SUM, MeasureOperation.MEAN, MeasureOperation.MIN, MeasureOperation.MAX
                    )
                ) {
                    result.add(Problem(this, "Columns", locale.i18n("Column '%0' needs a numeric aggregate (sum, mean, min or max)", label)))
                }
                if (column.type != ExportColumnType.NUMBER) result.add(
                    Problem(this, "Columns", locale.i18n("Column '%0' is a number: its type must be Number", label))
                )
            }
        }
    }
    if (predicate.isNotBlank()) {
        validateExportPredicate(predicate, model)?.let { error ->
            result.add(Problem(this, "Predicate", locale.i18n("Invalid predicate: %0", error)))
        }
    }
}
