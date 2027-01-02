package com.centyllion.model

import com.benasher44.uuid.Uuid
import com.benasher44.uuid.uuid4
import com.centyllion.expression.parseExpression
import com.centyllion.expression.v
import com.centyllion.i18n.Locale
import com.centyllion.i18n.Locales
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Transient
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** Update plan values for [EntityModel.updatePlan]. */
const val PARALLEL_UPDATE_PLAN = "Parallel"
const val SEQUENTIAL_UPDATE_PLAN = "Sequential"

enum class Direction {
    Left, Right, Up, Down, LeftUp, RightUp, LeftDown, RightDown;

    val deltaX
        get() = when (this) {
            Left, LeftUp, LeftDown -> -1
            Right, RightUp, RightDown -> 1
            else -> 0
        }

    val deltaY
        get() = when (this) {
            Up, LeftUp, RightUp -> -1
            Down, LeftDown, RightDown -> 1
            else -> 0
        }

    val opposite
        get() = when (this) {
            Left -> Right
            Right -> Left
            Up -> Down
            Down -> Up
            LeftUp -> RightDown
            RightUp -> LeftDown
            LeftDown -> RightUp
            RightDown -> LeftUp
        }

    companion object {

        val default = setOf(Left, Up, Right, Down)
        val extended = setOf(LeftUp, LeftDown, RightUp, RightDown)

    }
}

fun <T> List<T>.identityFirstIndexOf(value: T): Int {
    val identity = this.indexOfFirst { it === value }
    return if (identity < 0) this.indexOf(value) else identity
}

enum class Operator(val label: String) {
    Equals("="), NotEquals("!="), LessThan("<"), LessThanOrEquals("<="), GreaterThan(">"), GreaterThanOrEquals(">=")
}

@Serializable
data class Predicate<C : Comparable<C>>(
    val op: Operator,
    val constant: C
) {
    fun check(value: C) = when (op) {
        Operator.Equals -> value == constant
        Operator.NotEquals -> value != constant
        Operator.LessThan -> value < constant
        Operator.LessThanOrEquals -> value <= constant
        Operator.GreaterThan -> value > constant
        Operator.GreaterThanOrEquals -> value >= constant
    }
}

@Serializable
data class Asset3d(
    val url: String, val opacity: Double = 1.0,
    val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0,
    val xScale: Double = 1.0, val yScale: Double = 1.0, val zScale: Double = 1.0,
    val xRotation: Double = 0.0, val yRotation: Double = 0.0, val zRotation: Double = 0.0
)

sealed interface ModelElement {
    val uuid: Uuid
    val name: String
    val description: String
}

/**
 * État d'une paroi pour un **champ**.
 *
 * Contrairement aux agents, un champ peut avoir une paroi *à valeur imposée* : c'est la condition
 * de Dirichlet, où la paroi se comporte comme un réservoir qui maintient une valeur fixe.
 */
@Serializable
enum class FieldWallState {
    /** Paroi imperméable (Neumann) : rien ne traverse, le champ ne fuit pas par ce côté. */
    NEUMANN,

    /** Paroi torique : ce qui sort d'un côté ressort du côté opposé. */
    TORIC,

    /** Paroi à valeur imposée (Dirichlet) : le champ y vaut la valeur réglée. */
    DIRICHLET,
}

/**
 * État des quatre parois d'un champ, avec la valeur imposée de chaque paroi de Dirichlet.
 *
 * Indices de paroi utilisés partout : **0 = gauche, 1 = droite, 2 = haut, 3 = bas**.
 */
@Serializable
data class FieldWalls(
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val left: FieldWallState = FieldWallState.TORIC,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val right: FieldWallState = FieldWallState.TORIC,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val top: FieldWallState = FieldWallState.TORIC,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val bottom: FieldWallState = FieldWallState.TORIC,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val leftValue: Float = 0f,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val rightValue: Float = 0f,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val topValue: Float = 0f,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val bottomValue: Float = 0f,
) {
    fun state(side: Int): FieldWallState = when (side) {
        0 -> left
        1 -> right
        2 -> top
        else -> bottom
    }

    fun value(side: Int): Float = when (side) {
        0 -> leftValue
        1 -> rightValue
        2 -> topValue
        else -> bottomValue
    }

    fun withState(side: Int, state: FieldWallState): FieldWalls = when (side) {
        0 -> copy(left = state)
        1 -> copy(right = state)
        2 -> copy(top = state)
        else -> copy(bottom = state)
    }

    fun withValue(side: Int, value: Float): FieldWalls = when (side) {
        0 -> copy(leftValue = value)
        1 -> copy(rightValue = value)
        2 -> copy(topValue = value)
        else -> copy(bottomValue = value)
    }

    /** Vrai quand les quatre parois sont toriques : rien à traiter aux bords. */
    val isAllToric: Boolean
        get() = left == FieldWallState.TORIC && right == FieldWallState.TORIC &&
                top == FieldWallState.TORIC && bottom == FieldWallState.TORIC

    companion object {
        /** Les quatre parois imperméables (Neumann). */
        val impermeable = FieldWalls(
            FieldWallState.NEUMANN, FieldWallState.NEUMANN,
            FieldWallState.NEUMANN, FieldWallState.NEUMANN
        )
    }
}

@Serializable
data class Field(
    val id: Int = 0,
    override val name: String = "",
    val color: String = "SkyBlue",
    val invisible: Boolean = false,
    override val description: String = "",
    val speed: Float = 0.8f,
    val halfLife: Int = 10,
    val allowedDirection: Set<Direction> = Direction.default,
    /** Opacity of the field rendering, in percent: 0 = invisible, 100 = fully opaque. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val opacity: Int = 100,

    /** Domaine de valeurs du champ ; absent des fichiers historiques = `UNIT` `[minField, 1]`. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val range: FieldRange = FieldRange.UNIT,

    /** Contrainte de signe appliquée après chaque écriture ; absent = aucune. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val sign: FieldSignConstraint = FieldSignConstraint.NONE,

    /** Toric boundary (wrap-around, default). When false the field has an
     *  impermeable boundary: it does not diffuse across the grid edges
     *  (best-effort: no exchange through the walls). */
    val toric: Boolean = true,

    /**
     * État des quatre parois. `null` pour les fichiers antérieurs, qui ne connaissaient que
     * [toric] : on retombe alors sur quatre parois toriques, ou quatre parois imperméables
     * quand `toric` est faux. Aucune conversion silencieuse : un fichier relu puis réenregistré
     * garde exactement le même comportement.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val walls: FieldWalls? = null,

    val formula: String = "",
    @Transient override val uuid: Uuid = uuid4(),
) : ModelElement {
    /** Label for field */
    fun label(long: Boolean = false) = when {
        long && description.isNotEmpty() -> description
        name.isNotEmpty() -> name
        else -> "$id"
    }

    /** Parois effectives : celles du fichier, ou celles déduites de [toric] pour un ancien modèle. */
    @Transient
    val effectiveWalls: FieldWalls
        get() = walls ?: if (toric) FieldWalls() else FieldWalls.impermeable

    /** Vrai dès qu'une paroi n'est pas simplement torique : seules ces simulations paient les bords. */
    @Transient
    val hasCustomWalls: Boolean get() = !effectiveWalls.isAllToric

    @Transient
    val deathProbability = if (halfLife > 0) 1f - 2f.pow(-1f / halfLife) else 0f

    @Transient
    val oppositeDirections = allowedDirection.map { it.opposite }
}

@Serializable
data class Entity(
    val id: Int = 0,
    override val name: String = "",
    val color: String = "red",
    val icon: String = "square-full",
    val invisible: Boolean = false,
    val size: Double = 1.0,
    override val description: String = "",
    val halfLife: Int = 0,
    /** Âge des agents de ce type au moment où ils apparaissent (propriété intégrée `age`). */
    val initialAge: Int = 0,
    /** Propriétés déclarées sur ce type, en plus de la propriété intégrée `age`. */
    val properties: List<AgentProperty> = emptyList(),
    val movementProbability: Double = 0.0,
    val allowedDirection: Set<Direction> = Direction.default,
    val fieldProductions: Map<Int, Float> = emptyMap(),
    val fieldInfluences: Map<Int, Float> = emptyMap(),
    val fieldPermeable: Map<Int, Float> = emptyMap(),
    /** Per-wall authorisation for agents of this entity to cross the grid walls
     *  (toric wrap-around). Default (all true) is toric everywhere. */
    val boundaryConditions: BoundaryConditions = BoundaryConditions(),
    @Transient override val uuid: Uuid = uuid4(),
) : ModelElement {

    @Transient
    val iconName = icon.replace("-", "").lowercase()

    /** Label for entity */
    fun label(long: Boolean = false) = when {
        long && description.isNotEmpty() -> description
        name.isNotEmpty() -> name
        else -> "$id"
    }

    /** La propriété intégrée `age`, telle que l'éditeur l'affiche avec les autres. */
    val ageProperty: AgentProperty
        get() = AgentProperty(name = AGE_PROPERTY, type = PropertyType.UINT, default = initialAge.toString())

    /** La propriété [name] (propriété intégrée `age` comprise), ou null si ce type ne l'a pas. */
    fun property(name: String): AgentProperty? =
        if (name == AGE_PROPERTY) ageProperty else properties.firstOrNull { it.name == name }

    /**
     * Les propriétés de ce type, dans l'ordre de déclaration, avec leur identifiant : `0` pour la
     * propriété intégrée `age`, `1` à `n` pour les propriétés déclarées. L'identifiant est stable
     * tant que l'ordre de déclaration ne change pas, et c'est lui qu'utilisent les actions
     * `copy(id, …)`.
     */
    val indexedProperties: List<Pair<Int, AgentProperty>>
        get() = listOf(0 to ageProperty) + properties.mapIndexed { index, property -> (index + 1) to property }

    /** Identifiant de la propriété [name] (-1 si ce type ne la déclare pas). */
    fun propertyId(name: String): Int = when (name) {
        AGE_PROPERTY -> 0
        else -> properties.indexOfFirst { it.name == name }.let { if (it < 0) -1 else it + 1 }
    }

    /** La propriété d'identifiant [id], ou null hors bornes. */
    fun propertyById(id: Int): AgentProperty? = indexedProperties.firstOrNull { it.first == id }?.second

    /** True if an agent of this Entity can move */
    @Transient
    val canMove = movementProbability > 0.0 && allowedDirection.isNotEmpty()

    @Transient
    val deathProbability = if (halfLife > 0) 1.0 - 2.0.pow(-1.0 / halfLife) else 0.0

    @Transient
    val iconString = solidIconNames[icon] ?: "\uf45c"

    fun updateFieldProduction(id: Int, value: Float): Entity {
        val newFields = fieldProductions.toMutableMap()
        newFields[id] = value
        return copy(fieldProductions = newFields)
    }

    fun updateFieldInfluence(id: Int, value: Float): Entity {
        val newFields = fieldInfluences.toMutableMap()
        newFields[id] = value
        return copy(fieldInfluences = newFields)
    }

    fun updateFieldPermeable(id: Int, value: Float): Entity {
        val newFields = fieldPermeable.toMutableMap()
        newFields[id] = value
        return copy(fieldPermeable = newFields)
    }

    /** Nom affiché du comportement de déplacement engendré par le proxy de mouvement. */
    fun movementBehaviourName(locale: Locale = Locales.default): String =
        "${proxyPrefix(locale)} ${label()} (A,$id)] ${locale.i18n("Movement")}"

    /** Nom affiché du comportement de demi-vie engendré par le proxy de demi-vie. */
    fun halfLifeBehaviourName(locale: Locale = Locales.default): String =
        "${proxyPrefix(locale)} ${label()} (A,$id)] ${locale.i18n("Half-life")}"

    /**
     * Comportement de déplacement : permutation de l'agent central avec une case vide voisine
     * dans une direction autorisée (réaction vide -> agent, ligne principale vide -> vide).
     */
    fun moveBehaviour(
        behaviourId: Int? = null, uuid: Uuid? = null, enabled: Boolean = true,
        locale: Locale = Locales.default,
    ): Behaviour? =
        if (movementProbability > 0.0) {
            val behaviour = Behaviour(
                name = movementBehaviourName(locale),
                probability = movementProbability,
                mainReactiveId = id,
                mainProductId = -1,
                sourceReactive = -1,
                reaction = listOf(Reaction(productId = id, sourceReactive = 0, allowedDirection = allowedDirection)),
                fieldInfluences = fieldInfluences,
                enabled = enabled,
                entityProxy = EntityProxyBehaviour(id, EntityProxyKind.MOVEMENT)
            )
            if (behaviourId != null || uuid != null) behaviour.copy(id = behaviourId ?: behaviour.id, uuid = uuid ?: behaviour.uuid)
            else behaviour
        } else null

    /** Comportement de demi-vie : mort du comportement principal (produit vide) à probabilité par pas. */
    fun halfLifeBehaviour(
        behaviourId: Int? = null, uuid: Uuid? = null, enabled: Boolean = true,
        locale: Locale = Locales.default,
    ): Behaviour? =
        if (halfLife > 0) {
            val behaviour = Behaviour(
                name = halfLifeBehaviourName(locale),
                probability = deathProbability,
                mainReactiveId = id,
                mainProductId = -1,
                sourceReactive = -1,
                enabled = enabled,
                entityProxy = EntityProxyBehaviour(id, EntityProxyKind.HALF_LIFE)
            )
            if (behaviourId != null || uuid != null) behaviour.copy(id = behaviourId ?: behaviour.id, uuid = uuid ?: behaviour.uuid)
            else behaviour
        } else null
}

