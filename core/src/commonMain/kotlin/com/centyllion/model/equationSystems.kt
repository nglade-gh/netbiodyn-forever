package com.centyllion.model

import com.benasher44.uuid.Uuid
import com.benasher44.uuid.uuid4
import com.centyllion.expression.ExprType
import com.centyllion.expression.containsFunctionCall
import com.centyllion.expression.Expression
import com.centyllion.expression.inferType
import com.centyllion.expression.parseExpression
import com.centyllion.i18n.Locale
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** Kind of an equation system: coupled ODEs on agents/variables, explicit PDEs on fields,
 *  a field's historical formula promoted to a rate equation, or a continuous kernel automaton. */
const val SYSTEM_KIND_ODE = "ode"
const val SYSTEM_KIND_FIELD = "field"
const val SYSTEM_KIND_FORMULA = "formula"
const val SYSTEM_KIND_KERNEL = "kernel"

const val SYSTEM_TARGET_AGENT = "agent"
const val SYSTEM_TARGET_VARIABLES = "variables"
const val SYSTEM_TARGET_FIELD = "field"

const val SYSTEM_METHOD_EULER = "euler"

@Serializable
data class EquationTarget(
    /** `agent`, `variables` or `field`. */
    val kind: String = SYSTEM_TARGET_AGENT,
    @SerialName("grain") @EncodeDefault(EncodeDefault.Mode.NEVER) val entity: Int = -1,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val properties: List<String> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val variables: List<String> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val fields: List<Int> = emptyList(),
)

@Serializable
data class SystemEquation(
    /** State name: an agent property, a global variable, or a field name. */
    val state: String = "",
    /** Right-hand side of `d(state)/dt = rate`. */
    val rate: String = "",
)

@Serializable
data class SystemKernel(
    /** `lenia` or `smoothlife`. */
    val preset: String = "lenia",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val radius: Int = 13,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val innerRadius: Int = 3,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val core: String = "polynomial",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val rank: Int = 1,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val beta: List<Double> = listOf(1.0),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val growth: String = "gaussian",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val mu: Double = 0.15,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val sigma: Double = 0.015,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val birth1: Double = 0.278,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val birth2: Double = 0.365,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val survival1: Double = 0.267,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val survival2: Double = 0.445,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val alphaN: Double = 0.028,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val alphaM: Double = 0.147,
)

/**
 * A system of evolution equations, sibling of a behaviour. It carries no state of its own:
 * its target state lives in agent properties, global variables or fields. The equations are
 * integrated by an explicit scheme on the state at the end of the step, so behaviours read the
 * previous value and the next step sees the new one; a field driven by a system skips its
 * built-in diffusion/decay/formula.
 */
/** Lien d'un système d'équation engendré vers la diffusion/demi-vie d'un champ. */
@Serializable
data class FieldProxySystem(
    val fieldId: Int,
)

