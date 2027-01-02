package com.centyllion.model

import com.centyllion.expression.*
import kotlin.math.floor

interface FieldEvaluator {
    fun evaluateField(current: Float): Float
}

/** Refus de `rand` dans une formule de champ, partagé par la validation et l'exécution. */
const val RANDOM_IN_FIELD =
    "rand is not allowed in a field formula: a field is computed for every cell at every step, so a draw would give a different noise each step — set a random initial condition instead"

class NetbioDynEvaluator(
    val simulator: Simulator?,
    variables: Map<String, Value> = defaultConstants(),
    functions: Map<String, (values: List<Value>) -> Value> = defaultFunctions()
): Evaluator(variables, functions) {

    var step: Value = 0.v
    var x: Value = 0.v
    var y: Value = 0.v
    var z: Value = 0.v
    var current: Value = 0f.v

    /** Agent counts for the current position (entityId -> count) */
    var agentCounts: NeighbourCounts = NeighbourCounts()

    /** Number of empty neighbour cells, for `countEmpty()`. */
    var emptyCount: Int = 0

    /** Ages for the `age(n)` function, 0-based: index 0 is the main agent
     *  (age 0 for generation behaviours), index k (k >= 1) is the neighbour
     *  of reaction k. Formulas use the 1-based "reactive" numbering of the
     *  age-inheritance column: age(1) = main agent, age(2) = first reaction. */
    var ages: List<Int> = emptyList()

    /**
     * Âges du voisinage pour `age(dx, dy)`, indexé par `(dy + 1) * 3 + (dx + 1)` : `(0, 0)` est
     * la case centrale. `-1` marque une case vide, ou cachée par un mur fermé : son âge vaut 0.
     */
    var neighbourAges: IntArray = IntArray(9) { -1 }

    /**
     * Cases des réactifs pendant l'exécution d'un comportement : [0] = agent principal, puis les
     * voisins des réactions, dans l'ordre où ils ont été choisis. Vide dans une condition, où les
     * voisins ne sont pas encore choisis : `get` n'y a de sens qu'avec des décalages.
     */
    var reactiveCells: IntArray = IntArray(0)

    /**
     * Vrai pendant l'évaluation de la condition d'un comportement : seul endroit où le voisinage
     * de la case est connu, donc seul endroit où `age(dx, dy)` a un sens.
     */
    var spatialAgesAllowed: Boolean = false

    var solverMode: Boolean = false

    /** Laplacian hook used while evaluating a field equation system: field id -> cell Laplacian. */
    var solverLaplacian: ((Int) -> Float)? = null

    /** Gradient hooks of an EDP system: field id -> d(field)/dx or d(field)/dy at the current cell. */
    var solverGradientX: ((Int) -> Float)? = null
    var solverGradientY: ((Int) -> Float)? = null

    /** Chemotaxis hook: (density field id, attractant field id, chi, g0) -> -div(n v) at the cell. */
    var solverChemotaxis: ((Int, Int, Float, Float) -> Float)? = null

    /** Names of functions provided by this evaluator (in addition to [functions]) */
    private val dynamicFunctions = setOf(
        "agent", "field", "count", "countEmpty", "age", "ageAt", "onAgent", "get", "measure", "rand"
    ) + neighbourSetFunctions

    /**
     * True while evaluating the condition of a simulation modifier: the only place where the
     * state tests ([stateTestFunctions]) are allowed. It is a flag and not a different evaluator
     * because the same instance serves the behaviours, the fields and the modifiers of a step
     * (like [absoluteCoordinates]).
     */
    var stateTestsAllowed: Boolean = false

    /** True when x, y, z are not the cell of a behaviour (simulation modifier). */
    var absoluteCoordinates: Boolean = false

    /**
     * Vrai pendant l'évaluation d'un export (formule de colonne ou prédicat global) : les tests
     * d'état sont disponibles et `count` compte dans toute la grille (comme hors de toute case
     * pour une EDO sur variables globales ou un modificateur). Hors de ce contexte, `count`
     * compte les huit voisins de la case s'il y en a une.
     */
    var exportContextAllowed: Boolean = false

    /**
     * Mask of the agent types present among the eight neighbours of the current cell: bit `id`
     * is set when at least one neighbour holds the entity `id`.
     *
     * It comes from [agentCounts], the same table as `count(entityId)`: the cell itself is not
     * counted, the boundary conditions of the behaviour are already applied, and the edges wrap
     * around the grid. Ids 0 to [NEIGHBOUR_SET_MAX_TYPES] - 1 are represented; the sentinels
     * `-1` (all agents) and `-2` (empty cells) are not types and are skipped.
     */
    val neighbourTypesMask: Int
        get() {
            var mask = 0
            // les sentinelles -1/-2 ne sont pas des types : forEachPresent part de 0
            agentCounts.forEachPresent(NEIGHBOUR_SET_MAX_TYPES) { id, _ -> mask = mask or (1 shl id) }
            return mask
        }

    /** Codes en lettres des tests d'état et des parois (type, côté, mode). */
    private val codeLetters = setOf("B", "M", "F", "S", "G", "X", "L", "R", "U", "D", "N", "T")

    /** Adresses déclaratives, reconnues seulement comme argument de `get`. */
    private val addressFunctions = setOf("reactive", "product", "created", "r", "p", "c")

    /** Names of variables provided by this evaluator (in addition to [variables]) */
    private val dynamicVariables = setOf("step", "x", "y", "z", "current", "P")

    /**
     * Déclarations des variables globales du modèle, utilisées pour valider une formule et
     * pour connaître le type d'une variable lue par `get(P, "nom")` avant l'exécution.
     * En cours de simulation, les valeurs viennent du [Simulator] lui-même.
     */
    var globalVariableDefinitions: Map<String, GlobalVariable> = emptyMap()

    /**
     * Les adresses déclaratives de `get` : `reactive(n)`, `product(n)`, `created(n)`. Ce ne sont
     * pas des fonctions, mais l'analyse les reconnaît pour ne pas les traiter comme inconnues ;
     * les appeler ailleurs que dans `get` est refusé par [function].
     */
    override fun hasFunction(name: String): Boolean =
        (solverMode && name in setOf("laplacian", "gradx", "grady", "chemotaxis")) ||
            stateTestFunctions.contains(name) || dynamicFunctions.contains(name) ||
            addressFunctions.contains(name) || super.hasFunction(name)

    /**
     * Les codes des tests d'état et des parois sont des lettres, pas des variables : `B`/`M`/`F`
     * pour le type, `L`/`R`/`U`/`D` pour la paroi, `N`/`T`/`D` pour le mode. L'analyse les
     * accepte là où les tests d'état sont permis, sinon `IsActive(B, 2)` serait refusé comme une
     * variable inconnue.
     */
    override fun hasVariable(name: String): Boolean =
        dynamicVariables.contains(name) ||
            (stateTestsAllowed && name in codeLetters) ||
            super.hasVariable(name)

    override fun variable(name: String): Value = when (name) {
        "step" -> step
        "x" -> x
        "y" -> y
        "z" -> z
        "current" -> current
        "P" -> throw EvaluationException(
            "P is only a namespace: write get(P, \"name\") to read a global variable"
        )
        // type codes of IsActive and Set: B behaviour, M modifier, F field. They are numbers so
        // that IsActive(B, 2) is an ordinary call.
        "B" -> ActivationTarget.Behaviour.numericCode.v
        "M" -> ActivationTarget.Modifier.numericCode.v
        "F" -> ActivationTarget.Field.numericCode.v
        "S" -> ActivationTarget.Sensor.numericCode.v
        "G" -> ActivationTarget.Geometry.numericCode.v
        "X" -> ActivationTarget.Export.numericCode.v
        else -> super.variable(name)
    }

    /**
     * The four set predicates over the neighbourhood take a list as their only argument, and a
     * list has no value of its own: they are answered from the expression tree, before the
     * arguments are evaluated. Every other node is handled by [Evaluator.evaluate], which also
     * refuses a list used as a value.
     */
    override fun evaluate(node: Expression): Value = when {
        node is FunctionCall && node.name.content in neighbourSetFunctions ->
            neighbourSet(node.name.content, node)
        // count({0,1}) / count({0,1}, x, y): la liste n'a pas de valeur propre, elle nomme
        // les types à sommer ; onAgent({0,1}) / onAgent({0,1}, dx, dy) teste leur présence.
        node is FunctionCall && node.name.content == "count" && node.arguments.firstOrNull() is ListLiteral ->
            countOfSet(node)
        node is FunctionCall && node.name.content == "onAgent" && node.arguments.firstOrNull() is ListLiteral ->
            onAgentSet(node)
        // Les parois : le type et la paroi sont des lettres (A/B/F, L/R/U/D), lues dans l'arbre
        // comme les codes de Set et IsActive ; seuls l'identifiant et la valeur sont évalués.
        node is FunctionCall && node.name.content == "GetBoundaryType" -> getBoundaryType(node)
        node is FunctionCall && node.name.content == "GetBoundaryValue" -> getBoundaryValue(node)
        // get("poids", reactive(2)) : l'adresse déclarative, lue ici et non comme une fonction
        node is FunctionCall && node.name.content == "get" && node.arguments.size == 2 &&
            isGlobalGet(node) -> getGlobalVariable(node)
        node is FunctionCall && node.name.content == "get" && node.arguments.size == 2 &&
            node.arguments[1] is FunctionCall -> getWithAddress(node)
        else -> super.evaluate(node)
    }

    override fun function(name: String, args: List<Value>): Value = when (name) {
        "laplacian" -> {
            if (!solverMode) throw EvaluationException("laplacian is only available in a field equation system")
            if (args.size != 1) throw EvaluationException("laplacian expects one field id")
            (solverLaplacian?.invoke(args[0].int) ?: 0f).v
        }
        "gradx" -> {
            if (!solverMode) throw EvaluationException("gradx is only available in a field equation system")
            if (args.size != 1) throw EvaluationException("gradx expects one field id")
            (solverGradientX?.invoke(args[0].int) ?: 0f).v
        }
        "grady" -> {
            if (!solverMode) throw EvaluationException("grady is only available in a field equation system")
            if (args.size != 1) throw EvaluationException("grady expects one field id")
            (solverGradientY?.invoke(args[0].int) ?: 0f).v
        }
        "chemotaxis" -> {
            if (!solverMode) throw EvaluationException("chemotaxis is only available in a field equation system")
            if (args.size != 4) throw EvaluationException("chemotaxis expects 4 arguments: density field, attractant field, chi, g0")
            (solverChemotaxis?.invoke(args[0].int, args[1].int, args[2].float, args[3].float) ?: 0f).v
        }
        "agent" ->  {
            if (simulator != null) {
                val sim = simulator.simulation
                // toroidal coordinates (consistent with Simulation.moveIndex / count())
                val ax = wrapCoordinate(args[0].int, sim.width)
                val ay = wrapCoordinate(args[1].int, sim.height)
                simulator.agents[sim.toIndex(ax, ay)].v
            } else Value.Zero
        }
        "field" -> {
            if (simulator != null) {
                val id = args[0].int
                // field(id): value at the current cell (x, y)
                // field(id, dx, dy): value at the offset (dx, dy) from the current cell
                // toroidal coordinates (consistent with Simulation.moveIndex / count())
                val sim = simulator.simulation
                // in a modifier there is no current cell: field(id, x, y) are absolute coordinates
                val px = wrapCoordinate(if (args.size >= 2) if (absoluteCoordinates) args[1].int else x.int + args[1].int else x.int, sim.width)
                val py = wrapCoordinate(if (args.size >= 3) if (absoluteCoordinates) args[2].int else y.int + args[2].int else y.int, sim.height)
                val values = simulator.fields[id]
                val result = values?.get(sim.toIndex(px, py)) ?: 0f
                result.v
            } else Value.Zero
        }
        "count" -> {
            if (args.isEmpty()) throw EvaluationException(
                "count expects an agent id: count(id), count({ids}) or count(id, x, y)"
            )
            val entityId = args[0].int
            val sim = simulator?.simulation
            when {
                // Hors de toute case (export, condition de modificateur, EDO sur variables
                // globales) : count(id) compte dans toute la grille ; -1 = tous les agents,
                // -2 = cases vides. Même fonction, même vocabulaire que le voisinage.
                absoluteCoordinates && args.size < 3 -> {
                    expectArity(name, args, 1)
                    globalAgentCount(entityId).v
                }
                args.size >= 3 -> {
                    if (args.size != 3) throw EvaluationException(
                        "count(id, x, y) expects three arguments, got ${args.size}"
                    )
                    if (sim == null || simulator == null) Value.Zero else {
                        // count(id, x, y): number of neighbours of that entity around the cell (x, y)
                        val origin = sim.toIndex(
                            wrapCoordinate(args[1].int, sim.width),
                            wrapCoordinate(args[2].int, sim.height)
                        )
                        var total = 0
                        for (direction in Direction.entries) {
                            if (simulator.agents[sim.moveIndex(origin, direction)] == entityId) total += 1
                        }
                        total.v
                    }
                }
                args.size != 1 -> throw EvaluationException(
                    "count expects one agent id, or count(id, x, y), got ${args.size} arguments"
                )
                else -> agentCounts[entityId].v
            }
        }
        "countEmpty" -> if (absoluteCoordinates) globalAgentCount(COUNT_EMPTY_CELLS).v else emptyCount.v
        "onAgent" -> onAgent(args)
        "get" -> getProperty(args)
        "measure" -> measureValue(args)

        "rand" -> randValue(args)
        "reactive", "product", "created", "r", "p", "c" -> throw EvaluationException(
            "$name(n) is an address: write it inside get, set, copy, transfer, add or sub"
        )
        // state tests: 1 when the test holds, 0 otherwise. Only the condition of a simulation
        // modifier may use them, hence the flag checked by stateTest().
        "IsActive", "IsBehaviourActive", "IsModifierActive",
        "IsToricSelectionOn", "IsOverwritingOn", "IsVisible" -> stateTest(name, args)
        "age" -> when (args.size) {
            // 1-based: age(1) = main agent, age(2..N+1) = neighbours of the reactions
            1 -> (ages.getOrNull(args[0].int - 1) ?: 0).v
            // age(dx, dy): age of the agent of the cell at that offset, the centre (0, 0) included.
            // Like onAgent(id, dx, dy), the offset reads the grid itself: a closed wall does not
            // hide the cell (count() and age(n), which follow the boundary conditions, do).
            2 -> {
                val dx = neighbourOffset("age", "dx", args[0])
                val dy = neighbourOffset("age", "dy", args[1])
                if (spatialAgesAllowed) {
                    // -1 marks an empty cell: its age is 0
                    neighbourAges[(dy + 1) * 3 + (dx + 1)].coerceAtLeast(0).v
                } else {
                    // validation: there is no current cell, the arguments are checked and the
                    // value is ignored (same rule as onAgent, whose answer is false there)
                    if (simulator != null) throw EvaluationException(
                        "age(dx, dy) reads the neighbourhood of a cell: it is only available " +
                            "while a behaviour runs (for an absolute cell, use ageAt(x, y))"
                    )
                    0.v
                }
            }
            else -> throw EvaluationException(
                "age expects 1 argument (age(n), a reactive) or 2 (age(dx, dy), an offset " +
                    "within -1..1), got ${args.size}"
            )
        }
        "ageAt" -> {
            if (args.size != 2) throw EvaluationException(
                "ageAt expects 2 arguments (x, y), the absolute cell, got ${args.size}"
            )
            // no simulator: the formula is being validated, the value is ignored
            val sim = simulator
            if (sim == null) {
                0.v
            } else {
                // absolute coordinates, wrapped around the grid (toroidal), 0 when the cell is empty
                val index = sim.simulation.toIndex(
                    wrapCoordinate(args[0].int, sim.simulation.width),
                    wrapCoordinate(args[1].int, sim.simulation.height)
                )
                (if (sim.agents[index] >= 0) sim.ages[index] else 0).v
            }
        }
        else -> super.function(name, args)
    }

    /**
     * Evaluates a state test (`IsBehaviourActive`, `IsModifierActive`, `IsVisible`, `IsToricSelectionOn`...).
     *
     * Those tests read the state of the simulation or of its view, which does not belong to the
     * cell of a behaviour: they are accepted in the condition of a simulation modifier only. An
     * out-of-context call throws instead of silently answering 0, so the validators report it.
     * A missing simulator (formula validation) answers with the safe default of each test.
     */
    private fun stateTest(name: String, args: List<Value>): Value {
        if (!stateTestsAllowed) throw EvaluationException(
            "$name is a state test: it may only be used in the condition of a simulation modifier"
        )
        val sim = simulator
        return when (name) {
            "IsToricSelectionOn" -> {
                expectArity(name, args, 0)
                (sim != null && sim.toricSelectionOn).v
            }
            "IsOverwritingOn" -> {
                expectArity(name, args, 0)
                (sim != null && sim.overwritingOn).v
            }
            // nothing is hidden by default: without a simulator every entity is visible
            "IsVisible" -> {
                // the argument is checked even without a simulator: a formula is validated first
                val id = entityIdArgument(name, args)
                (sim == null || sim.isEntityVisible(id)).v
            }
            "IsActive" -> {
                expectArity(name, args, 2)
                // the type comes first — IsActive(B, 2) — and the identifier follows
                val target = activationTargetArgument(name, args)
                val id = idArgument(name, args)
                when (target) {
                    ActivationTarget.Behaviour -> (sim != null && sim.isRuntimeEnabled(id)).v
                    ActivationTarget.Modifier -> (sim != null && sim.isModifierUsed(id)).v
                    ActivationTarget.Field -> (sim != null && sim.isFieldActive(id)).v
                    ActivationTarget.Sensor -> (sim != null && sim.isMeasureActive(id)).v
                    ActivationTarget.Geometry -> (sim != null && sim.isGeometryActive(id)).v
                    ActivationTarget.Export -> (sim != null && sim.isExportActive(id)).v
                }
            }
            "IsBehaviourActive" -> {
                val id = entityIdArgument(name, args)
                (sim != null && sim.isRuntimeEnabled(id)).v
            }
            "IsModifierActive" -> {
                val id = entityIdArgument(name, args)
                (sim != null && sim.isModifierUsed(id)).v
            }
            else -> throw EvaluationException("unknown state test: $name")
        }
    }

    /**
     * The type code of `IsActive(B|M|F, id)`, read in the FIRST argument, with a clear message
     * for an unknown code: an unknown number is almost always an old habit, so the message
     * shows the expected form as well as the received code.
     */
    /** Code écrit dans une expression (`A`, `F`, `L`…), `null` si ce n'est pas un identifiant. */
    private fun codeOf(expression: Expression): String? =
        (expression as? com.centyllion.expression.VariableCall)?.name?.content

    private fun boundaryCode(name: String, expression: Expression, kind: String): String {
        val code = codeOf(expression) ?: throw EvaluationException(
            "$name expects a code as its $kind — write it as a letter, not as a number"
        )
        return code
    }

    /**
     * `GetBoundaryType(ObjectType, id, Boundary)` : 0 pour une paroi fermée (Neumann), 1 pour une
     * paroi torique, 2 pour une paroi de Dirichlet. `ObjectType` vaut A (agent), B (comportement)
     * ou F (champ), `Boundary` vaut L, R, U ou D. L'identifiant est obligatoire : il dit de quel
     * élément de la famille on lit la paroi.
     */
    private fun getBoundaryType(node: FunctionCall): Value {
        if (!stateTestsAllowed) throw EvaluationException(
            "GetBoundaryType is a state test: it may only be used in the condition of a simulation modifier"
        )
        val args = node.arguments
        if (args.size != 3) throw EvaluationException(
            "GetBoundaryType expects three arguments — GetBoundaryType(ObjectType, id, Boundary), for " +
                "instance GetBoundaryType(F, 0, L): ObjectType is A (agent), B (behaviour) or F (field), " +
                "id the element of that family, Boundary one of L, R, U, D"
        )
        val kindName = "ObjectType"
        val kind = BoundaryKind.fromCode(boundaryCode("GetBoundaryType", args[0], kindName))
            ?: throw EvaluationException(
                "GetBoundaryType expects an ObjectType among A (agent), B (behaviour), F (field) as its first argument"
            )
        val id = evaluate(args[1]).int
        val side = BoundarySide.fromCode(boundaryCode("GetBoundaryType", args[2], "Boundary"))
            ?: throw EvaluationException("GetBoundaryType expects a wall among L, R, U, D")
        val sim = simulator
        // sans simulation (validation d'une formule), la paroi par défaut est torique
        val mode = sim?.boundaryMode(kind, id, side) ?: BoundaryMode.Toric
        return mode.numericCode.v
    }

    /**
     * `GetBoundaryValue(Boundary, id)` : valeur imposée par cette paroi du champ `id`. Vaut 0
     * quand la paroi n'est pas de Dirichlet. `Boundary` vaut L, R, U ou D ; l'identifiant du champ
     * est obligatoire.
     */
    private fun getBoundaryValue(node: FunctionCall): Value {
        if (!stateTestsAllowed) throw EvaluationException(
            "GetBoundaryValue is a state test: it may only be used in the condition of a simulation modifier"
        )
        val args = node.arguments
        if (args.size != 2) throw EvaluationException(
            "GetBoundaryValue expects two arguments — GetBoundaryValue(Boundary, id), for instance " +
                "GetBoundaryValue(L, 0): Boundary is one of L, R, U, D and id the field whose value is imposed"
        )
        val side = BoundarySide.fromCode(boundaryCode("GetBoundaryValue", args[0], "Boundary"))
            ?: throw EvaluationException(
                "GetBoundaryValue expects a Boundary among L (left), R (right), U (up), D (down) as its first argument"
            )
        val fieldId = evaluate(args[1]).int
        return (simulator?.boundaryValue(fieldId, side) ?: 0f).v
    }

    private fun activationTargetArgument(name: String, args: List<Value>): ActivationTarget {
        val value = args[0]
        if (value is BooleanValue) throw EvaluationException(
            "$name expects the type first — $name(B, 2), $name(M, 0), $name(F, 0), $name(S, 0), $name(G, 0), $name(X, 0) — not a boolean"
        )
        return ActivationTarget.fromNumeric(value.int) ?: throw EvaluationException(
            "$name expects the type first — B (behaviour), M (modifier), F (field), S (sensor), G (geometry) or X (export) — then the " +
                "identifier, for instance $name(B, 2); got the number ${value.int} as its type"
        )
    }

    private fun expectArity(name: String, args: List<Value>, count: Int) {
        if (args.size != count) throw EvaluationException(
            "$name expects $count argument${if (count == 1) "" else "s"}, got ${args.size}"
        )
    }

    /** The single integer argument of a state test, with a clear message when it is missing or boolean. */
    /** The identifier of `IsActive(TYPE, id)`, read in the second argument. */
    private fun idArgument(name: String, args: List<Value>): Int {
        val value = args[1]
        if (value is BooleanValue) throw EvaluationException("$name expects an integer id, not a boolean")
        return value.int
    }

    private fun entityIdArgument(name: String, args: List<Value>): Int {
        expectArity(name, args, 1)
        val value = args[0]
        if (value is BooleanValue) throw EvaluationException("$name expects an integer id, not a boolean")
        return value.int
    }

    /**
     * `get("poids", 2)` : valeur de la propriété pour le réactif 2 (1 = agent principal) ;
     * `get("poids", dx, dy)` : valeur de la propriété sur la case au décalage (dx, dy).
     *
     * La propriété s'écrit par son nom (`"poids"`) ou par son identifiant (`0` = age, 1 à n).
     * `age` est la propriété intégrée : elle se lit dans le tableau des âges. Une valeur absente
     * (case vide, agent qui ne déclare pas la propriété, réactif inconnu) vaut 0.
     */
    /**
     * `measure(0, "proies")` : valeur d'une propriété de mesure sur l'état **courant**.
     *
     * Essai : la valeur est calculée au moment de l'appel, sans échantillonnage ni décalage d'un
     * pas. La conception (`MESURES.md` §8) prévoit un échantillon en fin de pas, donc un pas de
     * retard ; c'est ce qu'il faudra brancher ensuite, quand la structure sera arrêtée.
     */
    /**
     * `rand(...)` : tirage aléatoire, du flux de la case évaluée.
     *
     * Formes : `rand()` et `rand(a, b)` en uniforme double ; sinon
     * `rand(type, loi, paramètres…)` avec type ∈ {int, uint, double, positiveDouble, bool, string}
     * et loi ∈ {uniform, gauss, exponential, poisson, binomial}.
     *
     * Le flux est celui de la case : `SimulationRandom` donne à chaque case sa propre suite,
     * amorcée par la graine, si bien qu'une même case tire les mêmes nombres quel que soit
     * l'ordre de parcours. Une formule évaluée hors d'une case (condition de modificateur) tire du
     * flux global.
     */
    /**
     * Message de refus de `rand` dans le contexte courant, nul quand le tirage est permis.
     *
     * Un champ est évalué par case et par pas : un tirage y produirait un bruit différent à chaque
     * pas, pour un coût proportionnel à la surface. Un champ aléatoire est une condition initiale.
     */
    var randomRefusal: String? = null

    /**
     * Type d'agent lu quand la case est vide (`-1` : rien), pour le prédicat d'une condition aux
     * limites évalué à la naissance d'un agent (GEOMETRY.md §3) : `get("masse")` rend alors la
     * valeur par défaut de ce type et `get("age")` son âge initial.
     */
    var emptyCellEntity: Int = -1

    private fun randValue(args: List<Value>): Value {
        randomRefusal?.let { throw EvaluationException(it) }
        val random = simulator?.random ?: throw EvaluationException(
            "rand needs a simulation: there is no generator outside a run"
        )
        // flux de la case en cours ; hors d'une case, le flux global
        val cell = simulator?.let { sim ->
            val simulation = sim.simulation
            if (x.int in 0 until simulation.width && y.int in 0 until simulation.height)
                simulation.toIndex(x.int, y.int)
            else -1
        } ?: -1
        fun uniform(): Double = if (cell >= 0) random.nextDouble(cell) else random.nextDouble()

        // formes courtes : rand() et rand(a, b)
        if (args.isEmpty()) return uniform().toFloat().v
        if (args.size == 2 && args.none { it is StringValue }) {
            val a = args[0].float.toDouble()
            val b = args[1].float.toDouble()
            return (a + uniform() * (b - a)).toFloat().v
        }

        val type = (args.firstOrNull() as? StringValue)?.value ?: throw EvaluationException(
            "rand: the first argument is a type name in quotes, rand(\"int\", \"poisson\", 4)"
        )
        val parameters = args.drop(2)
        // chaîne : s symboles tirés uniformément dans l'alphabet
        if (type == "string") {
            // rand("string", s, alphabet) : la taille est le deuxième argument, l'alphabet le
            // troisième — il n'y a pas de loi, la chaîne est uniforme
            val size = args.getOrNull(1)?.let { if (it is StringValue) null else it.int }
                ?: throw EvaluationException("rand(\"string\", s, alphabet): the size is a number")
            val alphabet = (args.getOrNull(2) as? StringValue)?.value
                ?: throw EvaluationException("rand(\"string\", s, \"ACGT\"): the alphabet is in quotes")
            if (alphabet.isEmpty()) throw EvaluationException("rand: the alphabet is not empty")
            if (size < 0) throw EvaluationException("rand: the string size is not negative")
            return StringValue(buildString { repeat(size) { append(alphabet[(uniform() * alphabet.length).toInt().coerceIn(0, alphabet.length - 1)]) } })
        }

        val law = (args.getOrNull(1) as? StringValue)?.value ?: throw EvaluationException(
            "rand: the second argument is a distribution name in quotes"
        )
        fun number(index: Int, name: String): Double {
            val value = parameters.getOrNull(index) ?: throw EvaluationException(
                "rand(\"$type\", \"$law\"): missing $name"
            )
            if (value is StringValue) throw EvaluationException("rand: $name must be a number")
            return value.float.toDouble()
        }

        /** Tirage selon la loi, avant conversion de type. */
        fun draw(): Double = when (law) {
            "uniform" -> {
                val a = number(0, "the lower bound")
                val b = number(1, "the upper bound")
                a + uniform() * (b - a)
            }

            "gauss" -> {
                // Box–Muller : deux uniformes par tirage, le second est consommé pour que le
                // nombre de tirages ne dépende pas du résultat
                val mean = number(0, "the mean")
                val deviation = number(1, "the standard deviation")
                val first = uniform().coerceAtLeast(1e-12)
                val second = uniform()
                mean + deviation * kotlin.math.sqrt(-2.0 * kotlin.math.ln(first)) *
                    kotlin.math.cos(2.0 * kotlin.math.PI * second)
            }

            "exponential" -> {
                // le paramètre est le TAUX : la moyenne vaut 1 / lambda
                val rate = number(0, "the rate")
                if (rate <= 0.0) throw EvaluationException("rand: the exponential rate is positive")
                -kotlin.math.ln(1.0 - uniform()) / rate
            }

            "poisson" -> {
                val lambda = number(0, "the mean")
                if (lambda < 0.0) throw EvaluationException("rand: the Poisson mean is not negative")
                if (lambda == 0.0) 0.0
                else if (lambda <= 30.0) {
                    // Knuth : produit d'uniformes jusqu'au passage sous e^-lambda
                    val limit = kotlin.math.exp(-lambda)
                    var product = 1.0
                    var count = 0
                    do {
                        count += 1
                        product *= uniform()
                    } while (product > limit)
                    (count - 1).toDouble()
                } else {
                    // au-delà de 30, l'approximation normale, documentée
                    val mean = lambda
                    val deviation = kotlin.math.sqrt(lambda)
                    val u1 = uniform().coerceAtLeast(1e-12)
                    val u2 = uniform()
                    val z = kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) *
                        kotlin.math.cos(2.0 * kotlin.math.PI * u2)
                    kotlin.math.round(mean + deviation * z).coerceAtLeast(0.0)
                }
            }

            // « bernoulli » est le nom exact de la binomiale à un essai, celui qu'appelle un
            // booléen : les deux noms sont acceptés pour le type bool, et Bernoulli seule pour lui
            "binomial", "bernoulli" -> {
                if (law == "bernoulli" && type != "bool") throw EvaluationException(
                    "rand: bernoulli gives a boolean, use rand(\"bool\", \"bernoulli\", p)"
                )
                // booléen : B(p) est une Bernoulli ; entier : B(n, p) compte les succès
                val first = number(0, "the probability or the number of trials")
                if (type == "bool") {
                    val probability = first.coerceIn(0.0, 1.0)
                    if (uniform() < probability) 1.0 else 0.0
                } else {
                    val trials = kotlin.math.round(first).toInt()
                    val probability = number(1, "the probability").coerceIn(0.0, 1.0)
                    if (trials <= 0) 0.0
                    else if (trials <= 200) {
                        var successes = 0
                        repeat(trials) { if (uniform() < probability) successes += 1 }
                        successes.toDouble()
                    } else {
                        val mean = trials * probability
                        val deviation = kotlin.math.sqrt(trials * probability * (1.0 - probability))
                        val u1 = uniform().coerceAtLeast(1e-12)
                        val u2 = uniform()
                        val z = kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) *
                            kotlin.math.cos(2.0 * kotlin.math.PI * u2)
                        kotlin.math.round(mean + deviation * z).coerceIn(0.0, trials.toDouble())
                    }
                }
            }

            else -> throw EvaluationException(
                "rand: unknown distribution « $law » (uniform, gauss, exponential, poisson, binomial)"
            )
        }

        val value = draw()
        return when (type) {
            "int" -> kotlin.math.round(value).toInt().v
            "uint" -> kotlin.math.round(value).toInt().coerceAtLeast(0).v
            "double", "positiveDouble" -> value.toFloat().v
            "bool" -> (value != 0.0).v
            else -> throw EvaluationException(
                "rand: unknown type « $type » (int, uint, double, positiveDouble, bool, string)"
            )
        }
    }

    private fun measureValue(args: List<Value>): Value {
        if (args.size != 2) throw EvaluationException(
            "measure expects a measure id and a property name, measure(0, \"proies\")"
        )
        val sim = simulator ?: return Value.Zero
        val id = when (val first = args[0]) {
            is IntegerValue -> first.value
            is StringValue -> sim.model.measures.firstOrNull { it.name == first.value }?.id ?: return Value.Zero
            else -> throw EvaluationException("measure: the first argument is an id or a name")
        }
        val property = when (val second = args[1]) {
            is StringValue -> second.value
            else -> throw EvaluationException("measure: the second argument is a property name, in quotes")
        }
        val measure = sim.model.measures.firstOrNull { it.id == id } ?: return Value.Zero
        // lecture du **dernier échantillon** (fin de pas précédent), jamais un calcul à la volée :
        // deux lecteurs du même pas voient la même valeur, quel que soit l'ordre d'exécution
        val value = sim.measureSample(measure.id, property) ?: return Value.Zero
        return value.toFloat().v
    }

    private fun getProperty(args: List<Value>): Value {
        if (args.size !in 1..3) throw EvaluationException(
            "get expects a property (get(\"poids\") : the current cell), a reactive " +
                "(get(\"poids\", 2)) or two offsets (get(\"poids\", 1, 0)), got ${args.size} arguments"
        )
        val sim = simulator ?: return Value.Zero
        val property = args[0]
        val cell = when (args.size) {
            // un seul argument : la case courante, forme documentée dans l'aide
            1 -> {
                val simulation = sim.simulation
                simulation.toIndex(
                    wrapCoordinate(x.int, simulation.width),
                    wrapCoordinate(y.int, simulation.height)
                )
            }

            2 -> {
                if (reactiveCells.isEmpty()) throw EvaluationException(
                    "get(…, reactive): the reactives are only chosen while a behaviour runs; " +
                        "in a condition, use two offsets, get(\"poids\", dx, dy)"
                )
                // le numéro de réactif est le DEUXIÈME argument ; lire args[0] ici faisait
                // toujours échouer get("poids", 2) (le premier argument est le nom, une chaîne)
                val index = when (val reactive = args[1]) {
                    is IntegerValue -> reactive.value
                    is StringValue -> throw EvaluationException(
                        "get(\"${(args[0] as? StringValue)?.value ?: args[0]}\", \"${reactive.value}\"): " +
                            "write the reactive as a number, get(\"poids\", 2)"
                    )
                    else -> throw EvaluationException(
                        "get expects a reactive number as its second argument, got $reactive"
                    )
                }
                reactiveCells.getOrElse(index - 1) { -1 }
            }
            else -> {
                val dx = neighbourOffset("get", "dx", args[1])
                val dy = neighbourOffset("get", "dy", args[2])
                val simulation = sim.simulation
                simulation.toIndex(
                    wrapCoordinate(x.int + dx, simulation.width),
                    wrapCoordinate(y.int + dy, simulation.height)
                )
            }
        }
        return readProperty(property, cell)
    }

    /**
     * `get("poids", reactive(2))` : l'adresse déclarative. Seul un réactif se lit — un produit ou
     * un agent créé par Add s'écrit seulement, et le refus le dit.
     */
    private fun getWithAddress(node: FunctionCall): Value {
        val address = node.arguments[1] as FunctionCall
        // r(n), p(n) et c(n) sont les formes courtes des trois adresses
        val kind = when (val written = address.name.content) {
            "r" -> "reactive"
            "p" -> "product"
            "c" -> "created"
            else -> written
        }
        if (kind != "reactive" && kind != "product" && kind != "created") return super.evaluate(node)
        if (kind != "reactive") throw EvaluationException(
            "get: a $kind is write-only — read a reactive instead, get(\"poids\", reactive(2))"
        )
        val index = evaluate(address.arguments.singleOrNull() ?: throw EvaluationException(
            "get(…, reactive(n)) expects a reactive number"
        )).int
        if (index < 1) throw EvaluationException(
            "get(…, reactive(n)): the reactives are numbered from 1, got $index"
        )
        val cell = when {
            // pendant l'analyse d'une formule il n'y a ni simulateur ni réactifs : on vérifie la
            // syntaxe, la valeur n'a pas de sens ici
            simulator == null -> return Value.Zero
            reactiveCells.isNotEmpty() -> reactiveCells.getOrElse(index - 1) { -1 }
            // hors d'un comportement (condition évaluée sans voisin, formule de champ) :
            // reactive(1) est la case courante ; au-delà, il n'y a pas de voisine désignée
            index == 1 -> simulator!!.simulation.toIndex(x.int, y.int)
            else -> throw EvaluationException(
                "get(…, reactive($index)): seulement reactive(1) — la case elle-même — est connue " +
                    "ici ; pour une voisine, écrivez get(\"poids\", dx, dy)"
            )
        }
        return readProperty(evaluate(node.arguments[0]), cell)
    }

    /** Valeur de [property] sur la case [cell] ; 0 quand l'agent ne la déclare pas. */
    private fun readProperty(property: Value, cell: Int): Value {
        if (cell < 0) return Value.Zero
        val sim = simulator ?: return Value.Zero
        val empty = sim.agents[cell] < 0
        val entity = sim.model.entityForId(sim.agents[cell])
            ?: (if (empty) sim.model.entityForId(emptyCellEntity) else null)
            ?: return Value.Zero
        val declared = when (property) {
            is StringValue -> entity.property(property.value)
            is IntegerValue -> entity.propertyById(property.value)
            else -> null
        } ?: return Value.Zero
        if (declared.name == AGE_PROPERTY) {
            // case vide : l'âge de l'agent qui va naître (valeur par défaut du type)
            return (if (empty) entity.initialAge else sim.ageAt(cell)).coerceAtLeast(0).v
        }
        return when (val value = if (empty) declared.defaultValue else sim.propertyValue(cell, declared.name)) {
            is PropertyValue.Integer -> value.value.v
            is PropertyValue.Real -> value.value.toFloat().v
            is PropertyValue.Bool -> value.value.v
            is PropertyValue.Text -> StringValue(value.value)
            null -> Value.Zero
            // une propriété vectorielle rend un vecteur, sur lequel dot, cross et le
            // produit par un scalaire s'appliquent
            is PropertyValue.Vector -> VectorValue(value.components.map { it.toFloat() })
            is PropertyValue.Matrix -> MatrixValue(value.rows, value.cols, value.components.map { it.toFloat() })
        }
    }

    /** `get(P, "nom")` ou `get(P, nom)` : nom de la variable globale désignée. */
    private fun isGlobalGet(node: FunctionCall): Boolean {
        val first = node.arguments.firstOrNull() as? VariableCall ?: return false
        return first.name.content == "P"
    }

    private fun globalGetName(node: FunctionCall): String {
        val second = node.arguments.getOrNull(1) ?: throw EvaluationException(
            "get(P, name) expects a variable name, get(P, \"vitesse\")"
        )
        return when (second) {
            is StringLiteral -> second.value.value
            is VariableCall -> second.name.content
            else -> throw EvaluationException(
                "get(P, name) expects a variable name string, get(P, \"vitesse\")"
            )
        }
    }

    /**
     * `get(P, "nom")` : valeur courante d'une variable globale. Pendant l'exécution, la valeur
     * vient du [Simulator] (elle change avec `set(P, …)` et revient au rembobinage) ; pendant la
     * validation, c'est la valeur initiale déclarée dans le modèle.
     */
    private fun getGlobalVariable(node: FunctionCall): Value {
        val name = globalGetName(node)
        val declared = simulator?.model?.variableForName(name)
            ?: globalVariableDefinitions[name]
            ?: throw EvaluationException("Unknown global variable '$name': declare it in Variables")
        simulator?.globalVariableValue(name)?.let { return it }
        return declared.initialValue?.toExpressionValue() ?: Value.Zero
    }

    /**
     * `onAgent(id)`: true when at least one of the eight neighbours of the current cell holds an
     * agent of that entity. The cell itself is not counted, exactly like `count(entityId)`: it
     * reads the same neighbour counts, which already exclude it and already respect the boundary
     * conditions of the behaviour.
     *
     * `onAgent(id, dx, dy)`: the same test on a single cell, at the offset (dx, dy) from the
     * current cell, the cell itself included for (0, 0). The offsets are limited to -1, 0 and 1
     * (an out-of-range offset is a formula error, rejected by [onAgentError]) and they wrap
     * around the grid like every other coordinate of this evaluator.
     *
     * A formula without a simulator (validation) answers false: the arguments are still checked.
     */
    private fun onAgent(args: List<Value>): Value {
        if (args.size != 1 && args.size != 3) throw EvaluationException(
            "onAgent expects 1 argument (onAgent(id), the eight neighbours) or 3 (onAgent(id, dx, dy), a single cell), got ${args.size}"
        )
        val entityId = args[0].int
        if (args.size == 1) return (agentCounts[entityId] > 0).v
        val dx = onAgentOffset("dx", args[1])
        val dy = onAgentOffset("dy", args[2])
        val sim = simulator ?: return false.v
        val simulation = sim.simulation
        val px = wrapCoordinate(x.int + dx, simulation.width)
        val py = wrapCoordinate(y.int + dy, simulation.height)
        return (sim.agents[simulation.toIndex(px, py)] == entityId).v
    }

    /**
     * `onAgent({0,1})` et `onAgent({0,1}, dx, dy)` : vrai si l'un des types listés est présent
     * parmi les huit voisins (ou sur la case à l'offset), comme `onAgent(id)` pour un type seul.
     */
    private fun onAgentSet(call: FunctionCall): Value {
        val args = call.arguments
        if (args.size != 1 && args.size != 3) throw EvaluationException(
            "onAgent expects 1 argument (onAgent(id) or onAgent({ids}), the eight neighbours) or 3 (onAgent(id, dx, dy) or onAgent({ids}, dx, dy), a single cell), got ${args.size}"
        )
        entityListError(call, limitTypes = false)?.let { throw EvaluationException(it) }
        val ids = (args[0] as ListLiteral).elements.mapNotNull { it.constantNumberOrNull()?.toInt() }.toSet()
        if (args.size == 1) return ids.any { agentCounts[it] > 0 }.v
        val dx = onAgentOffset("dx", evaluate(args[1]))
        val dy = onAgentOffset("dy", evaluate(args[2]))
        val sim = simulator ?: return false.v
        val simulation = sim.simulation
        val px = wrapCoordinate(x.int + dx, simulation.width)
        val py = wrapCoordinate(y.int + dy, simulation.height)
        return (sim.agents[simulation.toIndex(px, py)] in ids).v
    }

    /**
     * `hasAnyOf({0,1})`, `hasAllOf({0,1})`, `hasOnly({0,1})`, `hasExactly({0,1})`: set predicates
     * over the agent **types** present in the eight neighbours of the current cell.
     *
     * The list is turned into a bit mask (bit `id` for the type `id`), and so is the
     * neighbourhood ([neighbourTypesMask]); the four answers are then plain bit tests over two
     * ordinary numbers. The cell itself is not counted, like `count()`, and the edges wrap
     * around the grid.
     *
     * The empty list is refused by the validator: `hasAnyOf({})` would always be false and
     * `hasAllOf({})` always true, two conventions for the same notation. A list used anywhere
     * else, a computed id or an id outside 0..[NEIGHBOUR_SET_MAX_TYPES] - 1 is refused too, at
     * run time as well as in the validation.
     */
    private fun neighbourSet(name: String, call: FunctionCall): Value {
        neighbourSetCallError(call)?.let { throw EvaluationException(it) }
        val requested = (call.arguments[0] as ListLiteral).entityMask()
        val present = neighbourTypesMask
        return when (name) {
            "hasAnyOf" -> ((present and requested) != 0).v
            "hasAllOf" -> ((present and requested) == requested).v
            // no type outside the list: the listed ones may all be absent
            "hasOnly" -> ((present and requested) == present).v
            "hasExactly" -> (present == requested).v
            else -> throw EvaluationException("unknown set predicate: $name")
        }
    }

    /**
     * `count({0,1,3})`: number of neighbours whose entity is one of the listed types.
     *
     * The four `has…` predicates answer a truth value over the *set* of types present; this one
     * sums the per-type counts, because multiplicity matters — three neighbours of type 0 and
     * one of type 1 make four, not two. The list is deduplicated: `count({0,0})` is `count(0)`.
     *
     * Unlike the mask predicates there is no limit on the number of ids: no mask is built.
     */
    private fun countOfSet(call: FunctionCall): Value {
        val args = call.arguments
        if (args.size != 1 && args.size != 3) throw EvaluationException(
            "count expects count({ids}) or count({ids}, x, y), got ${args.size} arguments"
        )
        entityListError(call, limitTypes = false)?.let { throw EvaluationException(it) }
        val list = args[0] as ListLiteral
        val ids = mutableSetOf<Int>()
        for (element in list.elements) {
            element.constantNumberOrNull()?.toInt()?.let { ids.add(it) }
        }
        if (args.size == 3) {
            val sim = simulator?.simulation
            if (sim == null || simulator == null) return Value.Zero
            val origin = sim.toIndex(
                wrapCoordinate(evaluate(args[1]).int, sim.width),
                wrapCoordinate(evaluate(args[2]).int, sim.height)
            )
            var total = 0
            for (id in ids) {
                for (direction in Direction.entries) {
                    if (simulator.agents[sim.moveIndex(origin, direction)] == id) total += 1
                }
            }
            return total.v
        }
        var total = 0
        for (id in ids) total += if (absoluteCoordinates) globalAgentCount(id) else agentCounts[id]
        return total.v
    }

    /** Nombre d'agents dans toute la grille ; -1 tous les agents, -2 cases vides, id type précis. */
    private fun globalAgentCount(entityId: Int): Int {
        val agents = simulator?.agents ?: return 0
        if (entityId == COUNT_ALL_AGENTS) return agents.count { it >= 0 }
        if (entityId == COUNT_EMPTY_CELLS) return agents.count { it < 0 }
        if (entityId < 0) return 0
        return agents.count { it == entityId }
    }

    /**
     * Offset argument of `onAgent(id, dx, dy)`: -1, 0 or 1.
     *
     * A dynamic function is never checked for arity by [Evaluator.check]: a wrong call reaches
     * the run time, where the simulator silently ignores the formula. An offset outside [-1, 1]
     * is refused here rather than reading an arbitrary cell: two cells away, the offset wraps
     * around a small grid and answers about the wrong neighbour without any sign of error.
     */
    private fun onAgentOffset(label: String, value: Value): Int = neighbourOffset("onAgent", label, value)

    /** Offsets of `onAgent(id, dx, dy)` and `age(dx, dy)`: -1, 0 or 1, the messages name the function. */
    private fun neighbourOffset(function: String, label: String, value: Value): Int {
        if (value is BooleanValue) throw EvaluationException(
            "$function: $label must be -1, 0 or 1, not a boolean"
        )
        val amount = value.float
        if (amount != floor(amount)) throw EvaluationException(
            "$function: $label must be a whole number (-1, 0 or 1), got $amount"
        )
        val offset = amount.toInt()
        if (offset < -1 || offset > 1) throw EvaluationException(
            "$function: $label must be -1, 0 or 1, got $offset"
        )
        return offset
    }
}