/** Demi-vie entière équivalente à une probabilité de mort par pas (0 = pas de mort). */
fun halfLifeFromDeathProbability(probability: Double): Int {
    if (probability <= 0.0) return 0
    if (probability >= 1.0) return 1
    val raw = -1.0 / log2(1.0 - probability)
    return raw.roundToInt().coerceAtLeast(1)
}

/** Préfixe anglais des comportements et systèmes engendrés, retiré si le lien est coupé. */
const val ENTITY_PROXY_PREFIX = "[From"

/** Ancien préfixe conservé pour relire et migrer les fichiers existants. */
const val ENTITY_PROXY_LEGACY_PREFIX = "[From proxy"

/** Préfixe français des comportements et systèmes engendrés. */
const val ENTITY_PROXY_FRENCH_PREFIX = "[De"

/** Préfixe localisé des comportements et systèmes engendrés. */
fun proxyPrefix(locale: Locale): String =
    if (locale.name.lowercase().startsWith("fr")) ENTITY_PROXY_FRENCH_PREFIX else ENTITY_PROXY_PREFIX

/** Ancien suffixe (avant le passage au préfixe), retiré aussi pour un modèle déjà enregistré. */
const val ENTITY_PROXY_SUFFIX = " - from proxy"

private val ENTITY_PROXY_MARKERS = listOf(
    ENTITY_PROXY_LEGACY_PREFIX, ENTITY_PROXY_PREFIX, ENTITY_PROXY_FRENCH_PREFIX
)

/** Retire le préfixe (ou l'ancien suffixe) des comportements engendrés. */
fun String.withoutEntityProxyMarker(): String {
    val withoutSuffix = removeSuffix(ENTITY_PROXY_SUFFIX)
    val marker = ENTITY_PROXY_MARKERS.firstOrNull { withoutSuffix.startsWith(it) } ?: return withoutSuffix
    val close = withoutSuffix.indexOf("] ")
    return if (close >= 0) withoutSuffix.substring(close + 2) else withoutSuffix.removePrefix(marker).trimStart()
}

/** Retire le préfixe d'un système d'équation engendré par un champ. */
fun String.withoutFieldProxyMarker(): String {
    val marker = ENTITY_PROXY_MARKERS.firstOrNull { startsWith(it) } ?: return this
    val close = indexOf("] ")
    return if (close >= 0) substring(close + 2) else removePrefix(marker).trimStart()
}

/** Type de comportement engendré par un proxy d'agent (déplacement ou demi-vie). */
@Serializable
enum class EntityProxyKind {
    @SerialName("movement") MOVEMENT,
    @SerialName("half_life") HALF_LIFE,
}

/** Lien d'un comportement engendré vers le proxy de l'agent qui l'a produit. */
@Serializable
data class EntityProxyBehaviour(
    @SerialName("grainId") val entityId: Int,
    val kind: EntityProxyKind,
)

/**
 * Vrai quand [proposed] touche au comportement engendré autrement que par les paramètres
 * du proxy de l'agent : nom, description, activation, probabilité et, pour le déplacement,
 * directions autorisées et influences de champs restent liés au proxy ; tout le reste
 * (prédicats, formule, actions, réactions, produits, propriétés, parois) coupe le lien.
 */
fun Behaviour.editsOutsideEntityProxy(proposed: Behaviour): Boolean {
    val proxy = entityProxy ?: return false
    if (proposed.entityProxy != proxy) return true
    if (proposed.formula != formula || proposed.actions != actions ||
        proposed.agePredicate != agePredicate || proposed.agePredicates != agePredicates ||
        proposed.fieldPredicates != fieldPredicates || proposed.agentCountPredicates != agentCountPredicates ||
        proposed.mainReactiveId != mainReactiveId || proposed.mainProductId != mainProductId ||
        proposed.sourceReactive != sourceReactive || proposed.transfers != transfers ||
        proposed.boundaryConditions != boundaryConditions
    ) return true
    return when (proxy.kind) {
        EntityProxyKind.MOVEMENT -> {
            if (reaction.size != proposed.reaction.size) return true
            if (reaction.size != 1) return true
            val before = reaction[0]
            val after = proposed.reaction[0]
            before.reactiveId != after.reactiveId || before.productId != after.productId ||
                    before.sourceReactive != after.sourceReactive || before.transfers != after.transfers
        }
        EntityProxyKind.HALF_LIFE ->
            fieldInfluences != proposed.fieldInfluences || reaction != proposed.reaction
    }
}

/**
 * Reactive of a [Reaction] line that accepts **any occupied neighbour cell**, whatever its entity:
 * the product replaces that neighbour in place, exactly as a reactive naming a entity does.
 *
 * The value is -3 on purpose. Three id spaces coexist in this model and a new negative number
 * must not be readable as one of the existing ones:
 * - entity ids are >= 0;
 * - in a reaction line, -1 means an empty neighbour cell (and -1 as a product means "no product");
 * - in a count predicate, -1 means "all agents" ([COUNT_ALL_AGENTS]) and -2 means "empty cells"
 *   ([COUNT_EMPTY_CELLS]).
 * So -1 must not be reused (it already carries two different meanings, which is a pre-existing
 * ambiguity kept for the compatibility of the saved files), -2 belongs to the count predicates,
 * and -3 is used nowhere else. A test locks this choice.
 */
const val ANY_AGENT: Int = -3

@Serializable
data class Reaction(
    val reactiveId: Int = -1,
    val productId: Int = -1,
    val sourceReactive: Int = -1,
    val allowedDirection: Set<Direction> = Direction.default,
    /** Lignes « Propriétés » de ce produit (voir [PropertyTransfer]) ; remplace [sourceReactive]. */
    val transfers: List<PropertyTransfer> = emptyList()
)

/**
 * True when the neighbour cell holding agent [neighbourId] (-1 for an empty cell) satisfies this
 * reaction line: [ANY_AGENT] accepts any occupied cell, -1 matches an empty cell, and a entity id
 * matches that entity only.
 */
fun Reaction.acceptsNeighbour(neighbourId: Int): Boolean = when (reactiveId) {
    ANY_AGENT -> neighbourId >= 0
    else -> reactiveId == neighbourId
}


/**
 * Predicate on the number of neighbours.
 * Used to express conditions like "number of Agent_B > 3".
 * If [entityId] is negative, the predicate counts any neighbouring agent
 * (occupied neighbour cells, 8 directions) instead of a specific entity.
 */
@Serializable
data class AgentCountPredicate(
    @SerialName("grainId") @EncodeDefault(EncodeDefault.Mode.ALWAYS) val entityId: Int = -1,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val op: Operator = Operator.GreaterThanOrEquals,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val count: Int = 0
) {
    fun check(actualCount: Int): Boolean = when (op) {
        Operator.Equals -> actualCount == count
        Operator.NotEquals -> actualCount != count
        Operator.LessThan -> actualCount < count
        Operator.LessThanOrEquals -> actualCount <= count
        Operator.GreaterThan -> actualCount > count
        Operator.GreaterThanOrEquals -> actualCount >= count
    }
}

/**
 * Per-wall authorisation for an agent to cross that wall (toric wrap-around).
 *
 * Each flag authorises crossing the corresponding wall: [left] / [right] for
 * the vertical walls (left / right edges) and [top] / [bottom] for the
 * horizontal walls (top / bottom edges). Default (all true) is toric in all
 * directions.
 *
 * Example of an asymmetric boundary: `left = false` and `right = true` means
 * an agent at the left edge cannot wrap to the right edge when moving left,
 * but an agent at the right edge can wrap to the left edge when moving right.
 *
 * Serialization: when a entity is not toric (any wall closed) the whole
 * boundary-conditions object is written with ALL four walls explicit
 * ([EncodeDefault.Mode.ALWAYS]); when the entity is toric everywhere the
 * object is omitted entirely (default value).
 *
 * The same class is used by [Behaviour]: a behaviour carries the walls of its
 * own visible neighbourhood (see [Behaviour.boundaryConditions]).
 */
@Serializable
data class BoundaryConditions(
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val left: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val right: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val top: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val bottom: Boolean = true,
) {
    /**
     * True when the four walls are toric (the default): nothing is hidden from the
     * neighbour view, so the precomputed neighbour table can be used as is.
     */
    val isToric: Boolean get() = left && right && top && bottom

    /** Vrai quand la paroi [side] (0 gauche, 1 droite, 2 haut, 3 bas) laisse passer. */
    fun isOpen(side: Int): Boolean = when (side) {
        0 -> left
        1 -> right
        2 -> top
        else -> bottom
    }

    /** Même objet avec la paroi [side] (0 gauche, 1 droite, 2 haut, 3 bas) ouverte ou fermée. */
    fun withOpen(side: Int, open: Boolean): BoundaryConditions = when (side) {
        0 -> copy(left = open)
        1 -> copy(right = open)
        2 -> copy(top = open)
        else -> copy(bottom = open)
    }

    /**
     * True if a one-step move from [position] in [direction] crosses a CLOSED
     * (false) wall. A diagonal move at a corner may cross two walls: if any
     * of the crossed walls is closed, the move is considered crossed.
     */
    fun crossed(position: Position, direction: Direction, width: Int, height: Int): Boolean =
        (crossLeftWall(position, direction) && !left) ||
                (crossRightWall(position, direction, width) && !right) ||
                (crossTopWall(position, direction) && !top) ||
                (crossBottomWall(position, direction, height) && !bottom)
}

private fun crossLeftWall(position: Position, direction: Direction) =
    direction.deltaX < 0 && position.x == 0

private fun crossRightWall(position: Position, direction: Direction, width: Int) =
    direction.deltaX > 0 && position.x == width - 1

private fun crossTopWall(position: Position, direction: Direction) =
    direction.deltaY < 0 && position.y == 0

private fun crossBottomWall(position: Position, direction: Direction, height: Int) =
    direction.deltaY > 0 && position.y == height - 1

/**
 * Paroi traversée par un déplacement d'une case depuis [position], `-1` si le déplacement reste
 * dans la grille. Indices : 0 = gauche, 1 = droite, 2 = haut, 3 = bas — les mêmes que
 * [FieldWalls].
 */
fun wallCrossedBy(position: Position, direction: Direction, width: Int, height: Int): Int = when {
    crossLeftWall(position, direction) -> 0
    crossRightWall(position, direction, width) -> 1
    crossTopWall(position, direction) -> 2
    crossBottomWall(position, direction, height) -> 3
    else -> -1
}

/** True if a one-step move from [position] in [direction] would wrap around the grid (cross a border), regardless of authorisation. */
fun crossesBorder(position: Position, direction: Direction, width: Int, height: Int): Boolean =
    crossLeftWall(position, direction) ||
            crossRightWall(position, direction, width) ||
            crossTopWall(position, direction) ||
            crossBottomWall(position, direction, height)

