package com.centyllion.model

/** Graphical predicates rebuilt from a formula. */
data class GraphicalPredicates(
    val agePredicates: List<Predicate<Int>> = emptyList(),
    val agentCountPredicates: List<AgentCountPredicate> = emptyList(),
    val fieldPredicates: List<Pair<Int, Predicate<Float>>> = emptyList(),
) {
    val isEmpty: Boolean get() = agePredicates.isEmpty() && agentCountPredicates.isEmpty() && fieldPredicates.isEmpty()
}

/**
 * Conversions between the graphical predicates of a behaviour and the predicate formula.
 *
 * The two forms are *alternatives*: the simulator ANDs the graphical predicates with the
 * formula, so keeping both after switching to expert mode would silently add a condition
 * the user no longer sees. Entering expert mode therefore folds the graphical predicates
 * into the formula, and leaving it rebuilds them from a formula that is a pure conjunction.
 *
 * Formula atoms understood here (and nothing else):
 * - `age(n) <op> k` — age of the n-th reactive (`age(1)` is the main agent);
 * - `step <op> k` — for a generation behaviour, where the step plays the age;
 * - `count(g) <op> k` — occupied neighbours of agent `g`;
 * - `field(f) <op> v` — value of field `f` at the current cell.
 *
 * A neighbour count over "all agents" (`entityId < 0`) has no formula equivalent: `count()`
 * is per agent type. Such a predicate blocks the conversion instead of changing its meaning.
 */
object BehaviourPredicates {

    private val atomRegex = Regex(
        """^(age\(\s*1\s*\)|step|count\(\s*-?\d+\s*\)|countEmpty\(\s*\)|field\(\s*\d+\s*\))\s*(==|!=|<=|>=|<|>)\s*(-?\d+(?:\.\d+)?)$"""
    )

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

    /**
     * True when every graphical predicate has an exact formula equivalent, i.e. when the
     * behaviour can move to expert mode without changing its meaning.
     */
    fun convertible(behaviour: Behaviour): Boolean = true

    /** Formula equivalent to the graphical predicates; empty when the behaviour has none. */
    fun toFormula(behaviour: Behaviour): String {
        val ageVariable = if (behaviour.mainReactiveId >= 0) "age(1)" else "step"
        val parts = mutableListOf<String>()
        if (!behaviour.hasDefaultAgePredicate) {
            parts += "$ageVariable ${behaviour.agePredicate.op.token()} ${behaviour.agePredicate.constant}"
        }
        behaviour.agePredicates.forEach { parts += "$ageVariable ${it.op.token()} ${it.constant}" }
        behaviour.agentCountPredicates.forEach {
            // -1 and -2 are real keys of the counts map: count(-1) every agent, countEmpty() none
            val call = when (it.entityId) {
                COUNT_EMPTY_CELLS -> "countEmpty()"
                COUNT_ALL_AGENTS -> "count(-1)"
                else -> "count(${it.entityId})"
            }
            parts += "$call ${it.op.token()} ${it.count}"
        }
        behaviour.fieldPredicates.forEach { (id, predicate) ->
            parts += "field($id) ${predicate.op.token()} ${predicate.constant}"
        }
        return parts.joinToString(" && ")
    }