/**
 * Names of the state tests: boolean functions that read the state of the simulation or of its
 * view (activation of a behaviour or of a modifier, visibility of a entity, paste options).
 *
 * They are accepted **only** in the condition of a simulation modifier: an action formula and
 * the condition of a behaviour refuse them (see [validateActionFormula] and
 * [validatePredicateFormula]).
 */
val stateTestFunctions: Set<String> = setOf(
    "IsActive", "IsBehaviourActive", "IsModifierActive",
    "IsToricSelectionOn", "IsOverwritingOn", "IsVisible",
    "GetBoundaryType", "GetBoundaryValue"
)

/** Name of the first state test called by this expression, `null` when it calls none. */
fun Expression.stateTestName(): String? = stateTestFunctions.firstOrNull { containsFunctionCall(it) }

/** Name of the first state test called by this formula, `null` when none (or when it does not parse). */
fun String.stateTestUsedName(): String? =
    try { parseExpression().stateTestName() } catch (e: Exception) { null }

/** Message returned when a state test is written outside the condition of a simulation modifier. */
fun misplacedStateTest(name: String, context: String): String =
    "$name is a state test: it belongs to the condition of a simulation modifier, not to $context"

fun createEvaluator(simulator: Simulator) = NetbioDynEvaluator(simulator)