@Serializable
data class Behaviour(
    override val name: String = "",
    override val description: String = "",
    val probability: Double = 1.0,
    val agePredicate: Predicate<Int> = Predicate(Operator.GreaterThanOrEquals, 0),
    /** Optional condition formula (e.g. "count(0)>=3 && count(0)<5"). Serialized as "formula". */
    val formula: String = "",
    /** Optional imperative actions executed when the behaviour is applied
     *  (e.g. "AddProduct(0, 1, 0), Remove(1, 0, 0), Move(0, 0, 0, 1, 0)"). */
    val actions: String = "",
    val fieldPredicates: List<Pair<Int, Predicate<Float>>> = emptyList(),
    val agentCountPredicates: List<AgentCountPredicate> = emptyList(),
    /**
     * Additional "simulation age" predicates, ANDed together with [agePredicate]
     * and with the other graphical predicates. The first line of the age
     * predicates entered in normal mode is stored here (the legacy single
     * [agePredicate] is kept for backward compatibility and is folded into this
     * list by the editor when the behaviour is opened).
     */
    val agePredicates: List<Predicate<Int>> = emptyList(),
    val mainReactiveId: Int = -1, val mainProductId: Int = -1, val sourceReactive: Int = -1,
    /** Lignes « Propriétés » du produit principal (voir [PropertyTransfer]) ; remplace [sourceReactive]. */
    val transfers: List<PropertyTransfer> = emptyList(),
    val fieldInfluences: Map<Int, Float> = emptyMap(),
    val reaction: List<Reaction> = emptyList(),
    /** Identifier of the behaviour, like those of the entities and the fields. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val id: Int = 0,
    /** False when the behaviour is deactivated: it is never applied. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val enabled: Boolean = true,
    /**
     * Walls of the neighbourhood this behaviour can see, with the same meaning and the same
     * JSON shape as [Entity.boundaryConditions]: all four true (the default, key omitted) is
     * toric everywhere, and a false wall makes the neighbours lying beyond it invisible.
     *
     * This is not the authorisation to move across a wall (that one belongs to the product
     * entity): it restricts the neighbour view used by the count predicates, the condition
     * formula, the reactions and the field influences of the behaviour.
     */
    val boundaryConditions: BoundaryConditions = BoundaryConditions(),
    /**
     * Lien vers le proxy d'agent qui a engendré ce comportement (déplacement ou demi-vie).
     * Absent pour un comportement ordinaire ; jamais écrit quand il n'y a pas de lien, les
     * anciens fichiers restent inchangés.
     */
    @SerialName("grainProxy") @EncodeDefault(EncodeDefault.Mode.NEVER) val entityProxy: EntityProxyBehaviour? = null,
    @Transient override val uuid: Uuid = uuid4(),
) : ModelElement {

    /**
     * True when at least one wall is closed, i.e. when the neighbour view must be filtered.
     * The all-toric default keeps the precomputed neighbour table untouched.
     */
    @Transient
    val hasClosedBoundary: Boolean = !boundaryConditions.isToric

    /** Parsed condition expression (cached) */
    @Transient
    var parsedCondition: com.centyllion.expression.Expression? = null
        private set

    @Transient
    val reactiveEntityIds = buildList {
        add(mainReactiveId)
        reaction.forEach { add(it.reactiveId) }
    }

    @Transient
    val productEntityIds = buildList {
        add(mainProductId)
        reaction.forEach { add(it.productId) }
    }

    @Transient
    val fieldInfluenced = fieldInfluences.any { it.value != 0f }

    /**
     * True when a [reaction] line accepts [ANY_AGENT] as its reactive.
     *
     * The reaction engine used to pair each reaction with a chosen neighbour by sorting both
     * lists on the entity id, which a wildcard breaks (a negative sentinel sorts outside the
     * entity id range and shifts every pair). Such a behaviour is paired by reaction index
     * instead; every other behaviour keeps the historical sorted pairing.
     */
    val hasAnyReactive: Boolean = reaction.any { it.reactiveId == ANY_AGENT }


    fun reactionIndex(reaction: Reaction) = this.reaction.identityFirstIndexOf(reaction)

    fun updateReaction(old: Reaction, new: Reaction): Behaviour {
        val index = reactionIndex(old)
        if (index < 0) return this

        val newBehaviours = reaction.toMutableList()
        newBehaviours[index] = new
        return copy(reaction = newBehaviours)
    }

    fun dropReaction(reaction: Reaction): Behaviour {
        val index = reactionIndex(reaction)
        if (index < 0) return this

        val newReactions = this.reaction.toMutableList()
        // removes the field
        newReactions.removeAt(index)

        return copy(reaction = newReactions)
    }

    fun fieldPredicateIndex(predicate: Pair<Int, Predicate<Float>>) = fieldPredicates.identityFirstIndexOf(predicate)

    fun updateFieldPredicate(old: Pair<Int, Predicate<Float>>, new: Pair<Int, Predicate<Float>>): Behaviour {
        val index = fieldPredicateIndex(old)
        if (index < 0) return this

        val newList = fieldPredicates.toMutableList()
        newList[index] = new
        return copy(fieldPredicates = newList)
    }

    fun dropFieldPredicate(predicate: Pair<Int, Predicate<Float>>): Behaviour {
        val index = fieldPredicateIndex(predicate)
        if (index < 0) return this

        val newList = fieldPredicates.toMutableList()
        // removes the field
        newList.removeAt(index)

        return copy(fieldPredicates = newList)
    }

    fun updateFieldInfluence(id: Int, value: Float): Behaviour {
        val newFields = fieldInfluences.toMutableMap()
        newFields[id] = value
        return copy(fieldInfluences = newFields)
    }

    fun agentCountPredicateIndex(predicate: AgentCountPredicate) =
        agentCountPredicates.identityFirstIndexOf(predicate)

    fun updateAgentCountPredicate(old: AgentCountPredicate, new: AgentCountPredicate): Behaviour {
        val index = agentCountPredicateIndex(old)
        if (index < 0) return this

        val newList = agentCountPredicates.toMutableList()
        newList[index] = new
        return copy(agentCountPredicates = newList)
    }

    fun dropAgentCountPredicate(predicate: AgentCountPredicate): Behaviour {
        val index = agentCountPredicateIndex(predicate)
        if (index < 0) return this

        val newList = agentCountPredicates.toMutableList()
        newList.removeAt(index)
        return copy(agentCountPredicates = newList)
    }

    /** True when [agePredicate] is the neutral default (`>= 0`, always true). */
    @Transient
    val hasDefaultAgePredicate: Boolean
        get() = agePredicate == Predicate(Operator.GreaterThanOrEquals, 0)

    fun agePredicateIndex(predicate: Predicate<Int>) = agePredicates.identityFirstIndexOf(predicate)

    fun updateAgePredicate(old: Predicate<Int>, new: Predicate<Int>): Behaviour {
        val index = agePredicateIndex(old)
        if (index < 0) return this

        val newList = agePredicates.toMutableList()
        newList[index] = new
        return copy(agePredicates = newList)
    }

    fun dropAgePredicate(predicate: Predicate<Int>): Behaviour {
        val index = agePredicateIndex(predicate)
        if (index < 0) return this

        val newList = agePredicates.toMutableList()
        newList.removeAt(index)
        return copy(agePredicates = newList)
    }

    /**
     * Folds the legacy single [agePredicate] into [agePredicates] as its first
     * line, leaving the neutral default behind. Used by the behaviour editor so
     * that every "simulation age" line is stored and edited the same way.
     * Idempotent.
     */
    fun migrateLegacyAgePredicate(): Behaviour = if (hasDefaultAgePredicate) this else copy(
        agePredicate = Predicate(Operator.GreaterThanOrEquals, 0),
        agePredicates = listOf(agePredicate) + agePredicates
    )

    /**
     * Is behavior applicable for given [entity], [age] and [neighbours] ?
     *
     * [simulator] provides the grid state so the condition formula can use
     * `field(id)`, `field(id, dx, dy)` and `agent(x, y)` at any position, in
     * addition to `count(entityId)`, `age(n)`, `step` (the current simulation
     * step) and `x`/`y`/`z` (the [position] of the cell).
     */
    /**
     * True when this behaviour may apply to the cell described by [c].
     *
     * [c] is filled once per cell per step and reused by every candidate behaviour of that
     * cell: no neighbour list, no per-behaviour map and no evaluator allocation.
     */
    fun applicable(c: CellContext): Boolean {
        val entity = c.entity
        val age = c.age
        // checks main reactive and age
        // mainReactiveId == -1 means the cell must be empty (None -> something)
        if (mainReactiveId == -1) {
            if (entity != null) return false
        } else if (mainReactiveId == ANY_AGENT) {
            // « Any » : tout agent, quel que soit son type — mais pas une case vide
            if (entity == null) return false
        } else {
            if (entity == null || mainReactiveId != entity.id) return false
        }
        if (!agePredicate.check(age)) return false
        // additional "simulation age" predicates: all of them must hold (AND)
        for (p in agePredicates) {
            if (!p.check(age)) return false
        }
        // checks field predicate
        for (p in fieldPredicates) {
            val value = c.fieldValue(p.first).flatten(minFieldLevel)
            if (!p.second.check(value)) return false
        }
        // A behaviour whose boundary has a closed wall does not see the neighbours beyond that
        // wall: they are neither counted nor read. The all-toric default (hidden == 0) keeps the
        // counts that were computed once for the cell, so the usual path is unchanged.
        val ownWalls = c.simulator.boundaryOf(this)
        val hidden = if (!ownWalls.isToric) c.hideNeighboursBehind(ownWalls) else 0
        // checks agent count predicates (counts are computed once per cell)
        for (p in agentCountPredicates) {
            val actualCount = when {
                // counting empty cells, then every agent, then one entity type
                p.entityId == COUNT_EMPTY_CELLS -> if (hidden > 0) c.visibleEmptyCount else c.emptyCount
                p.entityId == COUNT_ALL_AGENTS -> if (hidden > 0) c.visibleOccupiedCount else c.occupiedCount
                else -> (if (hidden > 0) c.visibleCounts else c.counts)[p.entityId] ?: 0
            }
            if (!p.check(actualCount)) return false
        }
        // checks condition formula if present
        if (formula.isNotBlank()) {
            val program = c.conditionProgram
            val numeric = c.numericContext
            if (program != null && numeric != null) {
                try {
                    val simulation = c.simulator.simulation
                    numeric.cellIndex = simulation.toIndex(c.x, c.y, c.z)
                    numeric.x = c.x.toFloat()
                    numeric.y = c.y.toFloat()
                    numeric.z = c.z.toFloat()
                    numeric.step = c.step.toFloat()
                    numeric.current = 0f
                    if (program.evaluate(numeric) == 0f) return false
                } catch (_: Exception) {
                    return false
                }
            } else {
                try {
                    val evaluator = c.evaluator
                    evaluator.agentCounts = if (hidden > 0) c.visibleCounts else c.counts
                    evaluator.emptyCount = if (hidden > 0) c.visibleEmptyCount else c.emptyCount
                    evaluator.step = c.step.v
                    // ages for age(n), 1-based "reactive" numbering (same as the
                    // age-inheritance column): [0] main agent (0 for generation
                    // behaviours), [1..] one entry per reaction. When a reaction
                    // has several matching neighbours, the first one in direction
                    // order is used (the actual one is chosen later, by random or
                    // field influence); no match (or out of range) -> 0.
                    val agesList = c.agesBuffer
                    agesList.clear()
                    agesList.add(if (entity != null) age else 0)
                    for (r in reaction) {
                        var found = 0
                        for (k in c.neighbourIds.indices) {
                            if (hidden > 0 && c.hiddenDirections[k]) continue
                            if (r.acceptsNeighbour(c.neighbourIds[k]) &&
                                r.allowedDirection.contains(CellContext.DIRECTIONS[k])
                            ) {
                                found = c.neighbourAges[k]
                                break
                            }
                        }
                        agesList.add(found)
                    }
                    evaluator.ages = agesList
                    // les deux arguments de get(…, reactive(n)) dans une condition : les cases des
                    // réactifs, choisies comme les âges ci-dessus (première voisine correspondante)
                    if (formula.contains("reactive(")) {
                        if (c.reactiveCellsForCondition.size != reaction.size + 1) {
                            c.reactiveCellsForCondition = IntArray(reaction.size + 1)
                        }
                        c.reactiveCellsForCondition[0] = c.simulator.simulation.toIndex(c.x, c.y)
                        for ((index, r) in reaction.withIndex()) {
                            var found = -1
                            for (k in c.neighbourIds.indices) {
                                if (hidden > 0 && c.hiddenDirections[k]) continue
                                if (r.acceptsNeighbour(c.neighbourIds[k]) &&
                                    r.allowedDirection.contains(CellContext.DIRECTIONS[k])
                                ) {
                                    found = c.neighbourIndices[k]
                                    break
                                }
                            }
                            c.reactiveCellsForCondition[index + 1] = found
                        }
                        evaluator.reactiveCells = c.reactiveCellsForCondition
                    }
                    // voisinage pour age(dx, dy) : rempli une fois par case dans processCell, et
                    // seulement si une formule du modèle lit cette vue
                    if (c.spatialAgesFilled) {
                        evaluator.neighbourAges = c.spatialAges
                        evaluator.spatialAgesAllowed = true
                    }
                    evaluator.x = c.x.v
                    evaluator.y = c.y.v
                    evaluator.z = c.z.v
                    val expr: com.centyllion.expression.Expression =
                        parsedCondition ?: formula.parseExpression()
                    parsedCondition = expr
                    val result = try {
                        evaluator.evaluate(expr)
                    } finally {
                        evaluator.spatialAgesAllowed = false
                    }
                    if (!result.boolean) return false
                } catch (_: Exception) {
                    return false
                }
            }
        }
        // checks reactions
        // a reaction with reactiveId == -1 places the product agent into an
        // EMPTY neighbour cell: when that cell lies across a wall, the move is
        // only allowed if the product entity authorises crossing that wall
        // (missing product entity -> no restriction). Reactions whose reactive is
        // a entity id, or ANY_AGENT, transform an agent in place: never restricted.
        // In both cases a neighbour hidden by a closed wall of this behaviour is
        // invisible: it can be neither a reactive nor the target of a product.
        for (r in reaction) {
            val bc = if (r.reactiveId == -1) c.simulator.model.entityForId(r.productId)?.let { c.simulator.boundaryOf(it) } else null
            if (r.allowedDirection.none { d ->
                    val k = CellContext.DIRECTIONS.indexOf(d)
                    k >= 0 && r.acceptsNeighbour(c.neighbourIds[k]) &&
                            (hidden == 0 || !c.hiddenDirections[k]) &&
                            (bc == null || !bc.crossed(c.cellPosition(), d, c.simulator.simulation.width, c.simulator.simulation.height))
                }) return false
        }
        return true
    }

    fun usedEntities(model: EntityModel) =
        (reaction.flatMap { listOf(it.reactiveId, it.productId) } + mainReactiveId + mainProductId +
                agentCountPredicates.map { it.entityId })
            .filter { it >= 0 }.mapNotNull { model.entityForId(it) }.toSet()

}