    /**
     * Parses a formula made only of conjunctions of the atoms above. Returns `null` as soon
     * as something else appears (a disjunction, a negation, arithmetic, another function),
     * which is how the return to the graphical mode is refused.
     */
    fun fromFormula(formula: String): GraphicalPredicates? {
        if (formula.isBlank()) return GraphicalPredicates()

        val ages = mutableListOf<Predicate<Int>>()
        val counts = mutableListOf<AgentCountPredicate>()
        val fields = mutableListOf<Pair<Int, Predicate<Float>>>()

        for (rawPart in formula.split("&&")) {
            val part = rawPart.trim().removeSurrounding("(", ")").trim()
            val match = atomRegex.matchEntire(part) ?: return null
            val head = match.groupValues[1].replace(" ", "")
            val op = tokenOperator(match.groupValues[2])
            val number = match.groupValues[3]

            when {
                head == "step" || head == "age(1)" -> {
                    val constant = number.toIntOrNull() ?: return null
                    ages += Predicate(op, constant)
                }

                head == "countEmpty()" -> {
                    val constant = number.toIntOrNull() ?: return null
                    counts += AgentCountPredicate(COUNT_EMPTY_CELLS, op, constant)
                }

                head.startsWith("count(") -> {
                    val entityId = head.removePrefix("count(").removeSuffix(")").toIntOrNull() ?: return null
                    val constant = number.toIntOrNull() ?: return null
                    counts += AgentCountPredicate(entityId, op, constant)
                }

                head.startsWith("field(") -> {
                    val id = head.removePrefix("field(").removeSuffix(")").toIntOrNull() ?: return null
                    val constant = number.toFloatOrNull() ?: return null
                    fields += id to Predicate(op, constant)
                }

                else -> return null
            }
        }

        return GraphicalPredicates(ages, counts, fields)
    }
}

/**
 * Une ligne graphique du prédicat d'une condition aux limites (GEOMETRY.md §3) :
 * `get("masse") < 20` pour une cible d'agent, `field(1) > 0.66` pour une cible de champ.
 */
data class BoundaryAtom(
    val property: String? = null,
    val field: Int? = null,
    val op: Operator = Operator.GreaterThan,
    val constant: Double = 0.0,
)

/**
 * Conversions entre les lignes graphiques d'un prédicat de condition aux limites et sa formule.
 *
 * Même contrat que [BehaviourPredicates] : la formule est la seule forme stockée, les lignes
 * graphiques en sont une lecture (conjonction `&&` d'atomes `get("propriété") <op> nombre` et
 * `field(id) <op> nombre`). Dès qu'autre chose apparaît (`||`, `!`, arithmétique, un appel
 * `field(id, dx, dy)`, une fonction), [fromFormula] rend `null` : la formule reste éditable en
 * mode expert seulement, sans changer de sens.
 */
object BoundaryPredicates {

    private val propertyAtom =
        Regex("""^get\(\s*"([A-Za-z_][A-Za-z0-9_]*)"\s*\)\s*(==|!=|<=|>=|<|>)\s*(-?\d+(?:\.\d+)?)$""")
    private val fieldAtom =
        Regex("""^field\(\s*(\d+)\s*\)\s*(==|!=|<=|>=|<|>)\s*(-?\d+(?:\.\d+)?)$""")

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
        if (value % 1.0 == 0.0 && kotlin.math.abs(value) < 1e15) value.toLong().toString() else value.toString()

    /** Formule d'une liste de lignes graphiques ; vide quand il n'y a aucune ligne. */
    fun toFormula(atoms: List<BoundaryAtom>): String = atoms.joinToString(" && ") { atom ->
        val head = if (atom.property != null) "get(\"${atom.property}\")" else "field(${atom.field})"
        "$head ${atom.op.token()} ${number(atom.constant)}"
    }

    /**
     * Lignes graphiques d'une formule, ou `null` quand ce n'est pas une conjonction de lignes.
     * Une formule vide ou blanche est une conjonction vide.
     */
    fun fromFormula(formula: String): List<BoundaryAtom>? {
        if (formula.isBlank()) return emptyList()
        val atoms = mutableListOf<BoundaryAtom>()
        for (rawPart in formula.split("&&")) {
            val part = rawPart.trim().removeSurrounding("(", ")").trim()
            val property = propertyAtom.matchEntire(part)
            if (property != null) {
                atoms += BoundaryAtom(
                    property = property.groupValues[1],
                    op = tokenOperator(property.groupValues[2]),
                    constant = property.groupValues[3].toDouble(),
                )
                continue
            }
            val field = fieldAtom.matchEntire(part)
            if (field != null) {
                atoms += BoundaryAtom(
                    field = field.groupValues[1].toInt(),
                    op = tokenOperator(field.groupValues[2]),
                    constant = field.groupValues[3].toDouble(),
                )
                continue
            }
            return null
        }
        return atoms
    }
}