fun createEvaluator() = NetbioDynEvaluator(null)

/**
 * Positive modulo: wraps [v] into `[0, n)` — toroidal coordinates (see
 * [com.centyllion.model.Simulation.moveIndex]).
 *
 * A negative value comes back from the opposite edge (-1 becomes n - 1), a value past the edge
 * restarts at 0. Used by the model functions that take coordinates and by the toric paste of
 * the view (a paste that overflows the grid is folded instead of being clipped).
 */
fun wrapCoordinate(v: Int, n: Int): Int = if (n <= 0) 0 else ((v % n) + n) % n

/**
 * Error message of the first malformed `onAgent(...)` call of this expression, `null` when all
 * of them are well formed.
 *
 * The dynamic functions (`count`, `field`, `agent`...) have no arity check of their own: only
 * the name of a function is checked by [Evaluator.check], and a wrong call fails at run time —
 * silently for the simulator, which makes the behaviour simply never apply. `onAgent` also
 * restricts its two offsets to [-1, 1], so the check is done here, in the formula validation:
 * without it `onAgent(0, 5, 5)` would be accepted and would then read an arbitrary cell of the
 * grid (and, on a grid of 5 cells wide, wrap back to a plausible-looking neighbour).
 *
 * A constant offset is checked; a computed one (`onAgent(0, step, 0)`) is only checked when the
 * formula runs, where [NetbioDynEvaluator] throws the same kind of message.
 */