/**
 * A block of execution: an ordered group of [Behaviour]s evaluated together during a
 * simulation step.
 *
 * A model owns a list of blocks; during a step they are considered in list order (the
 * first block of the tree first). A block is only executed when it is [enabled], its
 * [probability] won the draw of the step, and its predicate holds for the step (same
 * answer for every cell of the grid). Inside a block, behaviours have no priority among
 * themselves, as in NetBioDyn Forever.
 *
 * Transitional note: [behaviours] is the reference list of the model for now; each block
 * mirrors the behaviours it owns. Execution is unchanged until blocks are actually
 * executed one after the other.
 */
@Serializable
data class ExecutionBlock(
    val name: String = "",
    val description: String = "",
    /** Unchecked: the block is never executed (same as a probability of 0). */
    val enabled: Boolean = true,
    /** Probability (0..1) that the block is executed on a given step: 0 never, 1 always. */
    val probability: Double = 1.0,
    /** Expert-mode predicate: raw formula, empty when unused. */
    val formula: String = "",
    /** Normal-mode predicate: age predicates, ANDed together. */
    val agePredicates: List<Predicate<Int>> = emptyList(),
    val agentCountPredicates: List<AgentCountPredicate> = emptyList(),
    val fieldPredicates: List<Pair<Int, Predicate<Float>>> = emptyList(),
    /** 0..n behaviours, executed without any priority among themselves. */
    val behaviours: List<Behaviour> = emptyList(),
) {
    /** True when the block may be executed at all (enabled and probability above 0). */
    val executable: Boolean get() = enabled && probability > 0.0

    /**
     * True when this block carries no information of its own: unnamed, enabled, probability
     * 1 and no predicate. Such a block, when it holds every behaviour of the model, is the
     * implicit block of a file written before execution blocks existed, so it does not need
     * to appear in the saved file (see [EntityModel.forSerialization]).
     */
    val isTrivial: Boolean
        get() = name.isBlank() && description.isBlank() && enabled && probability == 1.0 &&
                formula.isBlank() && agePredicates.isEmpty() && agentCountPredicates.isEmpty() &&
                fieldPredicates.isEmpty()
}

@Serializable
data class Position(
    val x: Int, val y: Int, val z: Int = 0
) {
    fun move(direction: Direction, step: Int = 1) = when (direction) {
        Direction.Left -> copy(x = x + step)
        Direction.Right -> copy(x = x - step)
        Direction.Up -> copy(y = y - step)
        Direction.Down -> copy(y = y + step)
        Direction.LeftUp -> copy(x = x + step, y = y - step)
        Direction.RightUp -> copy(x = x - step, y = y - step)
        Direction.LeftDown -> copy(x = x + step, y = y + step)
        Direction.RightDown -> copy(x = x - step, y = y + step)
    }
}

/**
 * Simulation modifier: a condition and a list of meta-actions, evaluated **once per step**,
 * outside any cell. It is the only place where the meta-actions (spawning, erasing zones,
 * pausing, activating behaviours) may be used.
 */