@Serializable
data class EquationSystem(
    override val name: String = "",
    override val description: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val id: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val enabled: Boolean = true,
    val kind: String = SYSTEM_KIND_ODE,
    val target: EquationTarget = EquationTarget(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val equations: List<SystemEquation> = emptyList(),
    /**
     * Conditions initiales des champs pilotés : nom du champ -> expression évaluée case par case
     * au premier pas (les champs absents restent à leur valeur courante). Absent des systèmes ODE
     * et des fichiers qui n'en déclarent pas.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val initial: Map<String, String> = emptyMap(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val method: String = SYSTEM_METHOD_EULER,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val dt: Double = 1.0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val substeps: Int = 1,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val kernel: SystemKernel? = null,
    /** Non nul pour un système engendré par la diffusion/demi-vie du champ [FieldProxySystem.fieldId]. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val fieldProxy: FieldProxySystem? = null,
    @Transient override val uuid: Uuid = uuid4(),
) : ModelElement {

    fun label(long: Boolean = false) = when {
        long && description.isNotBlank() -> description
        name.isNotBlank() -> name
        else -> "$id"
    }

}

// ---------------------------------------------------------------------------
// Expression translation and compilation
// ---------------------------------------------------------------------------

/**
 * Transforms an equation expression into the model formula language:
 * - bare agent properties become `get("prop")`;
 * - bare global variables become `get(P, "var")`;
 * - bare field names become `field(id)`, and the field operators `laplacian(name)`,
 *   `gradx(name)`, `grady(name)` and the first two arguments of `chemotaxis(n, c, ...)`
 *   become field ids for a field system.
 *
 * Strings and function names are preserved. This keeps the stored equation readable while the
 * evaluator reuses the existing formula engine (including property and field access).
 */
fun transformSystemRate(
    rate: String,
    properties: Map<String, String> = emptyMap(),
    variables: Map<String, String> = emptyMap(),
    fields: Map<String, Int> = emptyMap(),
    laplacianFields: Map<String, Int> = emptyMap(),
): String {
    var text = rate
    if (fields.isNotEmpty()) {
        // opérateurs qui attendent un identifiant de champ, pas sa valeur : ne pas laisser la
        // substitution générale les transformer en field(id)
        val fieldOperator = Regex("\\b(laplacian|gradx|grady)\\s*\\(\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*\\)")
        text = fieldOperator.replace(text) { m ->
            val id = fields[m.groupValues[2]] ?: return@replace m.value
            "${m.groupValues[1]}($id)"
        }
        val chemo = Regex("\\bchemotaxis\\s*\\(\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*,\\s*([A-Za-z_][A-Za-z0-9_]*)")
        text = chemo.replace(text) { m ->
            val density = fields[m.groupValues[1]]
            val attractant = fields[m.groupValues[2]]
            if (density == null || attractant == null) m.value else "chemotaxis($density, $attractant"
        }
    }
    val out = StringBuilder()
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '"' || c == '\'') {
            val quote = c
            out.append(c)
            i++
            while (i < text.length) {
                val d = text[i]
                out.append(d)
                if (d == '\\' && i + 1 < text.length) {
                    out.append(text[i + 1])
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
            while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_')) i++
            val name = text.substring(start, i)
            var j = i
            while (j < text.length && text[j].isWhitespace()) j++
            val isCall = j < text.length && text[j] == '('
            val replacement = when {
                isCall -> null
                properties.containsKey(name) -> properties[name]
                variables.containsKey(name) -> variables[name]
                fields.containsKey(name) -> "field(${fields[name]})"
                else -> null
            }
            out.append(replacement ?: name)
            continue
        }
        out.append(c)
        i++
    }
    return out.toString()
}

/** Noms du contexte spatial et de simulation que les variables globales ne remplacent pas dans une EDP. */
private val FIELD_BUILTIN_NAMES = setOf("x", "y", "z", "step", "current", "P")

private fun systemRateNames(
    system: EquationSystem,
    model: EntityModel,
): Triple<Map<String, String>, Map<String, String>, Map<String, Int>> {
    val properties = mutableMapOf<String, String>()
    val variables = mutableMapOf<String, String>()
    val fields = mutableMapOf<String, Int>()
    when (system.kind) {
        SYSTEM_KIND_ODE -> {
            if (system.target.kind == SYSTEM_TARGET_AGENT) {
                val entity = model.entityForId(system.target.entity)
                entity?.properties?.forEach { properties[it.name] = "get(\"${it.name}\")" }
                properties[AGE_PROPERTY] = "get(\"$AGE_PROPERTY\")"
            }
            // Global variables are readable in both ODE target kinds; a property of the same name
            // takes precedence for agent targets, so insert variables only when absent.
            model.variables.forEach {
                if (!variables.containsKey(it.name)) variables[it.name] = "get(P, \"${it.name}\")"
            }
        }
        SYSTEM_KIND_FIELD, SYSTEM_KIND_FORMULA, SYSTEM_KIND_KERNEL -> {
            model.fields.forEach { field ->
                if (field.name.isNotBlank() && !fields.containsKey(field.name)) fields[field.name] = field.id
            }
            // Les variables globales se lisent aussi par leur nom nu dans une équation de champ,
            // sauf les noms réservés au contexte spatial (x, y, z, step, current, P) et les noms
            // déjà portés par un champ (le champ ciblé garde la priorité).
            model.variables.forEach { variable ->
                if (variable.name !in FIELD_BUILTIN_NAMES && !fields.containsKey(variable.name) &&
                    !variables.containsKey(variable.name)) {
                    variables[variable.name] = "get(P, \"${variable.name}\")"
                }
            }
        }
    }
    return Triple(properties, variables, fields)
}

/** Field ids of a field/kernel system, resolved by name from the target list. */
fun EquationSystem.targetFieldIds(model: EntityModel): List<Int> =
    target.fields.mapNotNull { model.fieldForId(it)?.id }

/** Field names of a field/kernel system. */
fun EquationSystem.targetFieldNames(model: EntityModel): List<String> =
    target.fields.mapNotNull { model.fieldForId(it)?.name?.takeIf { name -> name.isNotBlank() } }

/** Transformed rate for one equation of this system. */
fun EquationSystem.transformedRate(equation: SystemEquation, model: EntityModel): String {
    val (properties, variables, fields) = systemRateNames(this, model)
    return when (kind) {
        SYSTEM_KIND_ODE -> transformSystemRate(
            equation.rate,
            properties = properties,
            variables = variables,
        )
        SYSTEM_KIND_FIELD -> transformSystemRate(
            equation.rate,
            variables = variables,
            fields = fields,
            laplacianFields = fields,
        )
        SYSTEM_KIND_FORMULA -> transformSystemRate(
            equation.rate,
            variables = variables,
            fields = fields,
        )
        SYSTEM_KIND_KERNEL -> transformSystemRate(
            equation.rate,
            variables = variables,
        )
        else -> equation.rate
    }
}

/** Parses all equations of a system; unknown/malformed expressions throw. */
fun EquationSystem.compiledRates(model: EntityModel): Map<String, Expression> =
    equations.associate { it.state to transformedRate(it, model).parseExpression() }

/** Static check of one rate expression. Returns an error message, or null when valid. */
fun validateSystemRate(
    system: EquationSystem,
    equation: SystemEquation,
    model: EntityModel,
): String? {
    val transformed = system.transformedRate(equation, model)
    val parsed = try {
        transformed.parseExpression()
    } catch (e: Exception) {
        return e.message ?: "invalid expression"
    }
    // Contexte sans case courante : une EDO sur variables globales ou une condition globale
    // (traitée par un autre validateur). Les fonctions de voisinage y sont remplacées par count
    // dans toute la grille ou refusées avec un message explicite.
    val cellContext = !(system.kind == SYSTEM_KIND_ODE && system.target.kind == SYSTEM_TARGET_VARIABLES)
    parsed.reactiveAccessError("un système d'équations")?.let { return it }
    parsed.stateTestName()?.let { return misplacedStateTest(it, "an equation system") }
    if (parsed.containsFunctionCall("age")) {
        return "age(n) reads behaviour reactives: use ageAt(x, y) in an equation system"
    }
    parsed.onAgentError()?.let { return it }
    parsed.neighbourSetError()?.let { return it }
    parsed.neighbourSetEntityIds().firstOrNull { id -> model.entities.none { it.id == id } }?.let {
        return "Agent with id $it doesn't exist for this agent list"
    }
    if (!cellContext) {
        listOf("x", "y", "z").firstOrNull { parsed.containsVariableCall(it) }?.let {
            return "$it is a cell coordinate: an ODE on global variables has no current cell; use agent(x, y), ageAt(x, y), field(id, x, y) or count(id)"
        }
        if (parsed.containsCellGet()) {
            return "get(…) reads the cell of a behaviour: an ODE on global variables has no current cell; use agent(x, y), ageAt(x, y), field(id, x, y), measure(…) or get(P, \"name\")"
        }
        if (parsed.containsFunctionCallWithArity("field") { it < 3 }) {
            return "field(id) reads the current cell: in an ODE on global variables write field(id, x, y)"
        }
        val cellOnly = listOf("countEmpty", "onAgent") + neighbourSetFunctions
        cellOnly.firstOrNull { parsed.containsFunctionCall(it) }?.let { name ->
            return "$name() reads the neighbourhood of a cell: in an ODE on global variables use count(id), count(-1), count(-2) or count(id, x, y)"
        }
    }
    val evaluator = createEvaluator().also {
        // laplacian n'est autorisé que dans une EDP ; une EDO, une formule de champ et un noyau
        // ne disposent pas de l'opérateur spatial.
        it.solverMode = system.kind == SYSTEM_KIND_FIELD
        it.globalVariableDefinitions = model.variables.associateBy { variable -> variable.name }
    }
    val errors = evaluator.check(parsed)
    if (errors.isNotEmpty()) return errors.first().message
    return try {
        val type = parsed.inferType(model.variables.expressionTypes())
        if (type != ExprType.Number) "The rate must be a number" else null
    } catch (e: Exception) {
        e.message
    }
}

/** Vrai si l'arbre contient un appel de [name] dont le nombre d'arguments satisfait [predicate]. */
private fun Expression.containsFunctionCallWithArity(name: String, predicate: (Int) -> Boolean): Boolean {
    if (this is com.centyllion.expression.FunctionCall && this.name.content == name &&
        predicate(arguments.size)) return true
    return children.filterIsInstance<Expression>().any { it.containsFunctionCallWithArity(name, predicate) }
}

/** Vrai si l'arbre lit une variable de ce nom (hors `get(P, …)` dont P est traité à part). */
private fun Expression.containsVariableCall(name: String): Boolean {
    if (this is com.centyllion.expression.VariableCall && this.name.content == name) return true
    return children.filterIsInstance<Expression>().any { it.containsVariableCall(name) }
}

// ---------------------------------------------------------------------------
// Diagnostics
// ---------------------------------------------------------------------------

fun EquationSystem.diagnose(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    if (kind !in setOf(SYSTEM_KIND_ODE, SYSTEM_KIND_FIELD, SYSTEM_KIND_FORMULA, SYSTEM_KIND_KERNEL)) {
        result.add(Problem(this, "Kind", locale.i18n("Unknown equation system kind '%0'", kind)))
        return
    }
    if (method != SYSTEM_METHOD_EULER) {
        result.add(Problem(this, "Method", locale.i18n("Unknown integration method '%0' (only euler is available)", method)))
    }
    if (!dt.isFinite() || dt <= 0.0) {
        result.add(Problem(this, "Step", locale.i18n("dt must be a positive finite number")))
    }
    if (substeps < 1 || substeps > 100) {
        result.add(Problem(this, "Substeps", locale.i18n("Substeps must be between 1 and 100")))
    }
    when (kind) {
        SYSTEM_KIND_ODE -> diagnoseOde(model, locale, result)
        SYSTEM_KIND_FIELD -> diagnoseField(model, locale, result)
        SYSTEM_KIND_FORMULA -> diagnoseFieldFormula(model, locale, result)
        SYSTEM_KIND_KERNEL -> diagnoseKernel(model, locale, result)
    }
    if (equations.map { it.state }.distinct().size != equations.size) {
        result.add(Problem(this, "Equations", locale.i18n("A state is declared twice in this equation system")))
    }
}

fun diagnoseEquationSystemOverlaps(
    systems: List<EquationSystem>,
    model: EntityModel,
    locale: Locale,
    result: MutableList<Problem>,
) {
    val owners = mutableMapOf<String, Pair<String, EquationSystem>>()
    for (system in systems.filter { it.enabled }) {
        val entries = when (system.kind) {
            SYSTEM_KIND_ODE -> when (system.target.kind) {
                SYSTEM_TARGET_AGENT -> system.target.properties.map { name ->
                    "agent:${system.target.entity}:$name" to name
                }
                SYSTEM_TARGET_VARIABLES -> system.target.variables.map { name -> "variable:$name" to name }
                else -> emptyList()
            }
            SYSTEM_KIND_FIELD, SYSTEM_KIND_FORMULA, SYSTEM_KIND_KERNEL -> system.target.fields.map { id ->
                val name = model.fieldForId(id)?.label() ?: id.toString()
                "field:$id" to name
            }
            else -> emptyList()
        }
        for ((key, shown) in entries) {
            val previous = owners[key]
            if (previous == null) {
                owners[key] = shown to system
            } else if (previous.second !== system) {
                result.add(Problem(system, "Target", locale.i18n(
                    "State '%0' is already driven by system '%1'", shown, previous.second.label()
                )))
            }
        }
    }
}

private fun EquationSystem.diagnoseOde(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    val target = target
    val expected: List<String>
    when (target.kind) {
        SYSTEM_TARGET_AGENT -> {
            val entity = model.entityForId(target.entity)
            if (entity == null) {
                result.add(Problem(this, "Target", locale.i18n("Unknown agent type %0", target.entity)))
                return
            }
            expected = target.properties
            if (expected.isEmpty()) {
                result.add(Problem(this, "Target", locale.i18n("An ODE system needs at least one agent property")))
            }
            expected.forEach { name ->
                if (name == AGE_PROPERTY) {
                    result.add(Problem(this, "Target", locale.i18n("The built-in age cannot be an equation state")))
                }
                val property = entity.property(name)
                if (property == null) {
                    result.add(Problem(this, "Target", locale.i18n("Agent '%0' has no property '%1'", entity.label(), name)))
                } else if (!property.type.numeric) {
                    result.add(Problem(this, "Target", locale.i18n("Property '%0' is not numeric", name)))
                }
            }
        }
        SYSTEM_TARGET_VARIABLES -> {
            expected = target.variables
            if (expected.isEmpty()) {
                result.add(Problem(this, "Target", locale.i18n("An ODE system needs at least one global variable")))
            }
            expected.forEach { name ->
                val variable = model.variableForName(name)
                if (variable == null) {
                    result.add(Problem(this, "Target", locale.i18n("Unknown global variable '%0'", name)))
                } else if (!variable.type.numeric) {
                    result.add(Problem(this, "Target", locale.i18n("Variable '%0' is not numeric", name)))
                }
            }
        }
        else -> {
            result.add(Problem(this, "Target", locale.i18n("An ODE system targets agent properties or global variables, got '%0'", target.kind)))
            return
        }
    }
    val states = equations.map { it.state }
    if (states.toSet() != expected.toSet() || states.size != expected.size) {
        result.add(Problem(this, "Equations", locale.i18n(
            "The equations must cover exactly the target states: expected %0, got %1",
            expected.joinToString(", "), states.joinToString(", ")
        )))
    }
    if (initial.isNotEmpty()) {
        result.add(Problem(this, "Initial", locale.i18n("An ODE system does not take field initial conditions")))
    }
    equations.forEach { equation ->
        if (equation.rate.isBlank()) {
            result.add(Problem(this, "Equation", locale.i18n("Equation for '%0' has an empty rate", equation.state)))
        } else validateSystemRate(this, equation, model)?.let { message ->
            result.add(Problem(this, "Equation", locale.i18n("Equation '%0': %1", equation.state, message)))
        }
    }
}

private fun EquationSystem.diagnoseField(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    if (target.kind != SYSTEM_TARGET_FIELD) {
        result.add(Problem(this, "Target", locale.i18n("A field system must target fields, got '%0'", target.kind)))
        return
    }
    if (target.fields.isEmpty()) {
        result.add(Problem(this, "Target", locale.i18n("A field system needs at least one field")))
        return
    }
    val names = mutableListOf<String>()
    target.fields.forEach { id ->
        val field = model.fieldForId(id)
        if (field == null) {
            result.add(Problem(this, "Target", locale.i18n("Unknown field %0", id)))
        } else if (field.name.isBlank()) {
            result.add(Problem(this, "Target", locale.i18n("Field %0 must have a name to be used in an equation", id)))
        } else {
            names.add(field.name)
            if (field.formula.isNotBlank()) {
                result.add(Problem(this, "Target", locale.i18n(
                    "Field '%0' has a formula; the equation system replaces its evolution (clear the formula or use another field)",
                    field.name
                ), warning = true))
            }
            if ((field.speed != 0f || field.halfLife != 0) && fieldProxy?.fieldId != id) {
                result.add(Problem(this, "Target", locale.i18n(
                    "Field '%0' has built-in diffusion or decay; they are ignored while the field is driven by an equation system",
                    field.name
                ), warning = true))
            }
        }
    }
    val states = equations.map { it.state }
    if (states.toSet() != names.toSet() || states.size != names.size) {
        result.add(Problem(this, "Equations", locale.i18n(
            "The equations must cover exactly the target fields: expected %0, got %1",
            names.joinToString(", "), states.joinToString(", ")
        )))
    }
    equations.forEach { equation ->
        if (equation.rate.isBlank()) {
            result.add(Problem(this, "Equation", locale.i18n("Equation for '%0' has an empty rate", equation.state)))
        } else validateSystemRate(this, equation, model)?.let { message ->
            result.add(Problem(this, "Equation", locale.i18n("Equation '%0': %1", equation.state, message)))
        }
    }
    diagnoseFieldInitial(model, names, locale, result)
}

/**
 * Système « Champ » : équations de taux ajoutées à l'évolution intégrée du champ (diffusion,
 * production, demi-vie) ; la formule historique du champ y est déplacée. La cible, les
 * équations et les conditions initiales se contrôlent comme pour une EDP, mais la diffusion et
 * la demi-vie du champ restent actives et `laplacian` n'est pas disponible (rôle de l'EDP).
 */
private fun EquationSystem.diagnoseFieldFormula(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    if (target.kind != SYSTEM_TARGET_FIELD) {
        result.add(Problem(this, "Target", locale.i18n("A field system must target fields, got '%0'", target.kind)))
        return
    }
    if (target.fields.isEmpty()) {
        result.add(Problem(this, "Target", locale.i18n("A field system needs at least one field")))
        return
    }
    val names = mutableListOf<String>()
    target.fields.forEach { id ->
        val field = model.fieldForId(id)
        if (field == null) {
            result.add(Problem(this, "Target", locale.i18n("Unknown field %0", id)))
        } else if (field.name.isBlank()) {
            result.add(Problem(this, "Target", locale.i18n("Field %0 must have a name to be used in an equation", id)))
        } else {
            names.add(field.name)
            if (field.formula.isNotBlank()) {
                result.add(Problem(this, "Target", locale.i18n(
                    "Field '%0' has a legacy formula; the Champ equation system replaces its evolution",
                    field.name
                ), warning = true))
            }
        }
    }
    val states = equations.map { it.state }
    if (states.toSet() != names.toSet() || states.size != names.size) {
        result.add(Problem(this, "Equations", locale.i18n(
            "The equations must cover exactly the target fields: expected %0, got %1",
            names.joinToString(", "), states.joinToString(", ")
        )))
    }
    equations.forEach { equation ->
        if (equation.rate.isBlank()) {
            result.add(Problem(this, "Equation", locale.i18n("Equation for '%0' has an empty rate", equation.state)))
        } else validateSystemRate(this, equation, model)?.let { message ->
            result.add(Problem(this, "Equation", locale.i18n("Equation '%0': %1", equation.state, message)))
        }
    }
    diagnoseFieldInitial(model, names, locale, result)
}

private fun EquationSystem.diagnoseFieldInitial(
    model: EntityModel,
    fieldNames: List<String>,
    locale: Locale,
    result: MutableList<Problem>,
) {
    initial.forEach { (name, expression) ->
        if (name !in fieldNames) {
            result.add(Problem(this, "Initial", locale.i18n("Initial condition for unknown target field '%0'", name)))
        } else if (expression.isBlank()) {
            result.add(Problem(this, "Initial", locale.i18n("Initial condition for '%0' is empty", name)))
        } else validateSystemRate(this, SystemEquation(name, expression), model)?.let { message ->
            result.add(Problem(this, "Initial", locale.i18n("Initial condition '%0': %1", name, message)))
        }
    }
}

private fun EquationSystem.diagnoseKernel(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    if (target.kind != SYSTEM_TARGET_FIELD) {
        result.add(Problem(this, "Target", locale.i18n("A kernel system must target a field, got '%0'", target.kind)))
        return
    }
    if (target.fields.size != 1) {
        result.add(Problem(this, "Target", locale.i18n("A kernel system targets exactly one field")))
    }
    target.fields.forEach { id ->
        val field = model.fieldForId(id)
        if (field == null) {
            result.add(Problem(this, "Target", locale.i18n("Unknown field %0", id)))
        } else {
            if (field.formula.isNotBlank()) {
                result.add(Problem(this, "Target", locale.i18n(
                    "Field '%0' has a formula; the kernel system replaces its evolution",
                    field.name
                ), warning = true))
            }
            if (field.speed != 0f || field.halfLife != 0) {
                result.add(Problem(this, "Target", locale.i18n(
                    "Field '%0' has built-in diffusion or decay; they are ignored while the field is driven by a kernel system",
                    field.name
                ), warning = true))
            }
        }
    }
    val k = kernel
    if (k == null) {
        result.add(Problem(this, "Kernel", locale.i18n("A kernel system needs a kernel specification")))
        return
    }
    when (k.preset) {
        "lenia" -> {
            if (k.radius !in 1..64) result.add(Problem(this, "Kernel", locale.i18n("Kernel radius must be between 1 and 64")))
            if (k.rank !in 1..8) result.add(Problem(this, "Kernel", locale.i18n("Kernel rank must be between 1 and 8")))
            if (k.beta.isEmpty()) result.add(Problem(this, "Kernel", locale.i18n("Kernel peaks beta cannot be empty")))
            if (k.core !in setOf("polynomial", "exponential", "rectangular")) {
                result.add(Problem(this, "Kernel", locale.i18n("Unknown kernel core '%0'", k.core)))
            }
            if (k.growth !in setOf("gaussian", "polynomial", "rectangular")) {
                result.add(Problem(this, "Kernel", locale.i18n("Unknown growth function '%0'", k.growth)))
            }
            if (k.sigma <= 0.0 || !k.sigma.isFinite()) {
                result.add(Problem(this, "Growth", locale.i18n("Growth width sigma must be positive")))
            }
        }
        "smoothlife" -> {
            if (k.innerRadius < 0 || k.radius <= k.innerRadius) {
                result.add(Problem(this, "Kernel", locale.i18n("SmoothLife needs 0 <= innerRadius < radius")))
            }
            if (k.alphaN <= 0.0 || k.alphaM <= 0.0) {
                result.add(Problem(this, "Kernel", locale.i18n("SmoothLife sigmoid widths must be positive")))
            }
        }
        else -> result.add(Problem(this, "Kernel", locale.i18n("Unknown kernel preset '%0'", k.preset)))
    }
    if (equations.isNotEmpty()) {
        result.add(Problem(this, "Equations", locale.i18n("A kernel system does not take equations")))
    }
    val names = targetFieldNames(model)
    if (names.isNotEmpty()) diagnoseFieldInitial(model, names, locale, result)
}