/**
 * Error message of the first malformed `age(...)` or `ageAt(...)` call of this expression,
 * `null` when all of them are well formed.
 *
 * `age(n)` takes one argument. `age(dx, dy)` takes two offsets in [-1, 1] and reads the
 * neighbourhood of the current cell: it is accepted only when [spatialAgeAllowed], that is in
 * the condition of a behaviour (a field formula, a modifier condition or an action formula has
 * no current cell, and the configuration has no cell either). `ageAt(x, y)` takes two absolute
 * coordinates, and only its arity is checked here.
 *
 * A constant argument is checked here; a computed one (`age(dx, 0)`) is checked when the
 * formula runs, where [NetbioDynEvaluator] throws the same kind of message.
 */
fun Expression.ageError(spatialAgeAllowed: Boolean = false): String? {
    if (this is FunctionCall) when (name.content) {
        "age" -> ageCallError(arguments, spatialAgeAllowed)?.let { return it }
        "ageAt" -> if (arguments.size != 2) {
            return "ageAt expects 2 arguments (ageAt(x, y), the absolute cell), got ${arguments.size}"
        }
    }
    for (child in children) {
        if (child is Expression) child.ageError(spatialAgeAllowed)?.let { return it }
    }
    return null
}

/**
 * Refuse `get("poids", reactive(n))` et `age(n)` là où il n'y a pas de réactif : condition d'un
 * modificateur, formule de champ. Le deuxième argument de `get` à deux arguments désigne toujours
 * un réactif (un entier nu ou `reactive(n)`) ; à trois arguments, ce sont deux décalages.
 */