@Serializable
data class SimulationModifier(
    override val name: String = "",
    override val description: String = "",
    /** Condition formula, without any current cell: step, agent(x, y), ageAt(x, y), count(id, x, y), field(id, x, y). */
    val formula: String = "",
    /** Meta-actions executed once per step when the condition holds. */
    val actions: String = "",
    /** Probability that the modifier runs, drawn once per step (1.0 = always). */
    val probability: Double = 1.0,
    /** False when the modifier is deactivated: its radio is off and it never runs. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val enabled: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val id: Int = 0,
    @Transient override val uuid: Uuid = uuid4(),
) : ModelElement

@Serializable
data class EntityModel(
    override val name: String = "",
    override val description: String = "",
    /** Update plan for simulations using this model: "Parallel" (default) or "Sequential".
     *  Serialized only when it differs from the default. */
    val updatePlan: String = "Parallel",
    @SerialName("grains") val entities: List<Entity> = emptyList(),
    val behaviours: List<Behaviour> = emptyList(),
    /** Execution blocks, in execution order. Absent in files written before blocks existed. */
    val executionBlocks: List<ExecutionBlock> = emptyList(),
    val fields: List<Field> = emptyList(),
    /** Simulation modifiers, applied once per step outside any cell. */
    val modifiers: List<SimulationModifier> = emptyList(),
    /**
     * Mesures — capteurs et propriétés de mesure. Absent des fichiers écrits avant les mesures :
     * un modèle sans `measures` se charge exactement comme avant.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val measures: List<Measure> = emptyList(),
    /**
     * Géométries — boundaries et conditions aux limites intérieures. Absent des fichiers écrits
     * avant les géométries : un modèle sans `geometries` se charge exactement comme avant.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val geometries: List<Geometry> = emptyList(),
    /**
     * Exports de données personnalisés. Absent des fichiers écrits avant les exports : un modèle
     * sans `exports` se charge exactement comme avant.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val exports: List<Export> = emptyList(),
    /**
     * Variables globales typées du modèle, accessibles par `get(P, "nom")` et modifiables par
     * `set(P, "nom", valeur)`. Absent des fichiers qui n'en déclarent pas.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val variables: List<GlobalVariable> = emptyList(),
    /**
     * Systemes d'equations (EDO/EDP/noyaux) : absents des fichiers qui n'en declarent pas, un
     * modele sans systeme se charge exactement comme avant.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val equationSystems: List<EquationSystem> = emptyList(),
    /**
     * Source `.ni` associée au modèle : présente après un retour de NISMA, absente sinon.
     * Sert de point de départ quand on rouvre l'éditeur NISMA.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val nismaSource: String? = null,
    /**
     * Vrai quand le modèle a été modifié dans NetBioDyn après sa dernière compilation NISMA.
     * Le retour vers NISMA avertit alors que la source ne reflète plus le modèle courant.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val nismaOutdated: Boolean = false,
    @Transient override val uuid: Uuid = uuid4(),
) : ModelElement {

    /** True when the update plan is "Sequential". */
    val isSequentialUpdate: Boolean get() = updatePlan == SEQUENTIAL_UPDATE_PLAN

    /**
     * Returns a copy whose [executionBlocks] are populated, without changing anything else.
     *
     * Files written before execution blocks existed carry no `executionBlocks` key: every
     * behaviour then becomes the content of a single block (enabled, probability 1), which
     * reproduces exactly the previous behaviour because the simulator still reads
     * [behaviours]. A model without any behaviour still gets one empty block, which is the
     * state of a freshly created model. Idempotent: calling it twice changes nothing.
     */
    fun migrated(locale: Locale = Locales.default): EntityModel {
        val renamed = behaviours.map { behaviour ->
            val proxy = behaviour.entityProxy ?: return@map behaviour
            val entity = entities.firstOrNull { it.id == proxy.entityId } ?: return@map behaviour
            val oldMarker = behaviour.name.startsWith(ENTITY_PROXY_LEGACY_PREFIX) ||
                behaviour.name.startsWith(ENTITY_PROXY_PREFIX) ||
                behaviour.name.startsWith(ENTITY_PROXY_FRENCH_PREFIX)
            if (!oldMarker) return@map behaviour
            val desired = when (proxy.kind) {
                EntityProxyKind.MOVEMENT -> entity.movementBehaviourName(locale)
                EntityProxyKind.HALF_LIFE -> entity.halfLifeBehaviourName(locale)
            }
            if (desired == behaviour.name) behaviour else behaviour.copy(name = desired)
        }
        val withNames = if (renamed == behaviours) this else copy(behaviours = renamed)
        val generated = withNames.withGeneratedBehaviours(locale).finalizeGeneratedBehaviours()
        val withBlocks = if (generated.executionBlocks.any { it.behaviours.isNotEmpty() }) generated
        else when {
            generated.behaviours.isNotEmpty() -> generated.copy(executionBlocks = listOf(ExecutionBlock(behaviours = generated.behaviours)))
            generated.executionBlocks.isEmpty() -> generated.copy(executionBlocks = listOf(ExecutionBlock()))
            else -> generated
        }
        // géométries : l'ancienne liste de boundaries se replie en un masque et une table de cibles
        val withFieldFormulas = withBlocks.migratedFieldFormulas()
        val renamedSystems = withFieldFormulas.equationSystems.map { system ->
            val proxy = system.fieldProxy ?: return@map system
            val field = withFieldFormulas.fields.firstOrNull { it.id == proxy.fieldId } ?: return@map system
            val desired = withFieldFormulas.fieldProxySystemName(field, locale)
            if (system.name == desired) system else system.copy(name = desired)
        }
        val withSystems = if (renamedSystems == withFieldFormulas.equationSystems) withFieldFormulas
        else withFieldFormulas.copy(equationSystems = renamedSystems)
        val migratedGeometries = withSystems.geometries.map { it.migrated() }
        val withGeometries = if (migratedGeometries == withSystems.geometries) withSystems
        else withSystems.copy(geometries = migratedGeometries)
        val migratedExports = withGeometries.exports.map { export ->
            val columns = export.columns.map { column ->
                if (column.source == ExportSource.FORMULA) column.copy(formula = migrateLegacyExportFormula(column.formula))
                else column
            }
            val predicate = migrateLegacyExportFormula(export.predicate)
            if (columns == export.columns && predicate == export.predicate) export
            else export.copy(columns = columns, predicate = predicate)
        }
        return if (migratedExports == withGeometries.exports) withGeometries
        else withGeometries.copy(exports = migratedExports)
    }

    /**
     * Déplace les formules de champ historiques dans des systèmes « Champ » (kind `formula`) et
     * vide le champ. Un champ déjà piloté par un système actif perd sa formule ignorée. La formule
     * d'origine était appliquée après diffusion/production/demi-vie et remplaçait la valeur : sa
     * traduction en taux est `(formule) - current`, avec dt = 1, pour retrouver exactement la
     * valeur d'origine au pas suivant. Migration idempotente.
     */
    private fun migratedFieldFormulas(): EntityModel {
        if (fields.none { it.formula.isNotBlank() }) return this
        val owned = equationSystems
            .filter { it.enabled && it.kind in setOf(SYSTEM_KIND_FIELD, SYSTEM_KIND_FORMULA, SYSTEM_KIND_KERNEL) }
            .flatMap { it.targetFieldIds(this) }
            .toSet()
        val existingNames = equationSystems.map { it.name }.toMutableSet()
        var nextId = (equationSystems.maxOfOrNull { it.id } ?: -1) + 1
        val created = mutableListOf<EquationSystem>()
        fields.forEach { field ->
            val formula = field.formula.trim()
            if (formula.isEmpty() || formula == "current") return@forEach
            if (field.id in owned || field.name.isBlank()) return@forEach
            val base = "Champ ${field.name}"
            var name = base
            var suffix = 2
            while (!existingNames.add(name)) {
                name = "$base $suffix"
                suffix++
            }
            created.add(
                EquationSystem(
                    id = nextId++,
                    name = name,
                    kind = SYSTEM_KIND_FORMULA,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(field.id)),
                    equations = listOf(SystemEquation(state = field.name, rate = "($formula) - current")),
                    dt = 1.0,
                )
            )
        }
        return copy(
            fields = fields.map { if (it.formula.isNotEmpty()) it.copy(formula = "") else it },
            equationSystems = equationSystems + created
        )
    }

    /** Prochain identifiant de comportement libre. */
    private fun nextBehaviourId(list: List<Behaviour> = behaviours): Int =
        (list.maxOfOrNull { it.id } ?: -1) + 1

    /** Comportement engendré par le proxy [kind] de l'agent [entityId], ou null. */
    fun generatedBehaviourFor(entityId: Int, kind: EntityProxyKind): Behaviour? =
        behaviours.firstOrNull {
            it.entityProxy?.entityId == entityId && it.entityProxy.kind == kind
        }

    /**
     * Réconcilie les comportements de premier niveau et les blocs d'exécution après une
     * modification : les ajoutés entrent dans le premier bloc, les supprimés quittent tous les
     * blocs, les modifiés y sont remplacés par leur nouvelle instance.
     */
    private fun withBehaviourBlocks(
        newBehaviours: List<Behaviour>,
        added: List<Behaviour> = emptyList(),
        removed: Set<Uuid> = emptySet(),
        updated: Map<Uuid, Behaviour> = emptyMap()
    ): EntityModel {
        if (executionBlocks.isEmpty()) return copy(behaviours = newBehaviours)
        var first = true
        val blocks = executionBlocks.map { block ->
            val filtered = if (removed.isEmpty()) block.behaviours
            else block.behaviours.filterNot { it.uuid in removed }
            val mapped = if (updated.isEmpty()) filtered
            else filtered.map { updated[it.uuid] ?: it }
            val withAdded = if (first && added.isNotEmpty()) {
                val present = mapped.mapTo(HashSet()) { it.uuid }
                mapped + added.filter { it.uuid !in present }
            } else mapped
            first = false
            if (withAdded == block.behaviours) block else block.copy(behaviours = withAdded)
        }
        return copy(behaviours = newBehaviours, executionBlocks = blocks)
    }

    /**
     * Recrée les comportements engendrés manquants pour les proxies non nuls. Ne touche pas
     * aux comportements existants : une édition en cours (probabilité mise à 0, par exemple)
     * garde sa ligne jusqu'à la fermeture de l'éditeur. Les nouveaux comportements sont
     * instanciés dans le premier bloc d'exécution.
     */
    fun withGeneratedBehaviours(locale: Locale = Locales.default): EntityModel {
        val newBehaviours = behaviours.toMutableList()
        val added = mutableListOf<Behaviour>()
        for (entity in entities) {
            for (kind in EntityProxyKind.entries) {
                val exists = newBehaviours.any {
                    it.entityProxy?.entityId == entity.id && it.entityProxy.kind == kind
                }
                if (exists) continue
                val created = when (kind) {
                    EntityProxyKind.MOVEMENT -> entity.moveBehaviour(nextBehaviourId(newBehaviours), locale = locale)
                    EntityProxyKind.HALF_LIFE -> entity.halfLifeBehaviour(nextBehaviourId(newBehaviours), locale = locale)
                } ?: continue
                newBehaviours.add(created)
                added.add(created)
            }
        }
        var result = if (added.isEmpty()) this
        else withBehaviourBlocks(newBehaviours, added = added)
        if (result.executionBlocks.isNotEmpty()) {
            val inBlocks = result.executionBlocks.flatMap { it.behaviours }.mapTo(HashSet()) { it.uuid }
            val missing = result.behaviours.filter { it.entityProxy != null && it.uuid !in inBlocks }
            if (missing.isNotEmpty()) {
                val blocks = result.executionBlocks.toMutableList()
                blocks[0] = blocks[0].copy(behaviours = blocks[0].behaviours + missing)
                result = result.copy(executionBlocks = blocks)
            }
        }
        return result
    }

    /** Recopie les paramètres du proxy de l'agent dans un comportement engendré existant. */
    private fun Behaviour.updatedFromEntity(
        entity: Entity, kind: EntityProxyKind, previousEntity: Entity?, locale: Locale
    ): Behaviour {
        val rename = previousEntity == null || previousEntity.label() != entity.label()
        return when (kind) {
            EntityProxyKind.MOVEMENT -> copy(
                name = if (rename) entity.movementBehaviourName(locale) else name,
                probability = entity.movementProbability,
                mainReactiveId = entity.id,
                mainProductId = -1,
                sourceReactive = -1,
                reaction = listOf(Reaction(productId = entity.id, sourceReactive = 0, allowedDirection = entity.allowedDirection)),
                fieldInfluences = entity.fieldInfluences,
                entityProxy = EntityProxyBehaviour(entity.id, kind)
            )
            EntityProxyKind.HALF_LIFE -> copy(
                name = if (rename) entity.halfLifeBehaviourName(locale) else name,
                probability = entity.deathProbability,
                mainReactiveId = entity.id,
                mainProductId = -1,
                sourceReactive = -1,
                reaction = emptyList(),
                entityProxy = EntityProxyBehaviour(entity.id, kind)
            )
        }
    }

    /**
     * Supprime les comportements engendrés devenus invalides : probabilité 0 dans l'éditeur de
     * comportement (après sa fermeture), proxy remis à zéro, ou agent disparu. Appelée quand
     * l'utilisateur quitte l'édition d'un comportement et à l'ouverture d'un modèle ; pas à
     * chaque frappe, pour ne pas supprimer la ligne pendant qu'on tape 0.
     */
    fun finalizeGeneratedBehaviours(): EntityModel {
        if (behaviours.none { it.entityProxy != null }) return this
        val newEntities = entities.toMutableList()
        val kept = mutableListOf<Behaviour>()
        val removed = mutableSetOf<Uuid>()
        for (behaviour in behaviours) {
            val proxy = behaviour.entityProxy
            if (proxy == null) {
                kept.add(behaviour)
                continue
            }
            val index = newEntities.indexOfFirst { it.id == proxy.entityId }
            val entity = if (index >= 0) newEntities[index] else null
            val invalid = entity == null || when (proxy.kind) {
                EntityProxyKind.MOVEMENT -> entity.movementProbability <= 0.0 || behaviour.probability <= 0.0
                EntityProxyKind.HALF_LIFE -> entity.halfLife <= 0 || behaviour.probability <= 0.0
            }
            if (!invalid) {
                kept.add(behaviour)
                continue
            }
            removed += behaviour.uuid
            if (entity != null) {
                val cleared = when (proxy.kind) {
                    EntityProxyKind.MOVEMENT -> if (entity.movementProbability <= 0.0) entity else entity.copy(movementProbability = 0.0)
                    EntityProxyKind.HALF_LIFE -> if (entity.halfLife <= 0) entity else entity.copy(halfLife = 0)
                }
                if (cleared != entity) newEntities[index] = cleared
            }
        }
        if (removed.isEmpty() && newEntities == entities) return this
        return withBehaviourBlocks(kept, removed = removed).copy(entities = newEntities)
    }

    /**
     * Détache un comportement engendré de son proxy : le comportement devient ordinaire
     * (sans [entityProxy]) et le proxy correspondant de l'agent est remis à zéro. La mise à
     * jour du comportement (les champs modifiés par l'utilisateur) est atomique avec la
     * rupture du lien ; les blocs d'exécution suivent le comportement.
     */
    fun detachEntityProxy(old: Behaviour, edited: Behaviour = old): EntityModel {
        val current = behaviours.firstOrNull { it.uuid == old.uuid } ?: return this
        val proxy = current.entityProxy ?: return updateBehaviour(current, edited)
        val detached = edited.copy(
            entityProxy = null, id = current.id, name = edited.name.withoutEntityProxyMarker()
        )
        val updated = updateBehaviour(current, detached)
        val cleared = updated.entities.map { entity ->
            if (entity.id != proxy.entityId) entity
            else when (proxy.kind) {
                EntityProxyKind.MOVEMENT ->
                    if (entity.movementProbability == 0.0) entity else entity.copy(movementProbability = 0.0)
                EntityProxyKind.HALF_LIFE ->
                    if (entity.halfLife == 0) entity else entity.copy(halfLife = 0)
            }
        }
        return updated.copy(entities = cleared)
    }

    /**
     * True when [executionBlocks] is exactly the implicit block: one single block, without
     * parameter of its own, holding every behaviour of the model in the reference order.
     * Such a model is indistinguishable from a file written before blocks existed.
     */
    val hasImplicitBlock: Boolean
        get() = executionBlocks.size == 1 &&
                executionBlocks[0].isTrivial &&
                executionBlocks[0].behaviours.map { it.uuid } == behaviours.map { it.uuid }

    /**
     * Copy to encode: an implicit block is left out of the file, so that a project with a
     * single always-executed block keeps the exact structure of the files written before
     * execution blocks, and stays readable by the previous readers. Loading it back
     * re-creates the same block through [migrated], so the round trip is stable.
     */
    fun forSerialization(): EntityModel =
        if (hasImplicitBlock) copy(executionBlocks = emptyList()) else this

    val label: String
        get() = when {
            name.isNotBlank() -> name
            description.isNotBlank() -> description
            else -> ""
        }

    fun findElement(uuid: Uuid): ModelElement? =
        if (uuid == this.uuid) this
        else entities.find { it.uuid == uuid }
            ?: behaviours.find { it.uuid == uuid }
            ?: fields.find { it.uuid == uuid }
            ?: measures.find { it.uuid == uuid }
            ?: geometries.find { it.uuid == uuid }
            ?: exports.find { it.uuid == uuid }

    fun entityForId(id: Int) = entities.find { it.id == id }

    fun fieldForId(id: Int) = fields.find { it.id == id }

    fun availableEntityName(prefix: String = "Agent"): String = availableName(entities.map(Entity::name), prefix)

    fun availableEntityId(): Int = availableId(entities.map(Entity::id))

    fun availableColor() = availableColor(
        entities.map(Entity::color) + fields.map(Field::color)
    )

    fun entityIndex(entity: Entity) = entities.identityFirstIndexOf(entity)

    fun newEntity(prefix: String = "Agent") =
        Entity(id = availableEntityId(), name = availableEntityName(prefix), color = availableColor())

    fun updateEntity(old: Entity, new: Entity, locale: Locale = Locales.default): EntityModel {
        val entityIndex = entityIndex(old)
        if (entityIndex < 0) return this

        val newEntities = entities.toMutableList()
        newEntities[entityIndex] = new
        val newBehaviours = behaviours.toMutableList()
        val added = mutableListOf<Behaviour>()
        val removed = mutableSetOf<Uuid>()
        val updated = mutableMapOf<Uuid, Behaviour>()
        for (kind in EntityProxyKind.entries) {
            val indices = newBehaviours.indices.filter {
                val proxy = newBehaviours[it].entityProxy
                proxy != null && (proxy.entityId == old.id || proxy.entityId == new.id) && proxy.kind == kind
            }
            val desired = when (kind) {
                EntityProxyKind.MOVEMENT -> new.movementProbability > 0.0
                EntityProxyKind.HALF_LIFE -> new.halfLife > 0
            }
            if (!desired) {
                indices.sortedDescending().forEach {
                    removed += newBehaviours[it].uuid
                    newBehaviours.removeAt(it)
                }
            } else if (indices.isEmpty()) {
                val created = when (kind) {
                    EntityProxyKind.MOVEMENT -> new.moveBehaviour(nextBehaviourId(newBehaviours), locale = locale)
                    EntityProxyKind.HALF_LIFE -> new.halfLifeBehaviour(nextBehaviourId(newBehaviours), locale = locale)
                }
                if (created != null) {
                    newBehaviours.add(created)
                    added.add(created)
                }
            } else {
                val first = indices.first()
                val replacement = newBehaviours[first].updatedFromEntity(new, kind, old, locale)
                updated[replacement.uuid] = replacement
                newBehaviours[first] = replacement
                indices.drop(1).sortedDescending().forEach {
                    removed += newBehaviours[it].uuid
                    newBehaviours.removeAt(it)
                }
            }
        }
        return withBehaviourBlocks(newBehaviours, added = added, removed = removed, updated = updated)
            .copy(entities = newEntities)
    }

    fun dropEntity(entity: Entity): EntityModel {
        val index = entityIndex(entity)
        if (index < 0) return this

        val newEntities = entities.toMutableList()
        // removes the entity
        newEntities.removeAt(index)

        // clears reference to this entity in behaviours; les comportements engendrés par ce entity disparaissent
        val removed = behaviours.filter { it.entityProxy?.entityId == entity.id }.mapTo(HashSet()) { it.uuid }
        val newBehaviours = behaviours.filter { it.entityProxy?.entityId != entity.id }.map { behaviour ->
            val new = behaviour.copy(
                mainReactiveId = if (entity.id == behaviour.mainReactiveId) -1 else behaviour.mainReactiveId,
                mainProductId = if (entity.id == behaviour.mainProductId) -1 else behaviour.mainProductId,
                reaction = behaviour.reaction.map {
                    val newReaction = it.copy(
                        reactiveId = if (entity.id == it.reactiveId) -1 else it.reactiveId,
                        productId = if (entity.id == it.productId) -1 else it.productId
                    )
                    if (newReaction == it) it else newReaction
                },
                agentCountPredicates = behaviour.agentCountPredicates.map {
                    if (it.entityId == entity.id) it.copy(entityId = -1) else it
                }
            )
            if (new == behaviour) behaviour else new
        }

        return withBehaviourBlocks(newBehaviours, removed = removed).copy(entities = newEntities)
    }

    fun availableFieldId(): Int = availableId(fields.map(Field::id))

    fun availableFieldName(prefix: String = "Field"): String =
        availableName(fields.map(Field::name), prefix)

    fun newField(prefix: String = "Field") =
        Field(
            id = availableFieldId(), name = availableFieldName(prefix), color = availableColor(),
            speed = 0f, halfLife = 0, range = FieldRange.SYMMETRIC,
        )

    fun fieldIndex(field: Field) = fields.identityFirstIndexOf(field)

    fun updateField(old: Field, new: Field, locale: Locale = Locales.default): EntityModel {
        val index = fieldIndex(old)
        if (index < 0) return this
        val newFields = fields.toMutableList()
        newFields[index] = new
        var result = copy(fields = newFields)
        val existing = equationSystems.firstOrNull { it.fieldProxy?.fieldId == old.id || it.fieldProxy?.fieldId == new.id }
        val changedPhysics = old.speed != new.speed || old.halfLife != new.halfLife
        val active = new.speed > 0f || new.halfLife > 0
        val standard = active && isStandardForFieldProxy(new)
        if (existing != null || (changedPhysics && active && isStandardForFieldProxy(new))) {
            val without = result.equationSystems.filter { it.fieldProxy?.fieldId != new.id }
            if (standard) {
                val rate = generatedFieldProxyRate(new)
                val target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(new.id))
                val equations = listOf(SystemEquation(state = new.name, rate = rate))
                val built = if (existing != null) {
                    existing.copy(
                        name = fieldProxySystemName(new, locale),
                        kind = SYSTEM_KIND_FIELD,
                        target = target,
                        equations = equations,
                        initial = emptyMap(),
                        method = SYSTEM_METHOD_EULER,
                        dt = 1.0,
                        substeps = 1,
                        kernel = null,
                        fieldProxy = FieldProxySystem(new.id),
                    )
                } else EquationSystem(
                    id = (equationSystems.maxOfOrNull { it.id } ?: -1) + 1,
                    name = fieldProxySystemName(new, locale),
                    kind = SYSTEM_KIND_FIELD,
                    target = target,
                    equations = equations,
                    dt = 1.0,
                    substeps = 1,
                    fieldProxy = FieldProxySystem(new.id),
                )
                result = result.copy(equationSystems = without + built)
            } else {
                result = result.copy(equationSystems = without)
            }
        }
        return result
    }

    /**
     * Vrai si la diffusion et la demi-vie d'un champ peuvent être déléguées à un système
     * d'équation engendré : quatre directions cardinales, parois toriques, pas de production,
     * de perméabilité particulière, de formule historique, de géométrie ni d'autre système.
     */
    fun isStandardForFieldProxy(field: Field): Boolean {
        if (field.name.isBlank()) return false
        if (field.allowedDirection != Direction.default) return false
        if (field.hasCustomWalls || field.formula.isNotBlank()) return false
        if (entities.any { entity ->
                (entity.fieldProductions[field.id] ?: 0f) != 0f ||
                    (entity.fieldPermeable[field.id] ?: 1f) != 1f
            }) return false
        if (geometries.any { geometry ->
                geometry.enabled && geometry.targets.any { target ->
                    target is BoundaryTarget.Field && (target.field == null || target.field == field.id)
                }
            }) return false
        return equationSystems.none { system ->
            system.fieldProxy == null && system.enabled && system.targetFieldIds(this).contains(field.id)
        }
    }

    fun generatedFieldSystemFor(fieldId: Int): EquationSystem? =
        equationSystems.firstOrNull { it.fieldProxy?.fieldId == fieldId }

    private fun generatedFieldProxyRate(field: Field): String {
        val speed = field.speed
        val half = field.halfLife
        val decay = "2^(-1.0 / ${half}.0)"
        val current = field.name
        return when {
            speed > 0f && half > 0 ->
                "($decay) * (($speed / 4.0) * laplacian($current)) - (1.0 - ($decay)) * $current"
            speed > 0f -> "($speed / 4.0) * laplacian($current)"
            half > 0 -> "($decay - 1.0) * $current"
            else -> "0"
        }
    }

    fun fieldProxySystemName(field: Field, locale: Locale = Locales.default): String =
        "${proxyPrefix(locale)} ${field.label()} (F,${field.id})] ${locale.i18n("Diffusion and half-life")}"

    fun dropField(field: Field): EntityModel {
        val index = fieldIndex(field)
        if (index < 0) return this

        val fields = fields.toMutableList()
        // removes the field
        fields.removeAt(index)

        // clears reference to this field in entities
        val newEntities = entities.map { entity ->
            val new = entity.copy(
                fieldProductions = entity.fieldProductions.filter { it.key != field.id },
                fieldInfluences = entity.fieldInfluences.filter { it.key != field.id },
                fieldPermeable = entity.fieldPermeable.filter { it.key != field.id }
            )
            if (new == entity) entity else new
        }

        val newBehaviours = behaviours.map { behaviour ->
            val new = behaviour.copy(fieldInfluences = behaviour.fieldInfluences.filter { it.key != field.id })
            if (new == behaviour) behaviour else new
        }

        return copy(
            fields = fields, entities = newEntities, behaviours = newBehaviours,
            equationSystems = equationSystems.filterNot { it.fieldProxy?.fieldId == field.id },
        )
    }

    fun availableBehaviourName(prefix: String = "Behaviour"): String =
        availableName(behaviours.map(Behaviour::name), prefix)

    /** Adds a modifier with a free name and the next identifier. */
    fun newModifier(prefix: String = "Modifier") = SimulationModifier(
        name = availableName(modifiers.map { it.name }, prefix),
        id = (modifiers.maxOfOrNull { it.id } ?: -1) + 1
    )

    /** Duplicates a simulation modifier: a new identifier, a new uuid and the name `Nom_1` (the UI adds ` (id)`). */
    fun duplicateModifier(source: SimulationModifier): SimulationModifier {
        val newId = (modifiers.maxOfOrNull { it.id } ?: -1) + 1
        return source.copy(
            name = copyName(source.name, modifiers.map { it.name }),
            id = newId,
            uuid = uuid4()
        )
    }

    fun updateModifier(old: SimulationModifier, new: SimulationModifier): EntityModel =
        copy(modifiers = modifiers.map { if (it.uuid == old.uuid) new else it })

    fun dropModifier(modifier: SimulationModifier): EntityModel =
        copy(modifiers = modifiers.filter { it.uuid != modifier.uuid })

    fun updateEquationSystem(old: EquationSystem, new: EquationSystem): EntityModel {
        val current = equationSystems.firstOrNull { it.uuid == old.uuid } ?: return this
        val proxy = current.fieldProxy
        if (proxy != null) {
            // toute édition manuelle d'un système engendré le détache : il devient ordinaire
            val detached = new.copy(
                name = new.name.withoutFieldProxyMarker(),
                fieldProxy = null,
            )
            val cleared = fields.map { field ->
                if (field.id == proxy.fieldId) field.copy(speed = 0f, halfLife = 0) else field
            }
            return copy(fields = cleared, equationSystems = equationSystems.map { if (it.uuid == old.uuid) detached else it })
        }
        return copy(equationSystems = equationSystems.map { if (it.uuid == old.uuid) new else it })
    }

    fun dropEquationSystem(system: EquationSystem): EntityModel {
        val current = equationSystems.firstOrNull { it.uuid == system.uuid } ?: return this
        val proxy = current.fieldProxy
        val newFields = if (proxy != null) fields.map { field ->
            if (field.id == proxy.fieldId) field.copy(speed = 0f, halfLife = 0) else field
        } else fields
        return copy(
            fields = newFields,
            equationSystems = equationSystems.filter { it.uuid != system.uuid },
        )
    }

    /** Détache les systèmes engendrés des champs visés par un nouveau système utilisateur. */
    fun detachFieldProxiesFor(system: EquationSystem): EntityModel {
        val targetIds = system.targetFieldIds(this).toSet()
        if (targetIds.isEmpty()) return this
        val proxies = equationSystems.filter { it.fieldProxy?.fieldId in targetIds }
        if (proxies.isEmpty()) return this
        val proxyFieldIds = proxies.mapNotNull { it.fieldProxy?.fieldId }.toSet()
        return copy(
            fields = fields.map { field ->
                if (field.id in proxyFieldIds) field.copy(speed = 0f, halfLife = 0) else field
            },
            equationSystems = equationSystems.filterNot { it.fieldProxy?.fieldId in proxyFieldIds },
        )
    }

    fun newEquationSystem(prefix: String = "Système"): EquationSystem =
        EquationSystem(
            name = availableName(equationSystems.map { it.name }, prefix),
            id = (equationSystems.maxOfOrNull { it.id } ?: -1) + 1,
            target = EquationTarget(
                kind = SYSTEM_TARGET_AGENT,
                entity = entities.firstOrNull()?.id ?: -1
            ),
        )

    fun newBehaviour(prefix: String = "Behaviour") = (entities.firstOrNull()?.id ?: -1).let {
        Behaviour(name = availableBehaviourName(prefix), mainReactiveId = it, mainProductId = it, sourceReactive = 0, id = (behaviours.maxOfOrNull { b -> b.id } ?: -1) + 1)
    }

    /** Duplicates a behaviour: a new identifier, a new uuid and the name `Nom_1` (the UI adds ` (id)`). */
    fun duplicateBehaviour(source: Behaviour): Behaviour {
        val newId = (behaviours.maxOfOrNull { it.id } ?: -1) + 1
        return source.copy(
            name = copyName(source.name.withoutEntityProxyMarker(), behaviours.map { it.name }),
            id = newId,
            uuid = uuid4(),
            // une copie est un comportement ordinaire : elle ne pilote pas le proxy de l'agent
            entityProxy = null
        )
    }

    fun behaviourIndex(behaviour: Behaviour) = behaviours.identityFirstIndexOf(behaviour)

    fun updateBehaviour(old: Behaviour, new: Behaviour): EntityModel {
        val behaviourIndex = behaviourIndex(old)
        if (behaviourIndex < 0) return this

        val newBehaviours = behaviours.toMutableList()
        newBehaviours[behaviourIndex] = new
        var newEntities = entities
        val proxy = new.entityProxy
        if (proxy != null) {
            val index = entities.indexOfFirst { it.id == proxy.entityId }
            if (index >= 0) {
                val entity = entities[index]
                val updatedEntity = when (proxy.kind) {
                    EntityProxyKind.MOVEMENT -> {
                        val directions = new.reaction.firstOrNull()?.allowedDirection ?: entity.allowedDirection
                        entity.copy(
                            movementProbability = new.probability.coerceIn(0.0, 1.0),
                            allowedDirection = directions,
                            fieldInfluences = new.fieldInfluences
                        )
                    }
                    EntityProxyKind.HALF_LIFE -> {
                        val p = new.probability.coerceIn(0.0, 1.0)
                        val newHalfLife = when {
                            p <= 0.0 -> 0
                            abs(p - entity.deathProbability) < 1e-9 -> entity.halfLife
                            else -> halfLifeFromDeathProbability(p)
                        }
                        entity.copy(halfLife = newHalfLife)
                    }
                }
                if (updatedEntity != entity) {
                    newEntities = entities.toMutableList().also { it[index] = updatedEntity }
                }
            }
        }
        return withBehaviourBlocks(newBehaviours, updated = mapOf(new.uuid to new))
            .copy(entities = newEntities)
    }

    fun dropBehaviour(behaviour: Behaviour): EntityModel {
        val index = behaviourIndex(behaviour)
        if (index < 0) return this

        val newBehaviours = behaviours.toMutableList()
        // removes the field
        newBehaviours.removeAt(index)
        var newEntities = entities
        val proxy = behaviour.entityProxy
        if (proxy != null) {
            val entityIndex = entities.indexOfFirst { it.id == proxy.entityId }
            if (entityIndex >= 0) {
                val entity = entities[entityIndex]
                val cleared = when (proxy.kind) {
                    EntityProxyKind.MOVEMENT -> entity.copy(movementProbability = 0.0)
                    EntityProxyKind.HALF_LIFE -> entity.copy(halfLife = 0)
                }
                if (cleared != entity) newEntities = entities.toMutableList().also { it[entityIndex] = cleared }
            }
        }
        return withBehaviourBlocks(newBehaviours, removed = setOf(behaviour.uuid))
            .copy(entities = newEntities)
    }

    fun measureForId(id: Int) = measures.find { it.id == id }

    fun availableMeasureName(prefix: String = "Sensor"): String =
        availableName(measures.map(Measure::name), prefix)

    fun availableMeasureId(): Int = availableId(measures.map(Measure::id))

    fun newMeasure(prefix: String = "Sensor") =
        Measure(id = availableMeasureId(), name = availableMeasureName(prefix))

    /** Duplicates a measure: a new identifier, a new uuid and the name `Nom_1` (the UI adds ` (id)`). */
    fun duplicateMeasure(source: Measure): Measure = source.copy(
        name = copyName(source.name, measures.map { it.name }),
        id = availableMeasureId(),
        uuid = uuid4()
    )

    fun measureIndex(measure: Measure) = measures.identityFirstIndexOf(measure)

    fun updateMeasure(old: Measure, new: Measure): EntityModel {
        val index = measureIndex(old)
        if (index < 0) return this

        val newMeasures = measures.toMutableList()
        newMeasures[index] = new
        return copy(measures = newMeasures)
    }

    fun dropMeasure(measure: Measure): EntityModel =
        copy(measures = measures.filter { it.uuid != measure.uuid })

    fun geometryForId(id: Int) = geometries.find { it.id == id }

    fun availableGeometryName(prefix: String = "Geometry"): String =
        availableName(geometries.map(Geometry::name), prefix)

    fun availableGeometryId(): Int = availableId(geometries.map(Geometry::id))

    fun newGeometry(prefix: String = "Geometry") =
        Geometry(id = availableGeometryId(), name = availableGeometryName(prefix))

    /** Duplicates a geometry: a new identifier, a new uuid and the name `Nom_1` (the UI adds ` (id)`). */
    fun duplicateGeometry(source: Geometry): Geometry = source.copy(
        name = copyName(source.name, geometries.map { it.name }),
        id = availableGeometryId(),
        uuid = uuid4()
    )

    fun geometryIndex(geometry: Geometry) = geometries.identityFirstIndexOf(geometry)

    fun updateGeometry(old: Geometry, new: Geometry): EntityModel {
        val index = geometryIndex(old)
        if (index < 0) return this
        val newGeometries = geometries.toMutableList()
        newGeometries[index] = new
        return copy(geometries = newGeometries)
    }

    fun dropGeometry(geometry: Geometry): EntityModel =
        copy(geometries = geometries.filter { it.uuid != geometry.uuid })

    fun exportForId(id: Int) = exports.find { it.id == id }

    fun availableExportName(prefix: String = "Export"): String =
        availableName(exports.map(Export::name), prefix)

    fun availableExportId(): Int = availableId(exports.map(Export::id))

    fun newExport(prefix: String = "Export"): Export {
        val id = availableExportId()
        return Export(
            id = id,
            name = availableExportName(prefix),
            fileName = "export_$id.csv"
        )
    }

    /** Duplique un export : nouvel identifiant, nouvel uuid, nom `Nom_1` et nom de fichier copié. */
    fun duplicateExport(source: Export): Export {
        val names = exports.map { it.name }
        val files = exports.map { it.fileName }
        val extension = ".csv"
        val stem = source.fileName.trim().let { if (it.endsWith(extension, true)) it.dropLast(extension.length) else it }
        val copyStem = copyName(stem.ifBlank { "export" }, files.map { it.trim().let { f -> if (f.endsWith(extension, true)) f.dropLast(extension.length) else f } })
        return source.copy(
            name = copyName(source.name, names),
            fileName = "$copyStem$extension",
            id = availableExportId(),
            uuid = uuid4()
        )
    }

    fun exportIndex(export: Export) = exports.identityFirstIndexOf(export)

    fun updateExport(old: Export, new: Export): EntityModel {
        val index = exportIndex(old)
        if (index < 0) return this

        val newExports = exports.toMutableList()
        newExports[index] = new
        return copy(exports = newExports)
    }

    fun dropExport(export: Export): EntityModel =
        copy(exports = exports.filter { it.uuid != export.uuid })

    /**
     * Does the given [entity] may change count over the course of a simulation ?
     */
    fun doesEntityCountCanChange(entity: Entity): Boolean {
        return entity.halfLife > 0 || behaviours.map {
            val reactiveCount =
                it.reaction.count { it.reactiveId == entity.id } + (if (it.mainReactiveId == entity.id) 1 else 0)
            val productCount =
                it.reaction.count { it.productId == entity.id } + (if (it.mainProductId == entity.id) 1 else 0)
            reactiveCount != productCount
        }.fold(false) { a, p -> a || p }
    }

    companion object {
        val empty = EntityModel()

        fun new(name: String) = EntityModel(name = name)
    }
}

private fun emptyList(size: Int): List<Int> = ArrayList<Int>(size).apply { repeat(size) { add(-1) } }

/** [AgentCountPredicate.entityId] counting every occupied neighbour cell. */
/**
 * Mutable, reusable description of one cell, filled once per cell per step and shared by
 * every candidate behaviour of that cell. It replaces the former per-cell allocations
 * (`List<Pair<Direction, Agent>>`, eight `Agent` objects, one `FloatArray` per neighbour,
 * one `NetbioDynEvaluator` and two counting maps per formula evaluation).
 */
/**
 * Comptes de voisins d'une case : un tableau dense indexé par identifiant de entity.
 *
 * Remplace le `HashMap<Int, Int>` qui était vidé, rempli puis relu pour chaque case et chaque
 * pas — huit `get`/`put` avec clé et valeur encadrées (`Integer`) et un nœud alloué par type
 * présent. Les deux sentinelles gardent leur place : `-1` (tous les agents) et `-2` (cases
 * vides) sont décalées de [OFFSET], si bien que `count(-1)` et `count(-2)` répondent comme
 * avant. Un identifiant inconnu rend 0, comme le faisait `map[id] ?: 0`, sans lever.
 */
class NeighbourCounts(initialSize: Int = DEFAULT_SIZE) {
    /** Les sentinelles occupent les indices 0 et 1 ; [DEFAULT_SIZE] couvre six entities sans agrandir. */
    private var values: IntArray = IntArray(maxOf(initialSize, OFFSET))