fun Expression.reactiveAccessError(context: String): String? {
    if (this is FunctionCall) when (name.content) {
        "get" -> {
            val global = arguments.size == 2 &&
                (arguments[0] as? com.centyllion.expression.VariableCall)?.name?.content == "P"
            if (!global && arguments.size == 2) return "get(…, reactive(n)) lit le réactif d'un " +
                "comportement : il n'y en a pas dans $context — écrivez get(\"poids\", dx, dy) ou " +
                "get(\"poids\", x, y)"
        }
        "age" -> if (arguments.size == 1) return "age(n) lit le réactif d'un comportement : il " +
            "n'y en a pas dans $context — écrivez ageAt(x, y)"
    }
    for (child in children) {
        if (child is Expression) child.reactiveAccessError(context)?.let { return it }
    }
    return null
}

private fun ageCallError(arguments: List<Expression>, spatialAgeAllowed: Boolean): String? = when (arguments.size) {
    1 -> null
    2 -> {
        if (!spatialAgeAllowed) {
            "age(dx, dy) reads the neighbourhood of a cell: it is only available in the " +
                "condition of a behaviour (for an absolute cell, use ageAt(x, y))"
        } else {
            var error: String? = null
            for ((label, argument) in listOf("dx" to arguments[0], "dy" to arguments[1])) {
                val value = argument.constantNumberOrNull() ?: continue
                if (value != floor(value) || value < -1.0 || value > 1.0) {
                    val shown = if (value == floor(value)) value.toInt().toString() else value.toString()
                    error = "age: the offset $label must be -1, 0 or 1, got $shown"
                    break
                }
            }
            error
        }
    }
    else -> "age expects 1 argument (age(n), a reactive) or 2 (age(dx, dy), an offset within -1..1), got ${arguments.size}"
}