    fun clear() {
        values.fill(0)
    }

    operator fun get(id: Int): Int {
        val index = id + OFFSET
        return if (index in values.indices) values[index] else 0
    }

    operator fun set(id: Int, value: Int) {
        val index = id + OFFSET
        if (index < 0) return
        if (index >= values.size) values = values.copyOf(maxOf(index + 1, values.size * 2))
        values[index] = value
    }

    fun add(id: Int, amount: Int = 1) {
        val index = id + OFFSET
        if (index < 0) return
        if (index >= values.size) values = values.copyOf(maxOf(index + 1, values.size * 2))
        values[index] += amount
    }

    /** Parcourt les types 0 à [limit] - 1 dont le compte est strictement positif. */
    fun forEachPresent(limit: Int, action: (id: Int, count: Int) -> Unit) {
        val max = minOf(limit, values.size - OFFSET)
        for (id in 0 until max) {
            val count = values[id + OFFSET]
            if (count > 0) action(id, count)
        }
    }

    companion object {
        /** Décalage des deux sentinelles : `-2` (cases vides) et `-1` (tous les agents). */
        const val OFFSET = 2

        /** Capacité initiale : agrandir coûte une copie, et la plupart des modèles tiennent ici. */
        const val DEFAULT_SIZE = 8
    }
}

/** Comptes de voisins écrits à la main : `countsOf(0 to 1, 2 to 3)` (tests, tutoriels). */
fun countsOf(vararg pairs: Pair<Int, Int>): NeighbourCounts =
    NeighbourCounts().apply { pairs.forEach { (id, count) -> this[id] = count } }

class CellContext(val simulator: Simulator) {
    var entity: Entity? = null
    var age: Int = 0
    var step: Int = 0
    var x: Int = 0
    var y: Int = 0
    var z: Int = 0
    /**
     * Position de la case, calculée à la demande : seuls les murs fermés (et un produit à
     * conditions de bord) la lisent. `null` signifie « pas encore calculée pour cette case ».
     */
    var position: Position? = null
        internal set

    /** Position de la case ; l'objet n'est alloué que si un mur fermé la demande. */
    fun cellPosition(): Position = position ?: Position(x, y, z).also { position = it }

    /** Field values at this cell, indexed by field slot. */
    var fieldValues: FloatArray = FloatArray(0)

    /** Field id -> slot (or -1 when the field is unknown). */
    var fieldSlot: IntArray = IntArray(0)

    /** Entity id -> number of neighbours of that entity (occupied and empty aggregates included). */
    val counts: NeighbourCounts = NeighbourCounts()

    var emptyCount: Int = 0
    var occupiedCount: Int = 0

    /** Neighbour entity ids, indexed like [DIRECTIONS]. */
    val neighbourIds: IntArray = IntArray(DIRECTIONS.size)

    /** Neighbour ages, indexed like [DIRECTIONS]. */
    val neighbourAges: IntArray = IntArray(DIRECTIONS.size)

    /** Neighbour cell indexes, indexed like [DIRECTIONS]. */
    val neighbourIndices: IntArray = IntArray(DIRECTIONS.size)

    /**
     * Cases des réactifs pour une condition qui lit `reactive(n)` : [0] la case du comportement,
     * puis une entrée par ligne de réaction (la première voisine qui correspond, comme `age(n)`).
     */
    var reactiveCellsForCondition: IntArray = IntArray(0)

    /**
     * Directions whose neighbour lies beyond a CLOSED wall of the behaviour being tested,
     * indexed like [DIRECTIONS]. Only filled by [hideNeighboursBehind], which is only called
     * for behaviours that close at least one wall.
     */
    val hiddenDirections: BooleanArray = BooleanArray(DIRECTIONS.size)

    /** Number of directions hidden by [hiddenDirections] (0 for a toric behaviour). */
    var hiddenCount: Int = 0

    /** Entity counts over the neighbours that are not hidden (non-toric behaviours only). */
    val visibleCounts: NeighbourCounts = NeighbourCounts()

    var visibleEmptyCount: Int = 0
    var visibleOccupiedCount: Int = 0

    /**
     * Hides the neighbours lying beyond a CLOSED wall of [bc] and recomputes their counts.
     *
     * [BoundaryConditions.crossed] answers exactly "does this one-step move across the
     * corresponding wall", so a toric boundary hides nothing; the grid wrapping itself is
     * already applied by the precomputed neighbour table, and this filter only refuses to
     * look at the cells that this table reached through a closed wall.
     *
     * Returns [hiddenCount].
     */
    fun hideNeighboursBehind(bc: BoundaryConditions): Int {
        val simulation = simulator.simulation
        var hidden = 0
        for (k in DIRECTIONS.indices) {
            val crosses = bc.crossed(cellPosition(), DIRECTIONS[k], simulation.width, simulation.height)
            hiddenDirections[k] = crosses
            if (crosses) hidden += 1
        }
        hiddenCount = hidden
        if (hidden == 0) return 0

        visibleCounts.clear()
        var empty = 0
        for (k in DIRECTIONS.indices) {
            if (hiddenDirections[k]) continue
            val id = neighbourIds[k]
            if (id >= 0) visibleCounts.add(id) else empty += 1
        }
        visibleEmptyCount = empty
        visibleOccupiedCount = DIRECTIONS.size - hidden - empty
        visibleCounts[COUNT_ALL_AGENTS] = visibleOccupiedCount
        visibleCounts[COUNT_EMPTY_CELLS] = visibleEmptyCount
        return hidden
    }

    /** Âges du voisinage pour `age(dx, dy)` : index (dy + 1) * 3 + (dx + 1), -1 = case vide. */
    val spatialAges: IntArray = IntArray(9) { -1 }

    /** Vrai quand [spatialAges] vient d'être rempli pour cette case et pour ce pas. */
    var spatialAgesFilled: Boolean = false

    /** Reused buffer for the `age(n)` values of a formula. */
    val agesBuffer: MutableList<Int> = ArrayList(4)

    /** Evaluator of the current thread, reused for every formula evaluation. */
    var evaluator: NetbioDynEvaluator = NetbioDynEvaluator(simulator)

    /** Programme numérique de la condition du comportement en cours d'évaluation. */
    var conditionProgram: NumericProgram? = null

    /** Contexte numérique du thread courant (un par [Simulator.ThreadContext]). */
    var numericContext: NumericContext? = null

    fun fieldValue(fieldId: Int): Float {
        if (fieldId < 0 || fieldId >= fieldSlot.size) return 0f
        val slot = fieldSlot[fieldId]
        return if (slot in fieldValues.indices) fieldValues[slot] else 0f
    }

    companion object {
        /** Neighbour order of [neighbourIds] and [neighbourAges]. */
        val DIRECTIONS: List<Direction> = Direction.entries

        /** Index dans [spatialAges] de chaque direction de [DIRECTIONS] : (dy + 1) * 3 + (dx + 1). */
        val SPATIAL_INDEX: IntArray = IntArray(DIRECTIONS.size) { k ->
            (DIRECTIONS[k].deltaY + 1) * 3 + (DIRECTIONS[k].deltaX + 1)
        }
    }
}

/**
 * [AgentCountPredicate.entityId] (and `count(entityId)` in a formula) counting every occupied
 * neighbour cell, whatever its entity.
 *
 * Do not confuse it with [ANY_AGENT] (-3): both mean "any agent", but this one is a *count*
 * sentinel and [ANY_AGENT] is a *reaction line* sentinel naming a single neighbour. They live in
 * different id spaces; -1 also means an empty cell in a reaction line, which is the historical
 * ambiguity of this model (kept as is for the compatibility of the saved files).
 */
const val COUNT_ALL_AGENTS: Int = -1

/** [AgentCountPredicate.entityId] counting the empty neighbour cells. */
const val COUNT_EMPTY_CELLS: Int = -2

/** Seed used by every new simulation, and by the files that do not carry one. */
const val DEFAULT_SIMULATION_SEED: Long = 42

fun createSimulation(
    name: String = "", description: String = "", size: Int = 100,
    agentsInit: (Int) -> Int = { -1 }
) = Simulation(
    name = name, description = description,
    settings = SimulationSettings(size = size),
    agents = List(size * size, agentsInit)
)

val availableSimulationSizes = listOf(10, 25, 50, 100, 200, 300, 400, 500)

/** Bounds and step of the custom grid size, in cells. */
const val MIN_SIMULATION_SIZE: Int = 10
const val MAX_SIMULATION_SIZE: Int = 1000
const val SIMULATION_SIZE_STEP: Int = 10

/** Default width and height of the custom grid. */
const val DEFAULT_CUSTOM_SIZE: Int = 100