/** Vrai si la formule appelle `age(dx, dy)` : la table des âges du voisinage doit être remplie. */
fun String.readsNeighbourAge(): Boolean = contains("age(")

fun Expression.onAgentError(): String? {
    if (this is FunctionCall && name.content == "onAgent") onAgentCallError(arguments)?.let { return it }
    for (child in children) {
        if (child is Expression) child.onAgentError()?.let { return it }
    }
    return null
}

private fun onAgentCallError(arguments: List<Expression>): String? {
    if (arguments.size == 1) return null
    if (arguments.size != 3) return "onAgent expects 1 argument (onAgent(id), the eight neighbours) or 3 (onAgent(id, dx, dy), a single cell), got ${arguments.size}"
    for ((label, argument) in listOf("dx" to arguments[1], "dy" to arguments[2])) {
        val value = argument.constantNumberOrNull() ?: continue
        if (value != floor(value) || value < -1.0 || value > 1.0) {
            val shown = if (value == floor(value)) value.toInt().toString() else value.toString()
            return "onAgent: the offset $label must be -1, 0 or 1, got $shown"
        }
    }
    return null
}

/**
 * Number of agent types the set predicates can represent: one bit per type in a 32-bit integer,
 * bit 31 being the sign bit. Ids 0 to 29 are therefore usable, and a model that declares more
 * than [NEIGHBOUR_SET_MAX_TYPES] entities cannot be described by `hasAnyOf`, `hasAllOf`, `hasOnly`
 * or `hasExactly` — the model diagnostic says so ([com.centyllion.model.EntityModel.diagnose]),
 * because a mask that silently drops a type would answer a wrong result without any sign of it.
 */
const val NEIGHBOUR_SET_MAX_TYPES: Int = 30

/**
 * Names of the four set predicates over the agent types present in the eight neighbours of the
 * current cell. They are lower case, like every other formula function (the upper case is
 * reserved for the meta-commands and the state tests).
 *
 * The names say the direction of the comparison instead of `isSubsetOf`/`isSupersetOf`, whose
 * subject is ambiguous: `hasAnyOf` = at least one listed type is there, `hasAllOf` = every listed
 * type is there, `hasOnly` = no type outside the list is there, `hasExactly` = both.
 */
val neighbourSetFunctions: Set<String> = setOf("hasAnyOf", "hasAllOf", "hasOnly", "hasExactly")

/** Name of the first set predicate called by this expression, `null` when it calls none. */
fun Expression.neighbourSetName(): String? = neighbourSetFunctions.firstOrNull { containsFunctionCall(it) }