@Serializable
data class SimulationSettings(
    /** Square preset, used when [customWidth] or [customHeight] is zero. */
    val size: Int = 100,
    val showGrid: Boolean = true,
    val gridTextureUrl: String? = null,
    val backgroundColor: String? = null,
    /**
     * Saturation la plus basse utilisée par l'encodage d'une propriété dans l'affichage : un agent
     * dont la propriété est minimale est dessiné avec cette saturation, un agent dont elle est
     * maximale avec la saturation pleine.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val saturationMin: Double = 0.3,
    /** Custom width, in cells (0 when the square preset is used). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val customWidth: Int = 0,
    /** Custom height, in cells (0 when the square preset is used). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val customHeight: Int = 0,
    /**
     * Default display property of the agents when the model is opened (name of a declared
     * property), or null for no property encoding. A missing property is ignored when applied.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val displayProperty: String? = null,
    /** Default "Display others" state associated with [displayProperty] (false by default). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val displayOthers: Boolean = false,
    /** Default normalized field rendering (the "Render" switch of the simulation view). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val renderMode: Boolean = true,
    /** Default palette label of the normalized rendering (see [FieldPalette]), null = Viridis. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val renderPalette: String? = "Viridis",
    /** Default "Display agents" state of the Rendering window: agents over the normalized fields. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val renderAgents: Boolean = true,
    /** Epsilon des inégalités strictes des contraintes de signe de champ (`> 0`, `< 0`). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val fieldEpsilon: Double = 1e-15,
) {
    /** True when the grid uses the custom width and height instead of the square preset. */
    val isCustomSize: Boolean get() = customWidth > 0 && customHeight > 0

    val effectiveWidth: Int get() = if (isCustomSize) customWidth else size

    val effectiveHeight: Int get() = if (isCustomSize) customHeight else size

    @Transient
    val agentsSize = effectiveWidth * effectiveHeight

    /** Copy with the custom size, both values clamped to the allowed bounds and to the step. */
    fun withCustomSize(width: Int, height: Int): SimulationSettings = copy(
        customWidth = clampSimulationSize(width),
        customHeight = clampSimulationSize(height),
    )

    /** Copy that goes back to a square preset. */
    fun withPreset(size: Int): SimulationSettings = copy(size = size, customWidth = 0, customHeight = 0)
}

/** Clamps a grid dimension to the allowed bounds and aligns it on the step. */
fun clampSimulationSize(value: Int): Int {
    val clamped = value.coerceIn(MIN_SIMULATION_SIZE, MAX_SIMULATION_SIZE)
    val stepped = MIN_SIMULATION_SIZE + ((clamped - MIN_SIMULATION_SIZE) / SIMULATION_SIZE_STEP) * SIMULATION_SIZE_STEP
    return stepped.coerceIn(MIN_SIMULATION_SIZE, MAX_SIMULATION_SIZE)
}

/**
 * Valeurs initiales dessinées d'un champ : uniquement les cases peintes, indexées par
 * `y * width + x`. Le raster est stocké dans la simulation, comme les agents initiaux : il
 * survit au rewind et au rechargement, et un champ absent garde ses formules `initial`.
 */
@Serializable
data class FieldInitialCells(
    val fieldId: Int = 0,
    val cells: Map<Int, Float> = emptyMap()
)

@Serializable
data class Simulation(
    val name: String, val description: String,
    val settings: SimulationSettings = SimulationSettings(),
    val agents: List<Int> = emptyList(settings.agentsSize),
    val assets: List<Asset3d> = emptyList(),
    // TODO should be removed from serialization (need migration)
    val width: Int = settings.size,
    val height: Int = settings.size,
    val depth: Int = 1,
    /** Seed of the simulation: two runs sharing a seed follow the same trajectory. */
    val seed: Long = DEFAULT_SIMULATION_SEED,
    /** If true, all behaviours are computed from the state at the start of the step (parallel update).
     *  If false, behaviours are applied immediately, so later behaviours see earlier changes.
     *  Derived from [EntityModel.updatePlan]; not serialized (the plan is stored on the model). */
    @Transient
    val parallelUpdate: Boolean = true,
    /**
     * Raster initial dessiné des champs, appliqué après leurs formules `initial` au premier pas
     * et conservé par le rewind. Absent des fichiers qui n'en portent pas.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val fieldInitial: List<FieldInitialCells> = emptyList(),
) {
    val label: String
        get() = when {
            name.isNotBlank() -> name
            description.isNotBlank() -> description
            else -> ""
        }

    /**
     * Vrai quand passer de cette simulation à [other] change l'état du moteur — la grille, sa
     * taille, la profondeur, la graine, les agents — et impose donc un nouveau [Simulator].
     * Un simple réglage d'affichage (grille visible, couleur de fond, saturation) ne le fait pas.
     */
    fun changesTheRunTo(other: Simulation): Boolean =
        agents != other.agents || width != other.width || height != other.height ||
            depth != other.depth || seed != other.seed

    val levelSize = width * height

    val dataSize = levelSize * depth

    /** Move [index] on given [direction] of [step] cases, whatever the index, it will always remains inside the simulation. */
    fun moveIndex(index: Int, direction: Direction, step: Int = 1): Int {
        var z = index / levelSize
        val yRest = index - z * levelSize
        var y = yRest / width
        var x = yRest - y * width

        when (direction) {
            Direction.Left -> x = (x + width - step) % width
            Direction.Right -> x = (x + step) % width
            Direction.Up -> y = (y + height - step) % height
            Direction.Down -> y = (y + step) % height
            Direction.LeftUp -> {
                x = (x + width - step) % width
                y = (y + height - step) % height
            }

            Direction.LeftDown -> {
                x = (x + width - step) % width
                y = (y + step) % height
            }

            Direction.RightUp -> {
                x = (x + step) % width
                y = (y + height - step) % height
            }

            Direction.RightDown -> {
                x = (x + step) % width
                y = (y + step) % height
            }
        }

        if (x < 0) x += width
        if (y < 0) y += height
        if (z < 0) z += depth

        return z * levelSize + y * width + x
    }

    /** Transform given [position] to index. */
    fun toIndex(position: Position) = toIndex(position.x, position.y, position.z)

    fun toIndex(x: Int, y: Int, z: Int = 0) = z * (height * width) + y * width + x

    fun indexInside(index: Int) = index in 0 until dataSize

    /** Transforms index to position, only to be used for printing, it's slow */
    fun toPosition(index: Int): Position {
        val zDelta = height * width
        val z = index / zDelta
        val yRest = index - z * zDelta
        val y = yRest / width
        return Position(yRest - y * width, y, z)
    }

    fun positionInside(position: Position) =
        position.z in 0 until depth && position.y in 0 until height && position.x in 0 until width

    fun positionInside(x: Int, y: Int, z: Int = 0) =
        z in 0 until depth && y in 0 until height && x in 0 until width

    fun assetIndex(asset: Asset3d) = assets.identityFirstIndexOf(asset)

    fun updateAsset(old: Asset3d, new: Asset3d): Simulation {
        val newAssets = assets.toMutableList()
        newAssets[assetIndex(old)] = new
        return copy(assets = newAssets)
    }

    fun dropAsset(asset: Asset3d): Simulation {
        val index = assetIndex(asset)
        if (index < 0) return this

        val assets = assets.toMutableList()
        // removes the asset
        assets.removeAt(index)

        return copy(assets = assets)
    }

    val valid
        get() = width > 0 && height > 0 && depth > 0

    /** Cleans the simulation to remove non existing entities */
    fun cleaned(model: EntityModel): Simulation {
        val newAgents = agents.map {
            val new = when {
                it < 0 -> -1
                model.entityForId(it) == null -> -1
                else -> it
            }
            new
        }
        return if (newAgents != agents) copy(agents = newAgents) else this
    }

    /**
     * Reconciles the settings with the grid actually stored in the file: a project saved with
     * a custom width and height must not be shrunk back to its square preset when the settings
     * are applied (observed on a 1000 x 100 project displayed as 100 x 100).
     */
    fun withSettingsFromGrid(): Simulation {
        val current = settings
        if (current.effectiveWidth == width && current.effectiveHeight == height) return this
        return copy(
            settings = current.copy(
                size = if (width == height) width else current.size,
                customWidth = width,
                customHeight = height,
            )
        )
    }

    fun updateSettings(newSettings: SimulationSettings): Simulation {
        val currentSettings = this.settings
        val newAgents = if (currentSettings.agentsSize == newSettings.agentsSize) agents
        else List(newSettings.agentsSize) { -1 }
        // un raster indexé sur l'ancienne grille n'a plus de sens après un changement de taille
        val keptFieldInitial = if (
            width == newSettings.effectiveWidth && height == newSettings.effectiveHeight
        ) fieldInitial else emptyList()

        return Simulation(
            name = name,
            description = description,
            seed = seed,
            settings = newSettings,
            assets = assets,
            agents = newAgents,
            width = newSettings.effectiveWidth,
            height = newSettings.effectiveHeight,
            parallelUpdate = parallelUpdate,
            fieldInitial = keptFieldInitial
        )
    }

    companion object {
        val empty = createSimulation()
    }
}

@Serializable
data class ModelAndSimulation(
    val model: EntityModel,
    val simulation: Simulation,
    val thumbnail: String = ""
) {

    /** Returns a copy where [Simulation.parallelUpdate] reflects [EntityModel.updatePlan].
     *  Call after loading a file. */
    fun applyUpdatePlan(): ModelAndSimulation {
        val parallel = !model.isSequentialUpdate
        return if (simulation.parallelUpdate == parallel) this
        else copy(simulation = simulation.copy(parallelUpdate = parallel))
    }

    /** Returns a copy whose model carries its execution blocks. Call after loading a file. */
    fun migrated(locale: Locale = Locales.default): ModelAndSimulation = copy(
        // à l'ouverture : « Avec l'âge de » devient une ligne « Propriétés » (copie de age),
        // que le moteur applique au moment du produit (ageForTransfers)
        model = model.migrated(locale).migrateAgeInheritance(),
        // the grid of the file wins over the settings it carries
        simulation = simulation.withSettingsFromGrid()
    )

    /** Copy to encode: the implicit block of a single-block model is not written. */
    fun forSerialization(): ModelAndSimulation = copy(model = model.forSerialization())


    /**
     * Model needs expert mode if a behaviour uses a raw predicate formula or a raw
     * list of actions: these are only editable in expert mode.
     *
     * Fields (creation, field thresholds predicate, field influences), the age
     * predicate, the neighbour count predicates (with their entity) and the age
     * inheritance are editable in normal mode too, so they do not force expert mode.
     */
    val expert: Boolean
        get() = model.behaviours.any { it.formula.isNotBlank() || it.actions.isNotBlank() }

    fun updateInfo(name: String = model.name, description: String = model.description): ModelAndSimulation = copy(
        model = model.copy(name = name, description = description)
    )

    fun updateModel(model: EntityModel): ModelAndSimulation = copy(
        model = model,
        simulation = simulation.cleaned(model)
    )

    fun updateSimulation(simulation: Simulation): ModelAndSimulation = copy(simulation = simulation)

    fun updateEntity(old: Entity, new: Entity, locale: Locale = Locales.default): ModelAndSimulation =
        updateModel(model.updateEntity(old, new, locale))

    fun addEntity(entity: Entity): ModelAndSimulation =
        updateModel(model.copy(entities = model.entities + entity))

    fun dropEntity(entity: Entity): ModelAndSimulation =
        copy(
            model = model.dropEntity(entity),
            simulation = simulation.cleaned(model.dropEntity(entity))
        )

    fun addField(field: Field): ModelAndSimulation =
        updateModel(model.copy(fields = model.fields + field))

    fun updateField(old: Field, new: Field, locale: Locale = Locales.default): ModelAndSimulation =
        updateModel(model.updateField(old, new, locale))

    fun dropField(field: Field): ModelAndSimulation =
        updateModel(model.dropField(field))

    fun addBehaviour(behaviour: Behaviour): ModelAndSimulation =
        updateModel(model.copy(behaviours = model.behaviours + behaviour))

    fun updateBehaviour(old: Behaviour, new: Behaviour): ModelAndSimulation =
        updateModel(model.updateBehaviour(old, new))

    fun dropBehaviour(behaviour: Behaviour): ModelAndSimulation =
        updateModel(model.dropBehaviour(behaviour))

    fun addMeasure(measure: Measure): ModelAndSimulation =
        updateModel(model.copy(measures = model.measures + measure))

    fun updateMeasure(old: Measure, new: Measure): ModelAndSimulation =
        updateModel(model.updateMeasure(old, new))

    fun dropMeasure(measure: Measure): ModelAndSimulation =
        updateModel(model.dropMeasure(measure))

    fun addGeometry(geometry: Geometry): ModelAndSimulation =
        updateModel(model.copy(geometries = model.geometries + geometry))

    fun updateGeometry(old: Geometry, new: Geometry): ModelAndSimulation =
        updateModel(model.updateGeometry(old, new))

    fun dropGeometry(geometry: Geometry): ModelAndSimulation =
        updateModel(model.dropGeometry(geometry))

    fun addExport(export: Export): ModelAndSimulation =
        updateModel(model.copy(exports = model.exports + export))

    fun updateExport(old: Export, new: Export): ModelAndSimulation =
        updateModel(model.updateExport(old, new))

    fun dropExport(export: Export): ModelAndSimulation =
        updateModel(model.dropExport(export))

    fun addEquationSystem(system: EquationSystem): ModelAndSimulation {
        val detached = model.detachFieldProxiesFor(system)
        return updateModel(detached.copy(equationSystems = detached.equationSystems + system))
    }

    fun updateEquationSystem(old: EquationSystem, new: EquationSystem): ModelAndSimulation =
        updateModel(model.updateEquationSystem(old, new))

    fun dropEquationSystem(system: EquationSystem): ModelAndSimulation =
        updateModel(model.dropEquationSystem(system))

    companion object {
        val empty = ModelAndSimulation(EntityModel.empty, Simulation.empty)
    }
}