/** Name of the first set predicate called by this formula, `null` when none (or when it does not parse). */
fun String.neighbourSetUsedName(): String? =
    try { parseExpression().neighbourSetName() } catch (e: Exception) { null }

/** True when this expression calls one of the set predicates (see [neighbourSetFunctions]). */
fun Expression.neighbourSetUsed(): Boolean = neighbourSetName() != null

/**
 * Mask of the agent ids of a entity list already accepted by [neighbourSetCallError]: bit `id`
 * is set for every listed id, and two listings of the same id are one bit.
 *
 * The ids are limited to 0..[NEIGHBOUR_SET_MAX_TYPES] - 1: `1 shl 31` is the sign bit of the
 * 32-bit integer used at run time, so an id past the limit would wrap into a type that is not
 * the one written — a wrong answer with no sign of it. Refused here, and by the validation.
 */
private fun ListLiteral.entityMask(): Int {
    var mask = 0
    for (element in elements) {
        val value = element.constantNumberOrNull()
            ?: throw EvaluationException("An agent list holds constant agent ids only, e.g. {0,1}")
        if (value != floor(value)) throw EvaluationException("An agent list holds whole agent ids only, got $value")
        val id = value.toInt()
        if (id < 0 || id >= NEIGHBOUR_SET_MAX_TYPES) throw EvaluationException(
            "Agent id $id cannot be represented in an agent list (ids 0 to ${NEIGHBOUR_SET_MAX_TYPES - 1})"
        )
        mask = mask or (1 shl id)
    }
    return mask
}

/**
 * Error message of the first malformed set predicate call of this expression, `null` when all of
 * them are well formed.
 *
 * Two rules are enforced here, both impossible to recover from at run time:
 * - a list `{0,1,3}` is accepted **only** as the single argument of [neighbourSetFunctions]; used
 *   as a value it would be read as its mask (`count(0) + {1}` would add 2), and the type checker
 *   has nothing to say about it since a mask is an ordinary number;
 * - the list is neither empty nor made of non-existent ids. `{}` is refused because the two
 *   conventions collide (`hasAnyOf({})` always false, `hasAllOf({})` always true), and a computed
 *   or out-of-range id would silently answer about another type.
 */
fun Expression.neighbourSetError(): String? {
    if (this is FunctionCall && name.content in neighbourSetFunctions) {
        // the single argument is a list, checked as a whole: it is not walked into again
        return neighbourSetCallError(this)
    }
    // count({0,1}) et onAgent({0,1}) prennent aussi une liste de types : count additionne des
    // comptes, onAgent teste une présence ; aucune limite de 30 types ne s'applique.
    if (this is FunctionCall && name.content in setOf("count", "onAgent") &&
        arguments.firstOrNull() is ListLiteral) {
        return entityListError(this, limitTypes = false)
    }
    if (this is ListLiteral) {
        return "A list {…} may only be the argument of count, onAgent, hasAnyOf, hasAllOf, hasOnly or hasExactly"
    }
    for (child in children) {
        if (child is Expression) child.neighbourSetError()?.let { return it }
    }
    return null
}

private fun neighbourSetCallError(call: FunctionCall): String? = entityListError(call, limitTypes = true)

/**
 * Validates a entity list argument. [limitTypes] is false for `count({…})`, which sums counts
 * instead of building the 30-bit mask of the `has…` predicates: there is no width limit there.
 */
private fun entityListError(call: FunctionCall, limitTypes: Boolean): String? {
    val name = call.name.content
    val arities = if (name == "count" || name == "onAgent") setOf(1, 3) else setOf(1)
    if (call.arguments.size !in arities) {
        return if (name == "count" || name == "onAgent")
            "$name expects an agent list, optionally with two coordinates or offsets (e.g. $name({0,1}) or $name({0,1}, x, y)), got ${call.arguments.size} arguments"
        else "$name expects one agent list, e.g. $name({0,1}), got ${call.arguments.size} arguments"
    }
    val list = call.arguments[0] as? ListLiteral
        ?: return "$name expects an agent list literal, e.g. $name({0,1}), not a computed value"
    if (list.elements.isEmpty()) return "$name: the empty list {} is not allowed (write at least one id, e.g. $name({0}))"
    for (element in list.elements) {
        if (element is ListLiteral) return "$name: an agent list cannot contain another list"
        val value = element.constantNumberOrNull()
            ?: return "$name: an agent list holds constant agent ids only, e.g. {0,1}"
        if (value != floor(value)) return "$name: an agent list holds whole agent ids only, got $value"
        val id = value.toInt()
        if (id < 0) return "$name: an agent list names agent types, not the sentinels -1 (all agents) and -2 (empty cells); use count(-1) for all agents, got $id"
        if (limitTypes && id >= NEIGHBOUR_SET_MAX_TYPES) return "$name: agent id $id cannot be represented in an agent list (ids 0 to ${NEIGHBOUR_SET_MAX_TYPES - 1})"
    }
    return null
}

/** Ids named by the entity lists of this expression, in the order they appear. */
fun Expression.neighbourSetEntityIds(): List<Int> {
    val ids = mutableListOf<Int>()
    fun collect(expression: Expression) {
        if (expression is FunctionCall &&
            (expression.name.content in neighbourSetFunctions ||
                expression.name.content == "count" || expression.name.content == "onAgent")) {
            val list = expression.arguments.firstOrNull() as? ListLiteral
            if (list != null) {
                for (element in list.elements) {
                    element.constantNumberOrNull()?.let { ids.add(it.toInt()) }
                }
            }
            if (expression.name.content in neighbourSetFunctions) return
        }
        for (child in expression.children) if (child is Expression) collect(child)
    }
    collect(this)
    return ids
}

/**
 * Validates a formula: it must parse, reference only known functions and variables, and
 * evaluate without error. Returns an error message, or null when valid.
 *
 * [allowStateTests] opens the grammar to the state tests (`IsBehaviourActive`, `IsVisible`...). They are
 * refused by default because the only place they belong to is the condition of a simulation
 * modifier: see [validateModifierCondition], [validatePredicateFormula] and
 * [validateActionFormula].
 *
 * [entityIds] lets the caller check the ids of the entity lists (`hasAnyOf({0,1})`) against the
 * model: without it (a formula edited before the model is known) the syntax is checked but an
 * id that no entity carries is only caught by the model diagnostic, which knows the entities.
 */
fun validateFormula(
    formula: String,
    allowStateTests: Boolean = false,
    entityIds: Set<Int>? = null,
    spatialAgeAllowed: Boolean = false,
    variables: List<GlobalVariable> = emptyList()
): String? {
    // the state tests are evaluable during the check: the context rule is applied below, with a
    // message that names the function instead of a generic "function doesn't exist"
    val evaluator = createEvaluator().also {
        it.stateTestsAllowed = true
        it.globalVariableDefinitions = variables.associateBy { variable -> variable.name }
    }
    return try {
        val parsed = formula.parseExpression()
        // onAgent takes one argument or three, and its offsets are limited to [-1, 1]: the
        // dynamic functions have no arity check of their own, so the call is verified here
        parsed.onAgentError()?.let { return it }
        // age takes one argument (the reactive) or two (an offset within -1..1, behaviour
        // cells only); ageAt takes two absolute coordinates. Same reason as onAgent above.
        parsed.ageError(spatialAgeAllowed)?.let { return it }
        // a entity list is an argument of the four set predicates and nothing else
        parsed.neighbourSetError()?.let { return it }
        if (entityIds != null) {
            parsed.neighbourSetEntityIds().firstOrNull { it !in entityIds }?.let {
                return "Agent with id $it doesn't exist for this agent list"
            }
        }
        val errors = evaluator.check(parsed)
        if (errors.isNotEmpty()) return errors.first().message
        if (!allowStateTests) parsed.stateTestName()?.let { return misplacedStateTest(it, "a formula") }
        evaluator.evaluate(parsed)
        null
    } catch (e: Exception) {
        e.message
    }
}

/**
 * Validates the condition of a simulation modifier: the state tests are accepted there, and
 * only there. Returns an error message, or null when valid.
 *
 * The set predicates over the neighbourhood are refused: they read the eight neighbours of a
 * cell, and a modifier runs once per step, outside any cell — the counts are not filled, so the
 * test would answer false without any sign of it.
 */
fun validateModifierCondition(formula: String, variables: List<GlobalVariable> = emptyList()): String? {
    // le nom est d'abord lu dans l'arbre ; à défaut (formule qui ne s'analyse pas encore), un
    // simple repère textuel suffit à refuser, avec le même message
    // les fonctions qui décrivent le voisinage d'une case : les quatre prédicats d'ensemble,
    // countEmpty() et onAgent() ; aucune n'a de sens hors d'une case
    val cellScoped = neighbourSetFunctions + setOf("countEmpty", "onAgent")
    val neighbourSetName = formula.neighbourSetUsedName()
        ?: cellScoped.firstOrNull { Regex("\\b" + it + "\\s*\\(").containsMatchIn(formula) }
    neighbourSetName?.let {
        return "$it reads the eight neighbours of a cell: it belongs to the formula of a behaviour or of a field, not to the condition of a simulation modifier"
    }
    runCatching { formula.parseExpression() }
        .getOrNull()?.reactiveAccessError("la condition d'un modificateur")?.let { return it }
    return validateFormula(formula, allowStateTests = true, variables = variables)
}


/**
 * Validates a behaviour condition formula: it must parse, reference only
 * known functions and variables, and evaluate to a boolean (logical predicate).
 * `field(id)`, `field(id, dx, dy)` and `agent(x, y)` are allowed (the simulator
 * state is available when the formula is evaluated). The state tests (`Is...`) are refused:
 * they read the simulation as a whole and belong to the condition of a modifier.
 * Returns an error message, or null when valid.
 */
fun validatePredicateFormula(
    formula: String,
    entityIds: Set<Int>? = null,
    variables: List<GlobalVariable> = emptyList()
): String? {
    // explicit message: a state test here is a mistake, not an unknown function
    formula.stateTestUsedName()?.let { return misplacedStateTest(it, "the condition of a behaviour") }
    val error = validateFormula(formula, entityIds = entityIds, spatialAgeAllowed = true, variables = variables)
    if (error != null) return error
    return try {
        if (formula.parseExpression().inferType(variables.expressionTypes()) != ExprType.Boolean) {
            "Formula must be a logical predicate returning true or false (e.g. count(0) >= 3 && step > 10)"
        } else null
    } catch (e: Exception) {
        e.message
    }
}

/**
 * Validates the predicate of a geometry boundary condition (GEOMETRY.md §3).
 *
 * The formula is read on one cell (`x`, `y` = that cell): `get(...)`, `field(...)`,
 * `agent(x, y)`, `ageAt(x, y)`, `measure(...)`, `x`, `y`, `step` keep their meaning. What needs
 * the neighbourhood or the reactives of a behaviour is refused: `count`, `countEmpty`, `onAgent`,
 * the set predicates, `age(n)`, `reactive()/product()/created()` would silently answer 0 or
 * false outside that context. `rand()` is refused (a condition must not draw numbers) and the
 * state tests `Is...`/`GetBoundary...` stay reserved to simulation modifiers.
 *
 * Returns an error message, or null when valid.
 */
fun validateBoundaryPredicate(
    formula: String,
    entityIds: Set<Int>? = null,
    variables: List<GlobalVariable> = emptyList()
): String? {
    formula.stateTestUsedName()?.let {
        return misplacedStateTest(it, "the predicate of a boundary condition")
    }
    val parsed = runCatching { formula.parseExpression() }.getOrNull()
    if (parsed != null) {
        parsed.reactiveAccessError("le prédicat d'une condition aux limites")?.let { return it }
        val refused = listOf("rand", "age", "count", "countEmpty", "onAgent") + neighbourSetFunctions
        refused.firstOrNull { parsed.containsFunctionCall(it) }?.let { name ->
            return when (name) {
                "rand" -> "rand() is refused in a boundary predicate: a condition must not draw random numbers"
                "age" -> "age(n) reads the reactives of a behaviour: in a boundary predicate use ageAt(x, y) or get(\"age\")"
                else -> "$name() reads the neighbourhood of a behaviour cell: it is refused in a boundary predicate"
            }
        }
    }
    val error = validateFormula(formula, entityIds = entityIds, variables = variables)
    if (error != null) return error
    return try {
        if (formula.parseExpression().inferType(variables.expressionTypes()) != ExprType.Boolean) {
            "Formula must be a logical predicate returning true or false (e.g. get(\"mass\") < 20 && get(\"age\") > 10)"
        } else null
    } catch (e: Exception) {
        e.message
    }
}

/**
 * Validates a field formula: it must parse, reference only known functions
 * and variables, and evaluate to a number.
 * Returns an error message, or null when valid.
 */
fun validateNumericFormula(formula: String, entityIds: Set<Int>? = null, variables: List<GlobalVariable> = emptyList()): String? {
    // Une formule de champ est facultative : un champ sans formule garde sa valeur (ou est piloté
    // par un système d'équations). Une formule vide est donc valide, et une formule mal formée
    // doit renvoyer un message sans faire échouer l'éditeur.
    if (formula.isBlank()) return null
    formula.stateTestUsedName()?.let { return misplacedStateTest(it, "the formula of a field") }
    val parsed = runCatching { formula.parseExpression() }.getOrNull()
    if (parsed != null && parsed.containsFunctionCall("rand")) return RANDOM_IN_FIELD
    parsed?.reactiveAccessError("une formule de champ")?.let { return it }
    val error = validateFormula(formula, entityIds = entityIds, variables = variables)
    if (error != null) return error
    return try {
        if (formula.parseExpression().inferType(variables.expressionTypes()) != ExprType.Number) {
            "Formula must return a number (e.g. current * 0.9)"
        } else null
    } catch (e: Exception) {
        e.message
    }
}

/**
 * Validation d'une expression d'export : contexte global (fin de pas, hors case), comme la
 * condition d'un modificateur, mais `rand()` est autorisé et les fonctions globales
 * `count(id)` compte dans toute la grille (`count(-1)` tous les agents, `count(-2)` les cases
 * vides). Les fonctions qui lisent le voisinage d'une case (`countEmpty`, `onAgent`, prédicats
 * d'ensemble) et `get(...)`/`age(n)` sont refusées.
 */
private fun validateExportExpression(
    formula: String,
    expected: ExprType,
    variables: List<GlobalVariable> = emptyList()
): String? {
    if (formula.isBlank()) return "The formula is empty"
    val parsed = runCatching { formula.parseExpression() }.getOrNull() ?: run {
        return runCatching { formula.parseExpression() }.exceptionOrNull()?.message
    }
    parsed.reactiveAccessError("une formule d'export")?.let { return it }
    if (parsed.containsCellGet()) {
        return "get(…) reads the cell of a behaviour: an export has no current cell; use measure(…), agent(x, y) or get(P, \"name\") for a global variable"
    }
    val refused = listOf("age", "countEmpty", "onAgent") + neighbourSetFunctions
    refused.firstOrNull { parsed.containsFunctionCall(it) }?.let { name ->
        return when (name) {
            "age" -> "age(n) reads the reactives of a behaviour: use ageAt(x, y) in an export"
            else -> "$name() reads the neighbourhood of a cell: it is refused in an export"
        }
    }
    val evaluator = createEvaluator().also {
        it.stateTestsAllowed = true
        it.exportContextAllowed = true
        it.globalVariableDefinitions = variables.associateBy { variable -> variable.name }
    }
    val errors = evaluator.check(parsed)
    if (errors.isNotEmpty()) return errors.first().message
    val inferred = try {
        parsed.inferType(variables.expressionTypes())
    } catch (e: Exception) {
        return e.message
    }
    if (inferred != expected) {
        return when (expected) {
            ExprType.Number -> "Formula must return a number"
            ExprType.Boolean -> "Formula must be a logical predicate returning true or false"
            ExprType.String -> "Formula must return a string"
        }
    }
    if (!parsed.containsFunctionCall("rand")) {
        try {
            evaluator.evaluate(parsed)
        } catch (e: Exception) {
            return e.message
        }
    }
    return null
}

/** Vrai si l'expression contient un `get(...)` de propriété de case, et non `get(P, …)`. */
internal fun Expression.containsCellGet(): Boolean {
    if (this is FunctionCall && name.content == "get") {
        val global = arguments.size == 2 &&
            (arguments[0] as? com.centyllion.expression.VariableCall)?.name?.content == "P"
        if (!global) return true
    }
    return children.filterIsInstance<Expression>().any { it.containsCellGet() }
}

/** Valide la formule d'une colonne d'export : syntaxe, contexte et type déclaré. */
fun validateExportFormula(formula: String, type: ExportColumnType, model: EntityModel? = null): String? {
    val expected = when (type) {
        ExportColumnType.NUMBER -> ExprType.Number
        ExportColumnType.BOOLEAN -> ExprType.Boolean
        ExportColumnType.STRING -> ExprType.String
    }
    return validateExportExpression(formula, expected, model?.variables ?: emptyList())
}

/** Valide le prédicat global d'un export : booléen, dans le contexte d'export. */
fun validateExportPredicate(formula: String, model: EntityModel? = null): String? =
    validateExportExpression(formula, ExprType.Boolean, model?.variables ?: emptyList())

object SimpleFieldEvaluator : FieldEvaluator {
    override fun evaluateField(/*step: Int, position: Position, */current: Float): Float = current

}

class FormulaFieldEvaluator(
    val field: Field,
    val formula: String,
    val evaluator: NetbioDynEvaluator
) : FieldEvaluator {

    private val expression = formula.parseExpression()

    /**
     * True when the formula reads the neighbour agents of the cell (the counts published by the
     * simulator): `count()`, `countEmpty()`, `onAgent`, whose one-argument form answers about
     * the eight neighbours, and the four set predicates over the agent types present there.
     */
    val usesCount: Boolean = expression.containsFunctionCall("count") ||
            expression.containsFunctionCall("countEmpty") ||
            expression.containsFunctionCall("onAgent") ||
            expression.neighbourSetUsed()

    override fun evaluateField(/*step: Int, position: Position, */current: Float): Float {
        evaluator.current = current.v
        // refus à l'exécution, doublé d'un refus à la validation (validateFieldFormula). Le
        // drapeau est rendu en sortie : l'évaluateur est partagé avec les comportements.
        val previous = evaluator.randomRefusal
        evaluator.randomRefusal = RANDOM_IN_FIELD
        try {
            return evaluator.evaluate(expression).float
        } finally {
            evaluator.randomRefusal = previous
        }
    }

}