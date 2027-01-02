package com.centyllion.model

import com.benasher44.uuid.Uuid
import com.centyllion.expression.parseExpression
import com.centyllion.expression.containsFunctionCall

import com.centyllion.expression.BooleanValue
import com.centyllion.expression.Expression
import com.centyllion.expression.FloatValue
import com.centyllion.expression.IntegerValue
import com.centyllion.expression.MatrixValue
import com.centyllion.expression.VectorValue
import com.centyllion.expression.StringValue
import com.centyllion.expression.v
import com.centyllion.i18n.Locale
import com.centyllion.i18n.Locales
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

const val minField = 1e-15f
const val minFieldLevel = 1e-14f

val emptyFloatArray = FloatArray(0)

class Agent(val index: Int, val direction: Direction, val reactiveId: Int, val age: Int, val fields: FloatArray)

/**
 * Control requests emitted by the meta-actions of a step: the run loop consumes them once per
 * step (see [SimulationLoop]). They drive the **loop** (pause, one step, N steps,
 * rewind, restart) and never the grid, which is why they are flags carried by the [Simulator]
 * and not entries of [Simulator.pendingGridCommands].
 */
data class SimulationControlRequests(
    val pause: Boolean = false,
    val steps: Int = 0,
    val rewind: Boolean = false,
    val restart: Boolean = false,
    /**
     * Duration of the requested pause, in seconds: 0 for the indefinite [Action.Pause], a
     * strictly positive value for the timed [Action.TimedPause]. A timed pause always comes with
     * `pause == true`.
     */
    val pauseSeconds: Double = 0.0
) {
    val isEmpty: Boolean get() = !pause && steps == 0 && !rewind && !restart
}


class ApplicableBehavior(
    /** Index in the data where to apply the behavior */
    val index: Int, val age: Int,
    /** The behaviour to apply */
    val behaviour: Behaviour,
    /** List of used neighbours  */
    val usedNeighbours: List<Agent>
) {

    fun ageForSource(reactive: Int) = when {
        reactive == 0 -> age
        reactive > 0 -> usedNeighbours[reactive - 1].age
        else -> 0
    }

    /**
     * Âge du réactif [reactive] (1 = agent principal, 2 à N+1 = voisins), tel qu'il a été lu au
     * moment où le comportement a été sélectionné.
     *
     * C'est [ageForSource] décalé d'un rang ; lire l'âge de la grille à cet instant donnerait un
     * autre résultat quand un comportement voisin a déjà transformé la case pendant le pas.
     */
    fun ageOf(reactive: Int): Int = when {
        reactive == 1 -> age
        reactive >= 2 -> usedNeighbours.getOrNull(reactive - 2)?.age ?: 0
        else -> 0
    }

    /** Case du réactif [reactive] (1 = agent principal, 2 à N+1 = voisins), -1 hors bornes. */
    fun cellOf(reactive: Int): Int = when {
        reactive == 1 -> index
        reactive >= 2 -> usedNeighbours.getOrNull(reactive - 2)?.index ?: -1
        else -> -1
    }

    /**
     * Âge du produit d'une ligne, selon ses lignes « Propriétés ».
     *
     * `age` est la propriété intégrée : elle s'applique directement au tableau des âges, sans
     * stockage. Sans ligne, la comportement garde son ancienne règle ([fallback] = ancien
     * `sourceReactive`, -1 pour l'âge initial du produit).
     */
    fun ageForTransfers(simulator: Simulator, transfers: List<PropertyTransfer>, fallback: Int, productId: Int): Int {
        val transfer = transfers.firstOrNull { it.property == AGE_PROPERTY }
            ?: transfers.firstOrNull { it.property == ALL_PROPERTIES }
            ?: return if (fallback >= 0) ageForSource(fallback) else simulator.model.initialAgeOf(productId)
        // les lignes numérotent les réactifs à partir de 1 ; ageForSource à partir de 0
        val sourceCell = cellOf(transfer.sourceReactive)
        val sourceAge = ageOf(transfer.sourceReactive)
        val base = if (fallback >= 0) ageForSource(fallback) else simulator.model.initialAgeOf(productId)
        // sens inverse : le produit garde son âge, l'opération porte sur le réactif
        if (transfer.source == TransferSide.PRODUCT && sourceCell >= 0) {
            val destinationAge = simulator.ageAt(sourceCell)
            when (transfer.operation) {
                PropertyOperation.COPY -> simulator.setAgeAt(sourceCell, base.coerceAtLeast(0))
                PropertyOperation.TRANSFER -> {
                    simulator.setAgeAt(sourceCell, base.coerceAtLeast(0))
                    simulator.setAgeAt(index, simulator.model.initialAgeOf(simulator.agents[index]))
                }
                PropertyOperation.ADD -> simulator.setAgeAt(sourceCell, destinationAge + base)
                PropertyOperation.SUB -> simulator.setAgeAt(sourceCell, (destinationAge - base).coerceAtLeast(0))
            }
            return if (transfer.operation == PropertyOperation.TRANSFER) {
                simulator.model.initialAgeOf(simulator.agents[index])
            } else base
        }
        return when (transfer.operation) {
            PropertyOperation.COPY -> sourceAge
            PropertyOperation.TRANSFER -> {
                // la source reprend la valeur par défaut de son type
                if (sourceCell >= 0) simulator.setAgeAt(sourceCell, simulator.model.initialAgeOf(simulator.agents[sourceCell]))
                sourceAge
            }
            PropertyOperation.ADD -> base + sourceAge
            PropertyOperation.SUB -> (base - sourceAge).coerceAtLeast(0)
        }
    }

    /**
     * Propriétés autres que `age` : copy, transfer, add et sub entre le réactif source
     * et la case du produit. Le type du produit et celui de la source doivent déclarer la même
     * propriété du même type (le diagnostic le vérifie quand les deux types sont connus).
     */
    private fun applyPropertyTransfers(
        simulator: Simulator, transfers: List<PropertyTransfer>, productCell: Int, productId: Int,
        productCells: IntArray = IntArray(0)
    ) {
        if (transfers.isEmpty() || productCell < 0) return
        val productEntity = simulator.model.entityForId(productId) ?: return
        transfers.forEach { transfer ->
            // « toutes » : la ligne s'applique à chaque propriété déclarée par le produit ;
            // les propriétés absentes d'un des deux types sont ignorées plus bas, faute de type
            val names = if (transfer.property == ALL_PROPERTIES) productEntity.properties.map { it.name }
            else listOf(transfer.property)
            names.forEach { name ->
                applyPropertyTransfer(simulator, transfer, name, productCell, productEntity, productCells)
            }
        }
    }

    /** Une propriété d'une ligne « Propriétés » : `age` est déjà traité par [ageForTransfers]. */
    /**
     * Une ligne « Propriétés » : la valeur va d'un réactif vers un produit. [PropertyTransfer.targetProduct]
     * désigne le produit visé (1 = produit principal, 2.. = produits des lignes de réaction) ;
     * -1 garde le produit de la ligne.
     */
    private fun applyPropertyTransfer(
        simulator: Simulator, transfer: PropertyTransfer, property: String, productCell: Int,
        productEntity: Entity, productCells: IntArray = IntArray(0)
    ) {
        if (property == AGE_PROPERTY) return
        val reactiveCell = cellOf(transfer.sourceReactive)
        if (reactiveCell < 0) return
        // le produit visé peut être celui d'une autre ligne : product(1), product(2)…
        val destinationCell = if (transfer.targetProduct >= 1)
            productCells.getOrElse(transfer.targetProduct - 1) { -1 } else productCell
        if (destinationCell < 0) return
        val destinationEntity = if (destinationCell == productCell) productEntity
        else simulator.model.entityForId(simulator.agents[destinationCell]) ?: return
        // la valeur va toujours du réactif vers le produit
        val sourceCell = reactiveCell
        if (sourceCell < 0 || destinationCell < 0) return
        val sourceEntity = simulator.model.entityForId(simulator.agents[sourceCell]) ?: return
        val sourceProperty = sourceEntity.property(property) ?: return
        val productProperty = destinationEntity.property(property) ?: return
        // deux types différents ne partagent pas la valeur : l'opération est ignorée
        if (sourceProperty.type != productProperty.type) return
        val from = simulator.propertyValue(sourceCell, property) ?: return
        val to = simulator.propertyValue(destinationCell, property) ?: return
        when (transfer.operation) {
            PropertyOperation.COPY ->
                simulator.setPropertyValue(destinationCell, property, from)
            PropertyOperation.TRANSFER -> {
                simulator.setPropertyValue(destinationCell, property, from)
                simulator.setPropertyValue(
                    sourceCell, property,
                    sourceProperty.defaultValue ?: return
                )
            }
            PropertyOperation.ADD ->
                simulator.setPropertyValue(destinationCell, property, combinePropertyValues(from, to, true))
            PropertyOperation.SUB ->
                simulator.setPropertyValue(destinationCell, property, combinePropertyValues(from, to, false))
        }
    }


    fun apply(simulator: Simulator) {
        // produit 1 = la case du comportement, produits 2.. = les cases des lignes de réaction :
        // c'est la numérotation de product(n) dans les formules
        val productCells = intArrayOf(index) + usedNeighbours.map { it.index }.toIntArray()
        // applies main reaction
        simulator.transform(
            index, index, behaviour.mainProductId,
            ageForTransfers(simulator, behaviour.transfers, behaviour.sourceReactive, behaviour.mainProductId)
        )
        applyPropertyTransfers(simulator, behaviour.transfers, index, behaviour.mainProductId, productCells)

        // applies other reaction: each reaction line is paired with the neighbour it selected.
        //
        // Historical pairing: both lists are sorted on the neighbour entity id. It is only valid
        // when every reactive names a entity id, which is why a behaviour using ANY_AGENT is
        // paired by reaction index instead: the sentinel is negative, so it would sort before
        // every entity and shift each pair (the right neighbour would be transformed by the
        // wrong line). The chosen neighbours are already in reaction order, so index pairing
        // is the exact pairing for a wildcard, and the sorted pairing is left untouched for
        // every file that does not use it.
        val pairs = if (behaviour.hasAnyReactive) {
            // one chosen neighbour per reaction line; a shorter list cannot happen (the
            // combination is empty, and the behaviour not applicable, when a line has no match)
            behaviour.reaction.mapIndexedNotNull { k, reaction -> usedNeighbours.getOrNull(k)?.let { reaction to it } }
        } else {
            val reactives = usedNeighbours.sortedBy { it.reactiveId }
            val reactions = behaviour.reaction.sortedBy { it.reactiveId }
            reactions.zip(reactives)
        }

        // applies reactions
        pairs.forEach { (reaction, reactive) ->
            val newAge = ageForTransfers(simulator, reaction.transfers, reaction.sourceReactive, reaction.productId)
            // une réaction sur une case VIDE (un déplacement, une division) crée le produit
            // ailleurs : il doit hériter des propriétés de l'agent principal, sinon il naît avec
            // les valeurs de la case, c'est-à-dire 0
            if (reaction.reactiveId == -1 && reactive.index != index) {
                simulator.copyPropertyValues(index, reactive.index)
                // un déplacement vide la case de départ : sans ce nettoyage, le prochain agent
                // qui s'y installe hériterait des valeurs de l'occupant précédent
                if (behaviour.mainProductId == -1) {
                    // le type de la case, et non le sentinel : avec « any agent », l'agent
                    // principal est le entity présent sur la case
                    simulator.resetPropertyValues(index, simulator.idAtIndex(index))
                }
            }
            simulator.transform(reactive.index, reactive.index, reaction.productId, newAge)
            applyPropertyTransfers(simulator, reaction.transfers, reactive.index, reaction.productId, productCells)
        }

        // applies actions (agent production/destruction/movement and field modifications)
        // ages for age(n), 1-based "reactive" numbering (same as ageForSource):
        // index 0 = main agent, index k+1 = neighbour of reaction k
        simulator.applyActions(
            behaviour, index, listOf(age) + usedNeighbours.map { it.age },
            intArrayOf(index) + usedNeighbours.map { it.index }.toIntArray(), productCells
        )
    }
}

class Simulator(
    val model: EntityModel,
    val simulation: Simulation,
    /**
     * Language of the journal entries the core writes by itself (the meta-actions it executes).
     * The view passes the language of the page; the default is English, like every core message.
     */
    val locale: Locale = Locales.default
) {
    /**
     * What the simulation did on its own, bounded to [JOURNAL_CAPACITY] entries.
     *
     * Fed by [executeMetaActions] as each meta-action runs, and by the view for the events it
     * is the only one to know (a capture written, a pause asked by a modifier, a gallery
     * message). It is not a part of the simulation state: [reset] leaves it alone.
     */
    val journal = JournalBuffer()

    /** Deterministic engine: every cell owns a stream derived from [Simulation.seed]. */
    val random = SimulationRandom(simulation.seed, simulation.dataSize)

    val initialAgents: IntArray = IntArray(simulation.agents.size) { simulation.agents[it] }
    var agents: IntArray = initialAgents.copyOf()
        private set
    var ages: IntArray = IntArray(initialAgents.size) {
        if (initialAgents[it] >= 0) model.initialAgeOf(initialAgents[it]) else -1
    }
        private set

    /** Valeurs initiales des variables globales du modèle, recalculées à partir du modèle. */
    private val initialVariableValues: Map<String, com.centyllion.expression.Value> =
        model.variables.associate { it.name to (it.initialValue?.toExpressionValue() ?: com.centyllion.expression.Value.Zero) }

    /** Valeurs courantes des variables globales : `set(P, …)` les modifie, `reset()` les rétablit. */
    private val runtimeVariables: MutableMap<String, com.centyllion.expression.Value> =
        initialVariableValues.toMutableMap()

    /** Valeur courante d'une variable globale, ou null si le modèle ne la déclare pas. */
    fun globalVariableValue(name: String): com.centyllion.expression.Value? = runtimeVariables[name]

    /**
     * Écrit la variable globale [name] depuis une valeur d'expression, convertie dans son type
     * déclaré. Rend false si la variable n'existe pas ou si la valeur ne convient pas au type.
     */
    fun setGlobalVariableValue(name: String, value: com.centyllion.expression.Value): Boolean {
        val declared = model.variableForName(name) ?: return false
        val converted = value.toPropertyValueOrNull(declared.type) ?: return false
        runtimeVariables[name] = converted.toExpressionValue()
        return true
    }

    /** Double-buffering for parallel updates: behaviours are computed from the
     *  state at the start of the step and written into these copies. */
    private var nextAgents: IntArray = agents.copyOf()
    private var nextAges: IntArray = ages.copyOf()

    /**
     * Valeurs des propriétés déclarées, une réserve par nom : un nom de propriété n'a qu'un type
     * dans tout le modèle (le diagnostic le vérifie), donc une seule réserve suffit.
     */
    private val propertyStores: Map<String, PropertyStore> = model.entities
        .flatMap { it.properties }
        .distinctBy { it.name }
        .associate { it.name to PropertyStore(it.type, initialAgents.size) }

    /** Masques d'exécution des mesures, par identité d'élément (MESURES.md §20). */
    private val sensorMasks = mutableMapOf<Uuid, SensorMask>()

    /** Géométries actives, dans l'ordre de priorité : la dernière de la liste l'emporte. */
    private val activeGeometries = ArrayList<Geometry>()

    /** Surcharges de champ posées par `SetBoundary(G, …)` : (géométrie, champ) → (mode, valeur). */
    private val geometryFieldOverrides = mutableMapOf<Pair<Int, Int>, Pair<BoundaryFieldMode, Double>>()

    /** Index de la géométrie effective par case ; -1 hors frontière (GEOMETRY.md §3). */
    private var cellBoundary = IntArray(0)

    /**
     * Prédicats compilés des géométries actives, alignés sur [activeGeometries] : chaque table
     * associe une cible qui porte un prédicat à son expression analysée (GEOMETRY.md §3). Vide
     * pour une géométrie sans prédicat. Un prédicat qui ne s'analyse pas est absent de la table :
     * il ne correspond à rien (le diagnostic le signale).
     */
    private var geometryPredicates: Array<Map<BoundaryTarget, Expression>> = emptyArray()

    /**
     * Vrai quand au moins un prédicat est compilé : faux pour tous les modèles sans prédicat,
     * qui gardent le chemin court (GEOMETRY.md §8).
     */
    var hasGeometryPredicates: Boolean = false
        private set

    /** Évaluateur des prédicats de conditions aux limites, créé au premier besoin. */
    private var predicateEvaluator: NetbioDynEvaluator? = null

    private fun predicateEvaluator(): NetbioDynEvaluator =
        predicateEvaluator ?: NetbioDynEvaluator(this).also { predicateEvaluator = it }

    /**
     * Évalue le prédicat de [target] sur la case [cell] (`x`, `y` de la formule). [emptyEntity]
     * est le type de l'agent créé sur une case vide (ses valeurs par défaut sont lues), `-1`
     * pour un agent existant. Une formule en erreur ne correspond pas.
     */
    private fun predicateHolds(geometryIndex: Int, target: BoundaryTarget, cell: Int, emptyEntity: Int): Boolean {
        val expression = geometryPredicates.getOrNull(geometryIndex)?.get(target) ?: return false
        val evaluator = predicateEvaluator()
        val width = simulation.width
        evaluator.x = (if (width > 0) cell % width else 0).v
        evaluator.y = (if (width > 0) cell / width else 0).v
        evaluator.step = step.v
        evaluator.emptyCellEntity = emptyEntity
        return try {
            evaluator.evaluate(expression).boolean
        } catch (_: Exception) {
            false
        } finally {
            evaluator.emptyCellEntity = -1
        }
    }

    /**
     * Vrai quand au moins une géométrie active couvre une case : drapeau tenu par
     * [rebuildGeometry], jamais recalculé dans les boucles chaudes (GEOMETRY.md §8).
     */
    var hasGeometry: Boolean = false
        private set

    /** État d'activation des géométries à l'exécution, changé par `Set(G, id, ON|OFF)`. */
    private val runtimeGeometryEnabled: BooleanArray by lazy {
        BooleanArray(model.geometries.size) { model.geometries[it].enabled }
    }

    private var initialGeometryEnabled: BooleanArray? = null

    private fun geometrySnapshot(): BooleanArray =
        initialGeometryEnabled ?: runtimeGeometryEnabled.copyOf().also { initialGeometryEnabled = it }

    /** Vrai quand la géométrie [id] est active (un id inconnu compte comme active). */
    fun isGeometryActive(id: Int): Boolean {
        val index = model.geometries.indexOfFirst { it.id == id }
        return index < 0 || index >= runtimeGeometryEnabled.size || runtimeGeometryEnabled[index]
    }

    init {
        // la grille de départ : chaque agent reçoit les valeurs par défaut des propriétés de son type
        for (i in agents.indices) if (agents[i] >= 0) resetPropertyValues(i, agents[i])
        seedSensorMasks()
        rebuildGeometry()
    }

    // ---------------------------------------------------------------- masques des mesures

    /**
     * Le masque d'exécution de [measure] : ses capteurs élémentaires, initialisés depuis le design
     * et modifiables par les modificateurs. Créé à la demande si le modèle a changé depuis la
     * construction du simulateur.
     */
    fun sensorMask(measure: Measure): SensorMask =
        sensorMasks.getOrPut(measure.uuid) {
            SensorMask(simulation.dataSize).also { it.load(measure.designCells(simulation)) }
        }

    /** Indices des capteurs élémentaires de [measure] à cet instant. */
    fun sensorCells(measure: Measure): IntArray = sensorMask(measure).cells

    /** Remet chaque masque à son design : au démarrage et à chaque rewind. */
    private fun seedSensorMasks() {
        sensorMasks.clear()
        for (measure in model.measures) sensorMask(measure)
    }

    // ------------------------------------------------------------- géométries (GEOMETRY.md)

    private fun rebuildGeometry() {
        activeGeometries.clear()
        model.geometries.forEachIndexed { index, geometry ->
            val active = runtimeGeometryEnabled.getOrNull(index) ?: geometry.enabled
            if (active) activeGeometries.add(geometry)
        }
        // prédicats des cibles : analysés une fois ici, jamais dans les boucles de pas
        geometryPredicates = Array(activeGeometries.size) { index ->
            val compiled = mutableMapOf<BoundaryTarget, Expression>()
            for (target in activeGeometries[index].targets) {
                val text = when (target) {
                    is BoundaryTarget.Agent -> target.predicate
                    is BoundaryTarget.Field -> target.predicate
                }
                if (text.isNotBlank()) {
                    runCatching { text.parseExpression() }.getOrNull()?.let { compiled[target] = it }
                }
            }
            compiled
        }
        hasGeometryPredicates = geometryPredicates.any { it.isNotEmpty() }
        cellBoundary = IntArray(simulation.dataSize) { -1 }
        val width = simulation.width
        val height = simulation.height
        // repli ordonné sur les géométries puis leurs formes : ADD donne la case à cette
        // géométrie, SUB la retire du total ; la dernière géométrie de la liste (la plus basse
        // dans l'explorateur) l'emporte là où deux se recouvrent
        activeGeometries.forEachIndexed { index, geometry ->
            for (shape in geometry.shapes) {
                val captured = shape.mode == MeasureShapeMode.ADD
                shape.forEachCell(width, height) { cell ->
                    cellBoundary[cell] = if (captured) index else -1
                }
            }
        }
        // first >= 0 : au moins une case couverte, sans balayer la table dans les boucles chaudes
        hasGeometry = cellBoundary.any { it >= 0 }
    }

    /** Une case-frontière est couverte par une géométrie active. */
    fun isBoundaryCell(cell: Int): Boolean = cell in cellBoundary.indices && cellBoundary[cell] >= 0

    /** Vrai quand la case [cell] est la frontière effective de la géométrie [geometryId]. */
    fun isBoundaryCellOf(cell: Int, geometryId: Int): Boolean {
        if (cell !in cellBoundary.indices) return false
        val index = cellBoundary[cell]
        return index >= 0 && activeGeometries[index].id == geometryId
    }

    /**
     * Vrai quand le type d'agent [entityId] est bloqué sur la case [cell] (case-frontière
     * seulement). [from] est la case où lire l'agent : sa case pour un déplacement ([cell] par
     * défaut), [emptyCell] = vrai pour une création sur une case vide (les valeurs par défaut du
     * type sont alors lues, GEOMETRY.md §3).
     */
    fun boundaryBlocked(cell: Int, entityId: Int, from: Int = cell, emptyCell: Boolean = false): Boolean {
        if (cell !in cellBoundary.indices) return false
        val index = cellBoundary[cell]
        if (index < 0) return false
        val geometry = activeGeometries[index]
        if (!hasGeometryPredicates || geometryPredicates[index].isEmpty()) return geometry.agentBlocked(entityId)
        var blocked = true
        for (target in geometry.targets) {
            if (target !is BoundaryTarget.Agent) continue
            if (target.entity != null && target.entity != entityId) continue
            val holds = target.predicate.isBlank() ||
                predicateHolds(index, target, from, if (emptyCell) entityId else -1)
            // prédicat faux : la ligne s'applique à l'envers (fermé si ouvert, ouvert si fermé) —
            // « fermé si P » est le miroir exact de « ouvert si non P » (GEOMETRY.md §3)
            blocked = if (holds) !target.open else target.open
        }
        return blocked
    }

    /** État du champ [fieldId] sur la case [cell] : null si la case n'est pas une frontière. */
    fun boundaryFieldState(cell: Int, fieldId: Int): Pair<BoundaryFieldMode, Double>? {
        if (cell !in cellBoundary.indices) return null
        val index = cellBoundary[cell]
        if (index < 0) return null
        val geometry = activeGeometries[index]
        geometryFieldOverrides[geometry.id to fieldId]?.let { return it }
        if (!hasGeometryPredicates || geometryPredicates[index].isEmpty()) return geometry.fieldState(fieldId)
        var mode = BoundaryFieldMode.NEUMANN
        var value = 0.0
        for (target in geometry.targets) {
            if (target !is BoundaryTarget.Field) continue
            if (target.field != null && target.field != fieldId) continue
            // prédicat évalué par case ; faux : la ligne s'applique à l'envers — Neumann et
            // transparent échangent, Dirichlet n'a pas de contraire et ne décide pas
            val holds = target.predicate.isBlank() || predicateHolds(index, target, cell, -1)
            if (holds) {
                mode = target.mode
                value = target.value ?: 0.0
            } else when (target.mode) {
                BoundaryFieldMode.NEUMANN -> { mode = BoundaryFieldMode.TRANSPARENT; value = 0.0 }
                BoundaryFieldMode.TRANSPARENT -> { mode = BoundaryFieldMode.NEUMANN; value = 0.0 }
                BoundaryFieldMode.DIRICHLET -> Unit
            }
        }
        return mode to value
    }

    // ------------------------------------------- sélection et presse-papiers des scripts

    /**
     * Sélection et presse-papiers tenus par les modificateurs (MESURES.md §20). Un seul rectangle
     * et un seul presse-papiers pour les deux mondes : `Copy` dans l'un se colle dans l'autre.
     * La vue publie sa propre sélection et son propre presse-papiers ici, pour qu'un modificateur
     * les voie.
     */
    var scriptSelection: CellRect? = null
    var scriptClipboard: GridClipboard? = null

    private fun scriptRect(x1: Int, y1: Int, x2: Int, y2: Int): CellRect {
        val left = minOf(x1, x2).coerceIn(0, maxOf(0, simulation.width - 1))
        val right = maxOf(x1, x2).coerceIn(0, maxOf(0, simulation.width - 1))
        val top = minOf(y1, y2).coerceIn(0, maxOf(0, simulation.height - 1))
        val bottom = maxOf(y1, y2).coerceIn(0, maxOf(0, simulation.height - 1))
        return CellRect(left, top, right - left + 1, bottom - top + 1)
    }

    /** Copie les agents visibles de [rect] : identifiant de entity, -1 pour une case vide ou masquée. */
    private fun copyAgents(rect: CellRect?): GridClipboard? {
        val r = rect ?: return null
        val cells = IntArray(r.width * r.height) { -1 }
        for (row in 0 until r.height) for (column in 0 until r.width) {
            val x = r.x + column
            val y = r.y + row
            if (x !in 0 until simulation.width || y !in 0 until simulation.height) continue
            val id = agents[y * simulation.width + x]
            if (id >= 0 && isEntityVisible(id)) cells[row * r.width + column] = id
        }
        return GridClipboard(r.width, r.height, cells)
    }

    private fun eraseAgents(rect: CellRect?) {
        val r = rect ?: return
        for (row in 0 until r.height) for (column in 0 until r.width) {
            val x = r.x + column
            val y = r.y + row
            if (x !in 0 until simulation.width || y !in 0 until simulation.height) continue
            val slot = y * simulation.width + x
            if (agents[slot] >= 0 && isEntityVisible(agents[slot])) {
                agents[slot] = -1
                ages[slot] = -1
            }
        }
    }

    /**
     * Colle [clip] en (x, y) ; [forcedEntity] impose le type des agents collés (AsAgent), sinon
     * chaque case garde l'identifiant qu'elle porte. `overwrite` efface les cases vides du
     * presse-papiers et remplace les agents en place.
     */
    private fun pasteAgents(clip: GridClipboard?, x: Int, y: Int, overwrite: Boolean, forcedEntity: Int = -1) {
        val c = clip ?: return
        for (row in 0 until c.height) for (column in 0 until c.width) {
            val gx = x + column
            val gy = y + row
            if (gx !in 0 until simulation.width || gy !in 0 until simulation.height) continue
            val slot = gy * simulation.width + gx
            val id = c.cells[row * c.width + column]
            if (id < 0) {
                if (overwrite) {
                    agents[slot] = -1
                    ages[slot] = -1
                }
                continue
            }
            if (agents[slot] >= 0 && !overwrite) continue
            val entityId = if (forcedEntity >= 0) forcedEntity else id
            if (entityForId(entityId) == null) continue
            if (hasGeometry && boundaryBlocked(slot, entityId, emptyCell = true)) continue
            agents[slot] = entityId
            ages[slot] = 0
            resetPropertyValues(slot, entityId)
        }
    }

    /** Les commandes de grille vues par un modificateur s'appliquent aussi dans le noyau. */
    private fun applyCoreGridCommand(command: GridCommand) {
        when (command) {
            is GridCommand.Select -> scriptSelection = scriptRect(command.x1, command.y1, command.x2, command.y2)
            GridCommand.Copy -> scriptClipboard = copyAgents(scriptSelection)
            GridCommand.Cut -> {
                scriptClipboard = copyAgents(scriptSelection)
                eraseAgents(scriptSelection)
            }
            GridCommand.EraseSelection -> eraseAgents(scriptSelection)
            is GridCommand.Paste -> pasteAgents(scriptClipboard, command.x, command.y, command.overwrite)
            is GridCommand.PasteAndFlush -> {
                pasteAgents(scriptClipboard, command.x, command.y, command.overwrite)
                scriptClipboard = null
                scriptSelection = null
            }
            GridCommand.FlushSelection -> {
                scriptClipboard = null
                scriptSelection = null
            }
            GridCommand.Unselect -> scriptSelection = null
            is GridCommand.AllowToricSelection -> toricSelectionOn = command.enabled
            is GridCommand.AllowOverwriting -> overwritingOn = command.enabled
            is GridCommand.Hide -> setEntityHidden(command.entityId, true)
            is GridCommand.Show -> setEntityHidden(command.entityId, false)
            else -> Unit // Rotate/FlipX/FlipY : la vue les applique au presse-papiers
        }
        if (command.dropsSelection) scriptSelection = null
    }

    // ------------------------------------------------------- commandes sur les capteurs

    private fun sensorMaskFor(id: Int): SensorMask? =
        model.measures.firstOrNull { it.id == id }?.let { sensorMask(it) }

    private fun allSensorMasks(): List<SensorMask> = model.measures.map { sensorMask(it) }

    private fun sensorPrint(sensorId: Int?) = sensorId

    private fun sensorEraseRows(sensorId: Int?, rows: List<CellRow>) {
        val masks = if (sensorId == null) allSensorMasks() else listOfNotNull(sensorMaskFor(sensorId))
        if (masks.isEmpty()) return
        forEachShapeCell(rows) { slot -> masks.forEach { it.set(slot, false) } }
    }

    /** `AddSensor(world, [id,] sensor, N[, fill])`. */
    private fun sensorAddWorld(sensorId: Int, count: Int, fill: Boolean) {
        val mask = sensorMaskFor(sensorId) ?: return
        val candidates = ArrayList<Int>()
        forEachShapeCell(worldRows(fill)) { slot -> if (!mask.contains(slot)) candidates.add(slot) }
        repeat(minOf(count, candidates.size)) {
            val slot = candidates.removeAt(random.nextInt(0, candidates.size))
            mask.set(slot, true)
        }
    }

    /** `AddSensor(rect, id, sensor, N, x1, y1, x2, y2[, fill])` : N capteurs tirés au hasard. */
    private fun sensorAddRect(sensorId: Int, count: Int, x1: Int, y1: Int, x2: Int, y2: Int, fill: Boolean) {
        val mask = sensorMaskFor(sensorId) ?: return
        val candidates = ArrayList<Int>()
        forEachShapeCell(rectangleRows(x1, y1, x2, y2, fill)) { slot -> if (!mask.contains(slot)) candidates.add(slot) }
        repeat(minOf(count, candidates.size)) {
            val slot = candidates.removeAt(random.nextInt(0, candidates.size))
            mask.set(slot, true)
        }
    }

    private fun sensorAddCircle(sensorId: Int, count: Int, x: Int, y: Int, radius: Int, fill: Boolean) {
        val mask = sensorMaskFor(sensorId) ?: return
        val candidates = ArrayList<Int>()
        forEachShapeCell(circleRows(x, y, radius, fill)) { slot -> if (!mask.contains(slot)) candidates.add(slot) }
        repeat(minOf(count, candidates.size)) {
            val slot = candidates.removeAt(random.nextInt(0, candidates.size))
            mask.set(slot, true)
        }
    }

    /** `AddSensor(line, id, sensor, N, x1, y1, x2, y2)` : N cases tirées sur la ligne. */
    private fun sensorDrawLine(sensorId: Int, count: Int, x1: Int, y1: Int, x2: Int, y2: Int) {
        val mask = sensorMaskFor(sensorId) ?: return
        val candidates = ArrayList<Int>()
        MeasureShape.Line(x1, y1, x2 - x1, y2 - y1)
            .forEachCell(simulation.width, simulation.height) { slot -> if (!mask.contains(slot)) candidates.add(slot) }
        repeat(minOf(count, candidates.size)) {
            val slot = candidates.removeAt(random.nextInt(0, candidates.size))
            mask.set(slot, true)
        }
    }

    private fun sensorEraseRect(sensorId: Int?, x1: Int, y1: Int, x2: Int, y2: Int, fill: Boolean) =
        sensorEraseRows(sensorId, rectangleRows(x1, y1, x2, y2, fill))

    private fun sensorEraseCircle(sensorId: Int?, x: Int, y: Int, radius: Int, fill: Boolean) =
        sensorEraseRows(sensorId, circleRows(x, y, radius, fill))

    private fun sensorEraseLine(sensorId: Int?, x1: Int, y1: Int, x2: Int, y2: Int) {
        val masks = if (sensorId == null) allSensorMasks() else listOfNotNull(sensorMaskFor(sensorId))
        if (masks.isEmpty()) return
        MeasureShape.Line(x1, y1, x2 - x1, y2 - y1)
            .forEachCell(simulation.width, simulation.height) { slot -> masks.forEach { it.set(slot, false) } }
    }

    private fun sensorErasePoint(sensorId: Int?, x: Int, y: Int) {
        if (x !in 0 until simulation.width || y !in 0 until simulation.height) return
        val slot = y * simulation.width + x
        val masks = if (sensorId == null) allSensorMasks() else listOfNotNull(sensorMaskFor(sensorId))
        masks.forEach { it.set(slot, false) }
    }

    private fun sensorEraseWorld(sensorId: Int, fill: Boolean) {
        val mask = sensorMaskFor(sensorId) ?: return
        forEachShapeCell(worldRows(fill)) { slot -> mask.set(slot, false) }
    }

    /** Copie la sélection en portée capteur : 1 pour une case captée par une mesure, -1 sinon. */
    private fun sensorCopyFromSelection(): GridClipboard? {
        val r = scriptSelection ?: return null
        val masks = allSensorMasks()
        val cells = IntArray(r.width * r.height) { -1 }
        for (row in 0 until r.height) for (column in 0 until r.width) {
            val x = r.x + column
            val y = r.y + row
            if (x !in 0 until simulation.width || y !in 0 until simulation.height) continue
            val slot = y * simulation.width + x
            if (masks.any { it.contains(slot) }) cells[row * r.width + column] = 1
        }
        return GridClipboard(r.width, r.height, cells)
    }

    private fun sensorClearSelection() {
        val r = scriptSelection ?: return
        val masks = allSensorMasks()
        for (row in 0 until r.height) for (column in 0 until r.width) {
            val x = r.x + column
            val y = r.y + row
            if (x !in 0 until simulation.width || y !in 0 until simulation.height) continue
            val slot = y * simulation.width + x
            masks.forEach { it.set(slot, false) }
        }
    }

    /** `Paste(sensor, x, y, overwrite)` : les cases pleines du presse-papiers deviennent capteurs. */
    private fun sensorPaste(sensorId: Int, x: Int, y: Int, overwrite: Boolean) {
        val mask = sensorMaskFor(sensorId) ?: return
        val clip = scriptClipboard ?: return
        for (row in 0 until clip.height) for (column in 0 until clip.width) {
            val gx = x + column
            val gy = y + row
            if (gx !in 0 until simulation.width || gy !in 0 until simulation.height) continue
            val slot = gy * simulation.width + gx
            if (clip.cells[row * clip.width + column] >= 0) mask.set(slot, true)
            else if (overwrite) mask.set(slot, false)
        }
    }

    /**
     * Réglages d'affichage de la vue (grille visible, couleur de fond, saturation minimale) :
     * ils n'influencent pas le moteur, et les modifier ne doit pas reconstruire le simulateur —
     * ce qui remettrait le pas à zéro.
     */
    var displaySettings: SimulationSettings = simulation.settings

    /** Epsilon des inégalités strictes des contraintes de signe, réglable dans les paramètres. */
    var fieldEpsilon: Float = simulation.settings.fieldEpsilon.toFloat().let {
        if (it.isFinite() && it > 0f) it else minField
    }

    /** Projette une valeur dans le domaine et la contrainte de signe du champ [field]. */
    fun projectField(field: Field, value: Float): Float = field.project(value, fieldEpsilon)

    private fun baseValueOf(fieldId: Int): Float =
        model.fields.firstOrNull { it.id == fieldId }?.baseValue() ?: minField

    /** True while [oneStep] is running, so reads use the incremented ages. */
    private var inStep = false

    /**
     * Une condition ou une action lit-elle `age(dx, dy)` ? Recalculé à chaque pas (le modèle peut
     * être édité en cours de route) : la table des âges du voisinage n'est remplie que si besoin.
     */
    private var needsSpatialAges = false

    private val parallelUpdate: Boolean get() = !model.isSequentialUpdate

    /** Ages used for reading during a step (incremented copy in parallel mode). */
    private val readAges: IntArray get() = if (parallelUpdate && inStep) nextAges else ages

    val currentAgents get() = if (step == 0) initialAgents else agents

    val fieldMaxId = model.fields.maxOfOrNull { it.id } ?: 0

    /** Equation systems with their compiled rates and target fields; enabled systems only. */
    private class CompiledEquationSystem(
        val system: EquationSystem,
        val rates: Map<String, Expression>,
        val numericRates: Map<String, NumericProgram?>,
        val initialRates: Map<String, Expression>,
        val targetFields: List<Field>,
    )

    /** Un état scalaire réel d'une EDO d'agent, résolu une fois hors de la boucle chaude. */
    private class OdeDoubleState(
        val program: NumericProgram,
        val store: PropertyStore,
        val positive: Boolean,
        val writeBack: Boolean,
    )

    /** Une équation de champ résolue vers son tableau cible, hors boucle chaude. */
    private class FieldRateState(
        val expression: Expression,
        val program: NumericProgram?,
        val fieldId: Int,
        val array: FloatArray,
    )

    private val compiledEquationSystems: List<CompiledEquationSystem> =
        model.equationSystems.filter { it.enabled }.mapNotNull { system ->
            runCatching {
                val targetFields = when (system.kind) {
                    SYSTEM_KIND_FIELD, SYSTEM_KIND_FORMULA, SYSTEM_KIND_KERNEL ->
                        system.target.fields.mapNotNull { model.fieldForId(it) }
                    else -> emptyList()
                }
                val rates = if (system.kind == SYSTEM_KIND_KERNEL) emptyMap() else system.compiledRates(model)
                val numericRates = if (system.kind == SYSTEM_KIND_KERNEL) emptyMap() else {
                    rates.mapValues { (_, expression) ->
                        runCatching { compileNumericProgram(expression, model, propertyStores) }.getOrNull()
                    }
                }
                val initialRates = if (system.kind == SYSTEM_KIND_ODE || system.initial.isEmpty()) emptyMap() else {
                    system.initial.mapNotNull { (name, expression) ->
                        runCatching {
                            name to system.transformedRate(SystemEquation(name, expression), model).parseExpression()
                        }.getOrNull()
                    }.toMap()
                }
                CompiledEquationSystem(system, rates, numericRates, initialRates, targetFields)
            }.getOrNull()
        }

    /** Vrai quand une équation ou une condition initiale lit les comptes de voisins de la case. */
    private val equationUsesCellCounts: Boolean = compiledEquationSystems.any { compiled ->
        (compiled.rates.values + compiled.initialRates.values).any { expression ->
            expression.containsFunctionCall("count") ||
                expression.containsFunctionCall("countEmpty") ||
                expression.containsFunctionCall("onAgent") ||
                expression.neighbourSetUsed()
        }
    }

    /** Comptes de voisins réutilisés par les systèmes d'équations (évaluation séquentielle). */
    private val equationNeighbourCounts = NeighbourCounts()

    /** Coordonnées de chaque case, précalculées une fois pour les systèmes d'équations. */
    private val cellXs: IntArray = IntArray(simulation.dataSize) { index ->
        val z = if (simulation.depth > 1) index / simulation.levelSize else 0
        val rest = index - z * simulation.levelSize
        rest % simulation.width
    }
    private val cellYs: IntArray = IntArray(simulation.dataSize) { index ->
        val z = if (simulation.depth > 1) index / simulation.levelSize else 0
        val rest = index - z * simulation.levelSize
        rest / simulation.width
    }
    private val cellZs: IntArray = IntArray(simulation.dataSize) { index ->
        if (simulation.depth > 1) index / simulation.levelSize else 0
    }

    /** Fields whose built-in diffusion/decay/formula is skipped because an equation system owns them. */
    private val solverOwnedFieldIds: Set<Int> =
        compiledEquationSystems.filter {
            it.system.kind == SYSTEM_KIND_FIELD || it.system.kind == SYSTEM_KIND_KERNEL
        }.flatMap { compiled -> compiled.targetFields.map { it.id } }.toSet()

    val fields get() = if (currentFields) fields1 else fields2

    val nextFields get() = if (!currentFields) fields1 else fields2

    fun field(id: Int) = fields[id] ?: emptyFloatArray

    private var currentFields: Boolean = true

    /** Raster initial dessiné, chargé depuis [Simulation.fieldInitial] et tenu à jour par la vue. */
    private val fieldInitialCells: MutableMap<Int, MutableMap<Int, Float>> = mutableMapOf()

    private val fields1: Map<Int, FloatArray> =
        model.fields.associate { field -> field.id to FloatArray(simulation.agents.size) { field.baseValue() } }

    private val fields2: Map<Int, FloatArray> =
        model.fields.associate { field -> field.id to FloatArray(simulation.agents.size) { field.baseValue() } }

    init {
        loadInitialFieldCells(simulation.fieldInitial)
        applyInitialFieldPreview()
    }

    /** Charge un raster depuis le modèle, en ignorant les champs inconnus et les index hors grille. */
    private fun loadInitialFieldCells(entries: List<FieldInitialCells>) {
        fieldInitialCells.clear()
        val known = model.fields.map { it.id }.toSet()
        for (entry in entries) {
            if (entry.fieldId !in known) continue
            val field = model.fields.firstOrNull { it.id == entry.fieldId } ?: continue
            val cells = mutableMapOf<Int, Float>()
            for ((index, value) in entry.cells) {
                if (index in 0 until simulation.dataSize) cells[index] = projectField(field, value)
            }
            if (cells.isNotEmpty()) fieldInitialCells[entry.fieldId] = cells
        }
    }

    /** Applique le raster dessiné au tableau courant : aperçu au pas 0, valeurs initiales. */
    private fun applyInitialFieldPreview() {
        for ((fieldId, cells) in fieldInitialCells) {
            val array = fields[fieldId] ?: continue
            val field = model.fields.firstOrNull { it.id == fieldId } ?: continue
            for ((index, value) in cells) {
                if (index in array.indices) array[index] = projectField(field, value)
            }
        }
    }

    private fun applyInitialFieldOverrides() = applyInitialFieldPreview()

    /**
     * Peint une case de l'état initial. Au pas 0, la valeur est aussi visible tout de suite dans
     * le champ courant ; plus tard, seule la condition initiale est modifiée (visible au rewind).
     */
    fun setInitialFieldValue(fieldId: Int, index: Int, value: Float) {
        val array = fields[fieldId] ?: return
        val field = model.fields.firstOrNull { it.id == fieldId } ?: return
        if (index !in array.indices) return
        val clamped = projectField(field, value)
        fieldInitialCells.getOrPut(fieldId) { mutableMapOf() }[index] = clamped
        if (step == 0) array[index] = clamped
    }

    /** Valeur initiale de base d'une case : surcharge dessinée, ou valeur neutre du champ. */
    fun initialFieldBaseValue(fieldId: Int, index: Int): Float =
        fieldInitialCells[fieldId]?.get(index) ?: baseValueOf(fieldId)

    /** Peint une case du champ courant, sans toucher au modèle ni au raster initial. */
    fun setCurrentFieldValue(fieldId: Int, index: Int, value: Float) {
        val array = fields[fieldId] ?: return
        val field = model.fields.firstOrNull { it.id == fieldId } ?: return
        if (index in array.indices) array[index] = projectField(field, value)
    }

    /** Remet un champ courant à sa valeur neutre, sans toucher au raster initial. */
    fun clearCurrentField(fieldId: Int) {
        fields[fieldId]?.fill(baseValueOf(fieldId))
    }

    /** Efface le raster initial dessiné d'un champ ; le champ courant est remis à sa valeur neutre au pas 0. */
    fun clearInitialField(fieldId: Int) {
        fieldInitialCells.remove(fieldId)
        if (step == 0) fields[fieldId]?.fill(baseValueOf(fieldId))
    }

    /** Instantané sérialisable du raster initial dessiné, dans l'ordre des champs du modèle. */
    fun fieldInitialSnapshot(): List<FieldInitialCells> {
        val result = mutableListOf<FieldInitialCells>()
        for (field in model.fields) {
            val cells = fieldInitialCells[field.id] ?: continue
            if (cells.isEmpty()) continue
            val ordered = LinkedHashMap<Int, Float>()
            for (index in cells.keys.sorted()) ordered[index] = cells.getValue(index)
            result.add(FieldInitialCells(field.id, ordered))
        }
        return result
    }

    /** Remplace le raster initial en mémoire (chargement, undo, autre vue) ; au pas 0, l'aperçu suit. */
    fun updateInitialFieldCells(entries: List<FieldInitialCells>) {
        loadInitialFieldCells(entries)
        if (step == 0) {
            fields.forEach { (id, array) -> array.fill(baseValueOf(id)) }
            applyInitialFieldPreview()
        }
    }

    private val expressionEvaluator = createEvaluator(this)

    private val evaluators: Map<Int, FieldEvaluator> = createFieldEvaluators(expressionEvaluator)

    /** True when at least one field formula uses the count() function. */
    private val fieldsRequireCount: Boolean =
        evaluators.values.filterIsInstance<FormulaFieldEvaluator>().any { it.usesCount }

    /** Per-thread evaluation context. Evaluators are stateful (position, step, current),
     *  so each parallel worker needs its own. */
    private inner class ThreadContext(
        val evaluator: NetbioDynEvaluator,
        val evaluators: Map<Int, FieldEvaluator>
    ) {
        /** Cell description reused by every cell of this thread. */
        val cell: CellContext = CellContext(this@Simulator)

        /**
         * Évaluateur de champ par slot : évite un accès `Map` par case et par champ. La table
         * est **par contexte**, car chaque thread a ses propres évaluateurs : un
         * `FormulaFieldEvaluator` porte l'état (x, y, comptes de voisins) et ne se partage pas.
         */
        val fieldEvaluators: Array<FieldEvaluator?> =
            Array(model.fields.size) { evaluators[model.fields[it].id] }

        /** Contexte numérique de ce thread pour les conditions de comportement compilées. */
        val numericContext = BehaviourNumericContext()
    }

    private val mainContext = ThreadContext(expressionEvaluator, evaluators)

    private val threadContexts: MutableList<ThreadContext> = mutableListOf()

    /** Set by the Pause() meta-action: the run loop stops after the current step. */
    var pauseRequested: Boolean = false
        private set

    /**
     * Duration in seconds asked by the `Pause(t)` meta-action, 0 for the indefinite `Pause()`.
     *
     * Two timed pauses in the same step do not add up: the longest one wins, so that the loop
     * never shortens a pause the model asked for.
     */
    var pauseDurationSeconds: Double = 0.0
        private set

    /**
     * Number of Pause() meta-actions executed by a simulation modifier and not shown yet.
     *
     * A modifier pauses the simulation behind the reader's back: the view reads this counter
     * (and [consumeModifierPauseRequest]) to add a WARNING line to the journal saying that the
     * pause came from the model, not from the Stop button. It is not a control request: it says
     * *who* paused the simulation, the loop only needs [pauseRequested].
     */
    var modifierPauseCount: Int = 0
        private set

    /**
     * Returns the number of pauses asked by a modifier and resets the counter: called by the
     * view once it has written the journal line, so that a single pause is reported once.
     */
    fun consumeModifierPauseRequest(): Int {
        val count = modifierPauseCount
        modifierPauseCount = 0
        return count
    }

    /**
     * Number of `Capture()` meta-actions executed by a simulation modifier and not taken yet.
     *
     * The core never renders anything: it only counts the requests, and the view reads this
     * counter (and [consumeCaptureRequest]) after the step to encode the simulation canvas and
     * write the picture. The image is therefore the complete frame of the step that asked for it,
     * and the name carries the step counter displayed for that frame.
     */
    var captureRequestCount: Int = 0
        private set

    /**
     * Returns the number of captures asked by a modifier and resets the counter: called by the
     * view once the picture of the step is taken, so that a single `Capture()` is served once.
     */
    fun consumeCaptureRequest(): Int {
        val count = captureRequestCount
        captureRequestCount = 0
        return count
    }

    /** Demandes d'écriture d'export (identifiants) émises par la méta-action `WriteExport(id)`. */
    private val exportWriteRequests = mutableListOf<Int>()

    /** Retourne les identifiants d'exports à écrire, puis vide la file. */
    fun consumeExportWriteRequests(): List<Int> {
        if (exportWriteRequests.isEmpty()) return emptyList()
        val requests = exportWriteRequests.toList()
        exportWriteRequests.clear()
        return requests
    }

    /** Extra steps asked by RunOneStep() / RunNStep(N); 0 when none (the loop then pauses). */
    var stepsRequested: Int = 0
        private set

    /** Set by the Rewind() meta-action: back to the initial state, without restarting. */
    var rewindRequested: Boolean = false
        private set

    /** Set by the Restart() meta-action: back to the initial state, then the run resumes. */
    var restartRequested: Boolean = false
        private set

    /** Clears the pause request once the run loop has stopped. */
    fun clearPauseRequest() {
        pauseRequested = false
        pauseDurationSeconds = 0.0
    }

    /** Drops every pending control request: a rewind cancels what the step had asked for. */
    private fun clearControlRequests() {
        pauseRequested = false
        pauseDurationSeconds = 0.0
        stepsRequested = 0
        rewindRequested = false
        restartRequested = false
    }

    /**
     * Returns the control requests emitted during the last step and clears them: called once
     * per step by the run loop (see [SimulationLoop]).
     */
    fun consumeControlRequests(): SimulationControlRequests {
        val requests = SimulationControlRequests(
            pause = pauseRequested, steps = stepsRequested,
            rewind = rewindRequested, restart = restartRequested,
            pauseSeconds = pauseDurationSeconds
        )
        clearControlRequests()
        return requests
    }

    /**
     * Grid commands (selection, clipboard, agent visibility) queued by the meta-actions during
     * the last step. The core does not know the view, which owns the selection and the
     * clipboard: the view drains this list at the end of the step and applies the commands in
     * order, with the same code as the manual edition.
     */
    private val gridCommands = mutableListOf<GridCommand>()

    /** Pending grid commands, in the order the formula asked for them (read-only view). */
    val pendingGridCommands: List<GridCommand> get() = gridCommands

    /** Returns the pending grid commands and empties the queue: called once per step by the view. */
    fun drainGridCommands(): List<GridCommand> {
        if (gridCommands.isEmpty()) return emptyList()
        val drained = gridCommands.toList()
        gridCommands.clear()
        return drained
    }

    // ------------------------------------------------------------ edition state
    //
    // The switches and the visibility of the agents live in the view, which owns them. The core
    // keeps this mirror so that the state tests of a modifier condition (IsToricSelectionOn,
    // IsOverwritingOn, IsVisible) can answer, and so that AllowToricSelection/AllowOverwriting
    // can change the view. The view writes it when its widgets change and reads it back after
    // each step; the defaults below are those of a fresh view, so nothing moves unless asked.

    /** True when the "Toric ?" switch of the edit bar is on (paste folded on the opposite side). */
    var toricSelectionOn: Boolean = false

    /** True when the "Overwrite ?" switch of the edit bar is on (paste replaces the agents). */
    var overwritingOn: Boolean = false

    /**
     * Ids of the entity types hidden in the simulation view, empty by default: every entity is
     * visible. It mirrors `page.appContext.hiddenEntityIds` in the web client.
     */
    var hiddenEntities: Set<Int> = emptySet()

    /** True when the agents of type [entityId] are visible in the simulation view. */
    fun isEntityVisible(entityId: Int): Boolean = entityId !in hiddenEntities

    /**
     * Ids of the fields turned off at run time by `Set(F, id, OFF)`, empty by default: every
     * field is active. An inactive field is frozen — no production, no diffusion, no decay —
     * and keeps the values it had when it was turned off.
     */
    var inactiveFields: Set<Int> = emptySet()
        private set

    /** True when the field [fieldId] is updated at each step (an unknown id counts as active). */
    fun isFieldActive(fieldId: Int): Boolean = fieldId !in inactiveFields

    /** Shows or hides the agents of type [entityId] (the view repaints and updates its switches). */
    fun setEntityHidden(entityId: Int, hidden: Boolean) {
        // unknown id: ignored, like the view does (the model may have changed since the formula).
        // The model lookup is used on purpose: the fast entity array has no upper bound guard.
        if (model.entityForId(entityId) == null) return
        hiddenEntities = if (hidden) hiddenEntities + entityId else hiddenEntities - entityId
    }

    /** Activation state at run time, initialised from the model and changed by Set(B, id, ON|OFF). */
    private val runtimeEnabled: BooleanArray by lazy { BooleanArray(allBehaviours.size) { allBehaviours[it].enabled } }

    /** Activation state at the start of the run, restored by [reset] (rewind). */
    private var initialEnabled: BooleanArray? = null

    /** Snapshot of the activation taken before the very first step. */
    private fun activationSnapshot(): BooleanArray =
        initialEnabled ?: runtimeEnabled.copyOf().also { initialEnabled = it }

    /** Run time activation of the simulation modifiers, changed by Set(M, id, ON|OFF). */
    private val runtimeModifierEnabled: BooleanArray by lazy {
        BooleanArray(model.modifiers.size) { model.modifiers[it].enabled }
    }

    private var initialModifierEnabled: BooleanArray? = null

    private fun modifierSnapshot(): BooleanArray =
        initialModifierEnabled ?: runtimeModifierEnabled.copyOf().also { initialModifierEnabled = it }

    /** État d'activation des mesures à l'exécution, changé par `Set(S, id, ON|OFF)`. */
    private val runtimeMeasureEnabled: BooleanArray by lazy {
        BooleanArray(model.measures.size) { model.measures[it].enabled }
    }

    private var initialMeasureEnabled: BooleanArray? = null

    private fun measureSnapshot(): BooleanArray =
        initialMeasureEnabled ?: runtimeMeasureEnabled.copyOf().also { initialMeasureEnabled = it }

    /** État d'activation des exports à l'exécution, changé par `Set(X, id, ON|OFF)`. */
    private val runtimeExportEnabled: BooleanArray by lazy {
        BooleanArray(model.exports.size) { model.exports[it].enabled }
    }

    private var initialExportEnabled: BooleanArray? = null

    private fun exportSnapshot(): BooleanArray =
        initialExportEnabled ?: runtimeExportEnabled.copyOf().also { initialExportEnabled = it }

    /** Vrai quand l'export [id] échantillonne ses lignes (un id inconnu compte comme actif). */
    fun isExportActive(id: Int): Boolean {
        val index = model.exports.indexOfFirst { it.id == id }
        return index < 0 || index >= runtimeExportEnabled.size || runtimeExportEnabled[index]
    }

    /** Vrai quand la mesure [id] est échantillonnée (un id inconnu compte comme active). */
    fun isMeasureActive(id: Int): Boolean {
        val index = model.measures.indexOfFirst { it.id == id }
        return index < 0 || index >= runtimeMeasureEnabled.size || runtimeMeasureEnabled[index]
    }

    /** Run time activation of the modifier with that id (true when the id is unknown). */
    fun isModifierUsed(id: Int): Boolean {
        val index = model.modifiers.indexOfFirst { it.id == id }
        return index < 0 || runtimeModifierEnabled[index]
    }

    /** Behaviours that already executed their meta-actions during the current step. */
    private val metaActionsDone = HashSet<Behaviour>()

    /** True when a simulation modifier changed the state during the last step. */
    var modifiersChanged: Boolean = false
        private set

    /** True when Set(B, id, ON|OFF) changed the runtime state since the last check. */
    var activationChanged: Boolean = false
        private set

    fun clearActivationChanged() {
        activationChanged = false
    }

    /** Runtime activation of the behaviour with that id (true when the id is unknown). */
    fun isRuntimeEnabled(id: Int): Boolean {
        val index = behaviourIndexForId(id)
        return index < 0 || runtimeEnabled[index]
    }

    private fun behaviourIndexForId(id: Int): Int = allBehaviours.indexOfFirst { it.id == id }

    /** Activates or inactivates the element [id] of [target]; no effect when already in that state. */
    private fun setActivation(id: Int, target: ActivationTarget, active: Boolean) {
        when (target) {
            ActivationTarget.Behaviour -> {
                val index = behaviourIndexForId(id)
                if (index >= 0 && runtimeEnabled[index] != active) {
                    runtimeEnabled[index] = active
                    activationChanged = true
                }
            }
            ActivationTarget.Modifier -> {
                val index = model.modifiers.indexOfFirst { it.id == id }
                if (index >= 0 && index < runtimeModifierEnabled.size && runtimeModifierEnabled[index] != active) {
                    runtimeModifierEnabled[index] = active
                    activationChanged = true
                }
            }
            ActivationTarget.Field -> {
                // unknown field: ignored, like the view does with an unknown identifier
                val known = model.fields.any { it.id == id }
                if (known && (id in inactiveFields) == active) {
                    inactiveFields = if (active) inactiveFields - id else inactiveFields + id
                    activationChanged = true
                }
            }
            ActivationTarget.Sensor -> {
                // éteindre une mesure arrête son échantillonnage, pas l'édition de son masque
                val index = model.measures.indexOfFirst { it.id == id }
                if (index >= 0 && index < runtimeMeasureEnabled.size && runtimeMeasureEnabled[index] != active) {
                    runtimeMeasureEnabled[index] = active
                    activationChanged = true
                }
            }
            ActivationTarget.Geometry -> {
                // éteindre une géométrie rend ses cases au domaine : la table est reconstruite
                val index = model.geometries.indexOfFirst { it.id == id }
                if (index >= 0 && index < runtimeGeometryEnabled.size && runtimeGeometryEnabled[index] != active) {
                    runtimeGeometryEnabled[index] = active
                    rebuildGeometry()
                    activationChanged = true
                }
            }
            ActivationTarget.Export -> {
                val index = model.exports.indexOfFirst { it.id == id }
                if (index >= 0 && index < runtimeExportEnabled.size && runtimeExportEnabled[index] != active) {
                    runtimeExportEnabled[index] = active
                    activationChanged = true
                }
            }
        }
    }

    /** True for the actions that act on the simulation as a whole rather than on one cell. */
    // la classification vit dans actions.kt : elle sert aussi à refuser une méta-action
    // dans la formule d'un comportement
    private fun isMetaAction(action: Action): Boolean = com.centyllion.model.isMetaAction(action)

    /** Draws a line of agents from (x1, y1) to (x2, y2), on the empty cells only. */
    private fun drawLine(entityId: Int, x1: Int, y1: Int, x2: Int, y2: Int) {
        val startX = x1.coerceIn(0, simulation.width - 1)
        val startY = y1.coerceIn(0, simulation.height - 1)
        val endX = x2.coerceIn(0, simulation.width - 1)
        val endY = y2.coerceIn(0, simulation.height - 1)
        val deltaX = if (endX > startX) endX - startX else startX - endX
        val deltaY = if (endY > startY) endY - startY else startY - endY
        val negativeDeltaY = -deltaY
        val stepX = if (startX < endX) 1 else -1
        val stepY = if (startY < endY) 1 else -1
        var x = startX
        var y = startY
        var error = deltaX + negativeDeltaY
        while (true) {
            val slot = y * simulation.width + x
            if (agents[slot] < 0) {
                agents[slot] = entityId
                ages[slot] = 0
            }
            if (x == endX && y == endY) break
            val doubled = 2 * error
            if (doubled >= negativeDeltaY) {
                error += negativeDeltaY
                x += stepX
            }
            if (doubled <= deltaX) {
                error += deltaX
                y += stepY
            }
        }
    }

    /**
     * Calls [block] with the slot of every cell of these shape runs, skipping the cells that
     * fall outside the grid.
     *
     * The shapes come from [rectangleRows] and [circleRows], the only definitions of the
     * rectangle and of the disc of the application: the outline of an action is then, by
     * construction, the border of the area its filled form covers.
     */
    private fun forEachShapeCell(rows: List<CellRow>, block: (Int) -> Unit) {
        val width = simulation.width
        rows.forEachCell(width, simulation.height) { x, y -> block(y * width + x) }
    }

    /** Forme `world` : tout le monde si [fill], son contour sinon ; les cases hors grille sont perdues. */
    private fun worldRows(fill: Boolean): List<CellRow> =
        rectangleRows(0, 0, simulation.width - 1, simulation.height - 1, fill)

    /** True for the implicit world 0; a later layer will be matched once the model carries layers. */
    private fun worldMatches(worldId: Expression?, evaluator: NetbioDynEvaluator): Boolean =
        (worldId?.evalInt(evaluator) ?: 0) == 0

    /** Collector reused by the sequential path (no map, no per-step allocation). */
    private val sequentialCollector = FastCollector(simulation.dataSize)

    private var parallelExecutor: ParallelExecutor? = null
    private var parallelExecutorThreads: Int = 0

    private fun createFieldEvaluators(evaluator: NetbioDynEvaluator): Map<Int, FieldEvaluator> =
        model.fields.associate { field ->
            val formula = field.formula
            field.id to when {
                formula.isBlank() -> SimpleFieldEvaluator
                formula.trim() == "current" -> SimpleFieldEvaluator
                validateFormula(formula, variables = model.variables) != null -> SimpleFieldEvaluator
                else -> FormulaFieldEvaluator(field, formula, evaluator)
            }
        }

    private fun ensureThreadContexts(count: Int) {
        while (threadContexts.size < count) {
            val evaluator = createEvaluator(this)
            threadContexts.add(ThreadContext(evaluator, createFieldEvaluators(evaluator)))
        }
    }

    private fun executorFor(threads: Int): ParallelExecutor {
        val current = parallelExecutor
        if (current == null || parallelExecutorThreads != threads) {
            current?.close()
            val created = ParallelExecutor(threads)
            parallelExecutor = created
            parallelExecutorThreads = threads
            return created
        }
        return current
    }

    val entityCountHistory: Map<Entity, MutableList<Int>> = entitiesCounts().let { counts ->
        model.entities.associateWith { mutableListOf(counts[it.id] ?: 0) }
    }

    val fieldAmountHistory: Map<Field, MutableList<Float>> = fieldAmounts().let { amounts ->
        model.fields.associateWith { mutableListOf(amounts[it.id] ?: 0f) }
    }

    var step = 0

    /**
     * Comportements engendrés déjà présents dans le modèle : les proxies correspondants ne
     * sont plus ajoutés en douce par le moteur (sans cela, un déplacement ou une demi-vie
     * explicite serait exécuté deux fois).
     */
    private val explicitProxyBehaviours = model.behaviours.mapNotNull { it.entityProxy }.toSet()

    private val allBehaviours = model.behaviours + model.entities
        .filter { EntityProxyBehaviour(it.id, EntityProxyKind.MOVEMENT) !in explicitProxyBehaviours }
        .mapNotNull { it.moveBehaviour() }

    private val speeds = allBehaviours.associateWith { it.probability }.toMutableMap()

    /** Programmes numériques des conditions de comportement, alignés sur [allBehaviours]. */
    private val behaviourPrograms: Array<NumericProgram?> = Array(allBehaviours.size) { index ->
        val formula = allBehaviours[index].formula
        if (formula.isBlank()) null else runCatching {
            val parsed = formula.parseExpression()
            if (parsed.containsCurrentVariable()) null
            else compileNumericProgram(parsed, model, propertyStores)
        }.getOrNull()
    }

    private val reactiveEntities = allBehaviours.mapNotNull { model.entityForId(it.mainReactiveId) }.toSet()

    // Caches an array of Entity placed with their id for fast entity resolution
    private val entityIdArray = Array((model.entities.maxOfOrNull { it.id } ?: -1) + 1)
        { id -> model.entities.find { it.id == id } }

    fun entityForId(id: Int): Entity? = if (id < 0) null else entityIdArray[id]

    // Flat slots for the per-step counters: entity and field ids are not necessarily
    // contiguous, and hashing a data class per cell was a major cost.
    private val entitySlot: IntArray = IntArray((model.entities.maxOfOrNull { it.id } ?: -1) + 1) { -1 }
    private val fieldSlot: IntArray = IntArray(fieldMaxId + 1) { -1 }

    /** Speeds indexed like [allBehaviours], to avoid a hash lookup per cell. */
    private val speedOf: DoubleArray = DoubleArray(allBehaviours.size) { allBehaviours[it].probability }

    /** Behaviour indexes per agent type: slot 0 = empty cells (mainReactiveId == -1),
     *  slot `entityId + 1` = behaviours reacting on that entity. */
    /**
     * Diffusion : les trois tables ci-dessous remplacent des calculs refaits à chaque case, à
     * chaque champ et à chaque pas — `moveIndex` (deux divisions et deux modulos par voisin),
     * `crossesBorder` et deux accès `Map` pour la perméabilité.
     */
    /** Rang d'une [Direction] dans [CellContext.DIRECTIONS], pour indexer la table de voisins. */
    private val directionSlot: IntArray = IntArray(Direction.entries.size) { index ->
        CellContext.DIRECTIONS.indexOf(Direction.entries[index])
    }

    /**
     * Parois changées par les méta-actions `SetBoundary`, par identifiant d'élément. Une entrée
     * absente signifie « la paroi du modèle » : rien n'est copié, rien n'est modifié dans le
     * modèle affiché par l'éditeur, et un rembobinage repart des valeurs du modèle.
     */
    private val entityWallOverrides = HashMap<Int, BoundaryConditions>()
    private val behaviourWallOverrides = HashMap<Int, BoundaryConditions>()
    private val fieldWallOverrides = HashMap<Int, FieldWalls>()

    /** Parois effectives d'un agent : celles changées par une méta-action, sinon celles du modèle. */
    fun boundaryOf(entity: Entity): BoundaryConditions =
        entityWallOverrides[entity.id] ?: entity.boundaryConditions

    /** Parois effectives d'un comportement (visibilité de son voisinage). */
    fun boundaryOf(behaviour: Behaviour): BoundaryConditions =
        behaviourWallOverrides[behaviour.id] ?: behaviour.boundaryConditions

    /** Parois effectives d'un champ : celles changées par une méta-action, sinon celles du modèle. */
    fun wallsOf(field: Field): FieldWalls = fieldWallOverrides[field.id] ?: field.effectiveWalls

    /**
     * État effectif d'une paroi, pour les getters `GetBoundaryType` : N (fermée), T (torique)
     * ou D (valeur imposée, champs seulement). `null` quand l'élément n'existe pas.
     */
    fun boundaryMode(kind: BoundaryKind, id: Int, side: BoundarySide): BoundaryMode? = when (kind) {
        BoundaryKind.Agent -> model.entityForId(id)?.let {
            if (boundaryOf(it).isOpen(side.index)) BoundaryMode.Toric else BoundaryMode.Neumann
        }
        BoundaryKind.Behaviour -> model.behaviours.firstOrNull { it.id == id }?.let {
            if (boundaryOf(it).isOpen(side.index)) BoundaryMode.Toric else BoundaryMode.Neumann
        }
        BoundaryKind.Field -> model.fields.firstOrNull { it.id == id }?.let {
            when (wallsOf(it).state(side.index)) {
                FieldWallState.NEUMANN -> BoundaryMode.Neumann
                FieldWallState.TORIC -> BoundaryMode.Toric
                FieldWallState.DIRICHLET -> BoundaryMode.Dirichlet
            }
        }
    }

    /** Valeur imposée d'une paroi de champ, 0 quand la paroi n'est pas de Dirichlet. */
    fun boundaryValue(fieldId: Int, side: BoundarySide): Float =
        model.fields.firstOrNull { it.id == fieldId }?.let { wallsOf(it).value(side.index) } ?: 0f

    /** Vrai dès qu'une méta-action a changé une paroi : seules ces simulations relisent les bords. */
    val hasBoundaryOverrides: Boolean
        get() = entityWallOverrides.isNotEmpty() || behaviourWallOverrides.isNotEmpty() ||
                fieldWallOverrides.isNotEmpty()

    /** Vrai dès qu'un champ a une paroi non torique : seules ces simulations paient les bords. */
    private val hasNonToricField: Boolean = model.fields.any { it.hasCustomWalls }

    /** Paroi traversée par chacune des huit directions depuis la case courante (-1 = aucune). */
    private val wallOfDirection: IntArray = IntArray(CellContext.DIRECTIONS.size) { -1 }

    /** Identifiants de entities sur une ligne de [permeability]. */
    private val entityStride: Int = (model.entities.maxOfOrNull { it.id } ?: -1) + 1

    /** Perméabilité entity × champ, 1 par défaut : plus d'accès `Map` par voisin et par champ. */
    private val permeability: FloatArray =
        FloatArray(model.fields.size * entityStride) { 1f }.also { table ->
            for (slot in model.fields.indices) {
                val fieldId = model.fields[slot].id
                for (entity in model.entities) {
                    val value = entity.fieldPermeable[fieldId] ?: continue
                    table[slot * entityStride + entity.id] = value
                }
            }
        }

    /** Production d'un entity pour un champ, en table dense — 0 par défaut. */
    private val entityFieldProduction: FloatArray =
        FloatArray(model.fields.size * entityStride).also { table ->
            for (slot in model.fields.indices) {
                val fieldId = model.fields[slot].id
                for (entity in model.entities) {
                    val value = entity.fieldProductions[fieldId] ?: continue
                    table[slot * entityStride + entity.id] = value
                }
            }
        }

    /** Perméabilité du voisin [index] pour le champ du slot [slot] : 1 quand la case est vide. */
    private fun permeabilityAt(slot: Int, index: Int): Float {
        val id = currentAgents[index]
        return if (id < 0) 1f else permeability[slot * entityStride + id]
    }

    /** Neighbour table: index of the eight neighbours of each cell, computed once.
     *  Directions follow [CellContext.DIRECTIONS]; wrapping is applied here, the
     *  non-toric walls are still checked with `crossesBorder` where they matter. */
    private val neighbourIndex: IntArray = IntArray(simulation.dataSize * CellContext.DIRECTIONS.size)

    /**
     * Comportements dont le réactif principal est [ANY_AGENT] : ils s'appliquent à tout agent,
     * quel que soit son type. Ils sont ajoutés à chaque case occupée, jamais aux cases vides —
     * « any agent » désigne un agent, pas une case libre.
     */
    private val wildcardBehaviours: IntArray =
        allBehaviours.indices.filter { allBehaviours[it].mainReactiveId == ANY_AGENT }.toIntArray()

    private val behaviourIndexes: Array<IntArray> =
        Array((model.entities.maxOfOrNull { it.id } ?: -1) + 2) { slot ->
            val entityId = slot - 1
            val own = allBehaviours.indices.filter { allBehaviours[it].mainReactiveId == entityId }
            // ordre d'indices croissant : deux exécutions du même modèle appliquent les
            // comportements dans le même ordre
            if (entityId < 0 || wildcardBehaviours.isEmpty()) own.sorted().toIntArray()
            else (own + wildcardBehaviours.toList()).sorted().toIntArray()
        }

    init {
        model.entities.forEachIndexed { slot, entity -> entitySlot[entity.id] = slot }
        model.fields.forEachIndexed { slot, field -> fieldSlot[field.id] = slot }
        for (i in 0 until simulation.dataSize) {
            val base = i * CellContext.DIRECTIONS.size
            for (k in CellContext.DIRECTIONS.indices) {
                neighbourIndex[base + k] = simulation.moveIndex(i, CellContext.DIRECTIONS[k])
            }
        }
    }

    fun entityAtIndex(index: Int): Entity? {
        val id = idAtIndex(index)
        return if (id < 0) null else entityIdArray[id]
    }

    fun lastEntitiesCount(): Map<Entity, Int> =
        entityCountHistory.map { it.key to it.value.last() }.toMap()

    fun lastFieldAmount(): Map<Field, Float> =
        fieldAmountHistory.map { it.key to it.value.last() }.toMap()

    fun getSpeed(behaviour: Behaviour) = speeds[behaviour] ?: 0.0

    fun setSpeed(behaviour: Behaviour, speed: Double) {
        speeds[behaviour] = speed
        val index = allBehaviours.indexOf(behaviour)
        if (index >= 0) speedOf[index] = speed
    }

    /** Executes one step and returns the applied behaviours and the dead indexes. */
    fun oneStep(): Pair<Collection<ApplicableBehavior>, Collection<Int>> {
        // the rewind state must be captured before any Set(B|M, id, ON|OFF) runs
        activationSnapshot()
        modifierSnapshot()
        measureSnapshot()
        geometrySnapshot()
        exportSnapshot()
        // The step is counted before anything is computed: the state this call leaves behind is
        // the state of step [step]. A formula reading `step` — a behaviour condition, a field
        // formula, a modifier — describes the step being computed, not the one before it.
        step += 1
        // a formula may be edited between two steps: the ages of the neighbourhood are only
        // gathered when a behaviour condition or action reads `age(dx, dy)`
        needsSpatialAges = model.behaviours.any { "age(" in it.formula || "age(" in it.actions }

        // The modifiers of the step act before its behaviours: their actions (agents, fields,
        // activation) belong to the state the step reads, instead of landing after the pass and
        // being seen only by the next one. Their condition is evaluated on the state left by the
        // previous step, which is the state at the beginning of this one.
        modifiersChanged = false
        // a command belongs to one step: a view that did not drain the previous queue (a UI
        // without grid edition, for instance) must not accumulate it forever
        gridCommands.clear()
        // likewise, a control request belongs to the step that emitted it
        clearControlRequests()
        applyModifiers()

        // In parallel mode, prepare the next-state buffers and pre-increment ages
        // so that all behaviours are computed from the state at the start of the step.
        if (parallelUpdate) {
            agents.copyInto(nextAgents)
            ages.copyInto(nextAges)
            propertyStores.values.forEach { it.copyToNext() }
            for (i in nextAgents.indices) {
                if (nextAgents[i] >= 0) nextAges[i] += 1
            }
            inStep = true
        }

        try {
            val result = oneStepInternal()
            // The equation systems read and write the state of the step that just ended. The
            // parallel buffers have already been swapped (or the sequential state is direct),
            // so setting inStep=false makes them read the consolidated state; their writes are
            // visible to the next step and to the measures/exports sampled below.
            if (parallelUpdate) inStep = false
            applyEquationSystems()
            if (step == 1) applyInitialFieldOverrides()
            return result
        } finally {
            if (parallelUpdate) {
                inStep = false
            }
            // les mesures sont échantillonnées **en fin de pas**, une fois l'état consolidé :
            // les formules du pas suivant liront cet échantillon, jamais un état en cours de
            // modification (MESURES.md §8)
            sampleMeasures()
            // les exports sont échantillonnés après les mesures : une colonne `measure(...)` lit
            // donc l'échantillon consolidé du pas courant
            sampleExports()
        }
    }

    /**
     * Dernier échantillon des propriétés de mesure, indexé par `"<mesure>/<propriété>"`.
     *
     * Rempli en fin de pas. Vide tant qu'aucun pas n'a été joué : une mesure vaut alors 0, ce qui
     * est le seul choix qui ne mente pas — il n'y a pas encore d'observation.
     */
    private var measureSamples: Map<String, Double> = emptyMap()

    /**
     * Numéro du pas de l'échantillon courant, `-1` avant le premier.
     *
     * Avec une cadence par mesure, c'est le dernier pas où **au moins une** mesure a échantillonné ;
     * une mesure de cadence `k` garde sa valeur et sa date jusqu'au pas suivant multiple de `k`
     * (MESURES.md §8).
     */
    var measureSampleStep: Int = -1
        private set

    /**
     * Recalcule les propriétés de mesure sur l'état consolidé du pas.
     *
     * Une mesure de cadence `k` n'échantillonne que les pas multiples de `k` : les autres pas
     * recopient son dernier échantillon, valeur **et** date. Les clés des propriétés supprimées
     * disparaissent d'elles-mêmes, puisque la table est reconstruite à chaque pas.
     */
    private fun sampleMeasures() {
        if (model.measures.isEmpty()) {
            measureSamples = emptyMap()
            measureSampleStep = step
            return
        }
        val samples = mutableMapOf<String, Double>()
        var sampled = false
        model.measures.forEachIndexed { index, measure ->
            val cadence = measure.cadence.coerceAtLeast(1)
            // une mesure éteinte n'échantillonne pas : elle garde son dernier échantillon, comme
            // un pas qui n'est pas multiple de sa cadence
            val active = index >= runtimeMeasureEnabled.size || runtimeMeasureEnabled[index]
            val due = active && (cadence == 1 || step % cadence == 0)
            if (due) sampled = true
            for (property in measure.properties) {
                val key = measure.id.toString() + "/" + property.name
                val value = if (due) measure.value(this, property.name) else measureSamples[key]
                if (value != null) samples[key] = value
            }
        }
        measureSamples = samples
        if (sampled) measureSampleStep = step
    }

    /** Valeur du dernier échantillon d'une propriété de mesure, null s'il n'y en a pas. */
    fun measureSample(id: Int, property: String): Double? =
        measureSamples[id.toString() + "/" + property]

    // ------------------------------------------------------------------ exports de données

    private val exportHistories = mutableMapOf<Uuid, MutableList<ExportHistoryEntry>>()
    private val exportExpressionCache = mutableMapOf<String, Expression>()

    /** Historique collecté pour [export] depuis le début de la course (le rewind le vide). */
    fun exportHistory(export: Export): List<ExportHistoryEntry> =
        exportHistories[export.uuid] ?: emptyList()

    /**
     * Échantillonne les exports actifs en fin de pas. Le prédicat global (vide = vrai) décide
     * d'ajouter une ligne ; chaque colonne est évaluée dans le contexte global (coordonnées
     * absolues, tests d'état et fonctions `population`/`totalAgents` autorisées, `rand()` sur le
     * flux global).
     */
    private fun sampleExports() {
        if (model.exports.isEmpty()) return
        val evaluator = mainContext.evaluator
        evaluator.absoluteCoordinates = true
        evaluator.stateTestsAllowed = true
        evaluator.exportContextAllowed = true
        evaluator.step = step.v
        // hors grille : rand() tire sur le flux global, pas sur celui d'une case (0, 0)
        evaluator.x = (-1).v
        evaluator.y = (-1).v
        evaluator.z = 0.v
        try {
            model.exports.forEachIndexed { index, export ->
                val active = index >= runtimeExportEnabled.size || runtimeExportEnabled[index]
                if (!active) return@forEachIndexed
                if (!evaluateExportPredicate(export, this, evaluator, exportExpressionCache)) return@forEachIndexed
                val values = export.columns.map { column ->
                    evaluateExportColumn(column, this, evaluator, exportExpressionCache)
                }
                exportHistories.getOrPut(export.uuid) { mutableListOf() }
                    .add(ExportHistoryEntry(step, values))
            }
        } catch (e: Throwable) {
            journal.add(step, JournalLevel.WARNING, "Data export sampling failed: " + (e.message ?: e.toString()))
        } finally {
            evaluator.absoluteCoordinates = false
            evaluator.stateTestsAllowed = false
            evaluator.exportContextAllowed = false
        }
    }

    private fun oneStepInternal(): Pair<Collection<ApplicableBehavior>, Collection<Int>> {
        // a meta-action runs once per behaviour and per step, not once per cell
        metaActionsDone.clear()

        // applies agents dying process (flat counters, indexed by slot)
        val currentCount = IntArray(model.entities.size)
        val currentFieldAmounts = FloatArray(model.fields.size)

        // fields indexed by slot, to avoid a map lookup per cell
        val fieldArrays = Array(model.fields.size) { fields[model.fields[it].id] }
        val nextFieldArrays = Array(model.fields.size) { nextFields[model.fields[it].id] }

        val dead = mutableListOf<Int>()

        // all will contain index of agents as keys associated to a list of applicable behaviors
        // if an agent doesn't contain any applicable behavior it will have an empty list.
        // if an agent can't move and doesn't contain any applicable behavior, it won't be present in the map
        // filters behaviors that are concurrent to preserve the matter
        val toExecute: Collection<ApplicableBehavior> = if (shouldParallelize()) {
            val all = mutableMapOf<Int, MutableList<ApplicableBehavior>>()
            runParallelStep(all, currentCount, currentFieldAmounts, dead, fieldArrays, nextFieldArrays)
            resolveConflicts(all, random)
        } else {
            val context = mainContext
            sequentialCollector.reset()
            for (i in 0 until simulation.dataSize) {
                processCell(
                    i, context, sequentialCollector, currentCount, currentFieldAmounts, dead,
                    random, fieldArrays, nextFieldArrays
                )
            }
            sequentialCollector.resolve(random)
        }
        toExecute.forEach { it.apply(this) }

        // stores count for each entity
        for (slot in currentCount.indices) {
            val entity = model.entities[slot]
            val value = currentCount[slot]
            entityCountHistory[entity]?.add(value)
            maxEntityCount[entity.id] = max(maxEntityCount[entity.id] ?: 0, value)
        }

        // stores field amounts
        for (slot in currentFieldAmounts.indices) {
            val field = model.fields[slot]
            val value = currentFieldAmounts[slot]
            fieldAmountHistory[field]?.add(value)
            maxFieldAmount[field.id] = max(maxFieldAmount[field.id] ?: 0f, value)
        }

        // swap fields
        currentFields = !currentFields

        // In parallel mode, swap the agent/age buffers so the next state becomes current
        if (parallelUpdate) {
            val tmpAgents = agents
            agents = nextAgents
            nextAgents = tmpAgents
            val tmpAges = ages
            ages = nextAges
            nextAges = tmpAges
            propertyStores.values.forEach { it.swapBuffers() }
        }

        return toExecute to dead
    }

    /** True when the per-cell work should be executed on multiple threads.
     *  Requires the parallel update mode (double buffering) and a large enough grid. */
    private fun shouldParallelize(): Boolean =
        parallelUpdate && simulation.dataSize >= 10_000

    /** Result of processing one block of cells. */
    private data class BlockResult(
        val all: Map<Int, List<ApplicableBehavior>>,
        val count: IntArray,
        val fieldAmounts: FloatArray,
        val dead: List<Int>
    )

    /** Runs the per-cell work on multiple threads (parallel update mode, large grids).
     *  Each block builds its own accumulators; results are merged afterwards. */
    private fun runParallelStep(
        all: MutableMap<Int, MutableList<ApplicableBehavior>>,
        currentCount: IntArray,
        currentFieldAmounts: FloatArray,
        dead: MutableList<Int>,
        fields: Array<FloatArray?>,
        nextFields: Array<FloatArray?>
    ) {
        val blocks = splitIntoBlocks(simulation.dataSize, recommendedThreads())
        ensureThreadContexts(blocks.size)
        val executor = executorFor(blocks.size)

        val results = executor.mapBlocks(blocks) { block ->
            val context = threadContexts[block.index]
            val localAll = mutableMapOf<Int, MutableList<ApplicableBehavior>>()
            val localCount = IntArray(model.entities.size)
            val localFieldAmounts = FloatArray(model.fields.size)
            val localDead = mutableListOf<Int>()
            // cells are disjoint between blocks: each cell draws from its own stream, so the
            // trajectory does not depend on how the grid is split across threads
            val localCollector = MapCollector(localAll)
            for (i in block.range) {
                processCell(i, context, localCollector, localCount, localFieldAmounts, localDead, random, fields, nextFields)
            }
            BlockResult(localAll, localCount, localFieldAmounts, localDead)
        }

        // merge per-block results
        results.forEach { r ->
            r.all.forEach { (index, behaviours) ->
                all.getOrPut(index) { mutableListOf() }.addAll(behaviours)
            }
            for (slot in currentCount.indices) {
                currentCount[slot] += r.count[slot]
            }
            for (slot in currentFieldAmounts.indices) {
                currentFieldAmounts[slot] += r.fieldAmounts[slot]
            }
            dead.addAll(r.dead)
        }
    }

    /**
     * Deterministic resolution of the concurrent behaviours coming from the parallel path:
     * cells are visited in index order, so the trajectory no longer depends on the hash
     * order of a map.
     */
    private fun resolveConflicts(
        all: Map<Int, List<ApplicableBehavior>>,
        random: SimulationRandom
    ): List<ApplicableBehavior> {
        val excluded = HashSet<ApplicableBehavior>()
        for (cellIndex in all.keys.sorted()) {
            val behaviours = all.getValue(cellIndex)
            if (behaviours.size <= 1) continue
            val kept = behaviours[random.nextInt(cellIndex, behaviours.size)]
            for (behaviour in behaviours) if (behaviour !== kept) excluded.add(behaviour)
        }
        val result = LinkedHashSet<ApplicableBehavior>()
        for (behaviours in all.values) for (behaviour in behaviours) {
            if (behaviour !in excluded) result.add(behaviour)
        }
        return result.toList()
    }

    /**
     * Builds the neighbour view of a cell, only when a behaviour was actually selected.
     *
     * When [visibleOnly] is true (a behaviour with a closed wall), the neighbours that the
     * precomputed table reached through a closed wall are left out: they are not instantiated
     * and their fields are not read, so they are simply absent from the view.
     */
    private fun neighboursFor(cell: CellContext, visibleOnly: Boolean = false): List<Pair<Direction, Agent>> {
        val result = ArrayList<Pair<Direction, Agent>>(CellContext.DIRECTIONS.size)
        for (k in CellContext.DIRECTIONS.indices) {
            if (visibleOnly && cell.hiddenDirections[k]) continue
            val direction = CellContext.DIRECTIONS[k]
            val index = cell.neighbourIndices[k]
            val fieldValues = if (model.fields.isEmpty()) emptyFloatArray
            else FloatArray(fieldMaxId + 1) { field(it).getOrNull(index) ?: 0f }
            result.add(direction to Agent(index, direction, cell.neighbourIds[k], cell.neighbourAges[k], fieldValues))
        }
        return result
    }

    /**
     * Reaction phase of a selected behaviour: candidate reactives, combination choice and
     * registration for concurrency resolution. Shared by occupied and empty cells.
     */
    private fun applyBehaviour(
        i: Int,
        cell: CellContext,
        behaviour: Behaviour,
        collector: BehaviourCollector,
        random: SimulationRandom,
        ageOfMainAgent: Int
    ) {
        val position = cell.cellPosition()
        // géométries : une naissance (case vide → produit) n'a pas lieu sur une case-frontière
        // fermée pour le produit
        if (hasGeometry && behaviour.mainReactiveId == -1 && behaviour.mainProductId >= 0) {
            val born = model.entityForId(behaviour.mainProductId)
            if (born != null && boundaryBlocked(i, born.id, emptyCell = true)) return
        }
        // a behaviour with a closed wall only sees the neighbours that are not hidden by it
        val behaviourWalls = boundaryOf(behaviour)
        val visibleOnly = !behaviourWalls.isToric && cell.hideNeighboursBehind(behaviourWalls) > 0
        val neighbours = neighboursFor(cell, visibleOnly)
        val fieldValues = fieldsAtIndex(i)

        // géométries : un déplacement (l'agent principal quitte sa case pour une case vide
        // voisine) ne traverse pas une frontière fermée pour lui, d'un côté comme de l'autre
        val mainEntity = if (behaviour.mainReactiveId >= 0) behaviour.mainReactiveId else idAtIndex(i)
        // for each reaction, find all possible reactives
        val possibleReactions = behaviour.reaction
            .map { reaction ->
                // only an empty-cell reactive places its product across a wall: the product
                // entity's walls then decide whether the crossing is allowed. A reactive naming a
                // entity, or ANY_AGENT, transforms an occupied neighbour in place.
                val productEntity = if (reaction.reactiveId == -1) model.entityForId(reaction.productId) else null
                val bc = productEntity?.let { boundaryOf(it) }
                val sourceBlocked = hasGeometry && reaction.reactiveId == -1 && behaviour.mainProductId == -1 &&
                        mainEntity >= 0 && boundaryBlocked(i, mainEntity)
                // l'agent qui arrive dans la case vide voisine : le même agent s'il garde son type
                // (un déplacement — ses propriétés se lisent sur sa case), sinon un nouvel agent
                // (les valeurs par défaut du type, GEOMETRY.md §3)
                val movingAgent = productEntity != null && mainEntity >= 0 && productEntity.id == mainEntity
                neighbours.filter { (d, a) ->
                    !sourceBlocked && reaction.acceptsNeighbour(a.reactiveId) && reaction.allowedDirection.contains(d) &&
                            (bc == null || !bc.crossed(position, d, simulation.width, simulation.height)) &&
                            (!hasGeometry || productEntity == null ||
                                    !boundaryBlocked(a.index, productEntity.id,
                                        from = if (movingAgent) i else a.index, emptyCell = !movingAgent))
                }
            }

        // combines possibilities (read through a view: no list of lists is built)
        val combinations = CombinationView(possibleReactions)
        // aucune combinaison : une liste de réactifs est vide — le comportement ne s'applique pas
        // (géométrie : un agent sur une frontière fermée n'a aucune case de mouvement, GEOMETRY.md §3)
        if (combinations.size == 0) return

        val chosenCombination = when {
            // optimized case when no field is used for the behaviour
            model.fields.isEmpty() || !behaviour.fieldInfluenced -> {
                random.nextInt(i, combinations.size)
            }

            else -> {
                // computes weight of each combination by adding the influence of all neighbours for a combination
                val influence = FloatArray(combinations.size) { c ->
                    var sum = 0f
                    for (reaction in possibleReactions.indices) {
                        val agent = combinations.get(c, reaction).second
                        behaviour.fieldInfluences.forEach { influence ->
                            val sourceField = fieldValues
                                .find { it.first == influence.key }?.second
                                ?: 0f

                            val delta = log10(agent.fields[influence.key]) - log10(sourceField)
                            sum += delta * influence.value
                        }
                    }
                    sum
                }

                val min = influence.minOrNull() ?: 0f
                var current = 0f
                for (index in influence.indices) {
                    // translates influence to positive float and to the power of 6 for a stronger effect
                    val translated = (influence[index] - min + 1f).pow(6)
                    // computes the total value
                    influence[index] = current + translated
                    current += translated
                }

                // chooses one randomly influenced by the fields
                val probability = random.nextDouble(i) * current
                influence.indexOfFirst { probability < it }
            }
        }
        // registers behaviour for concurrency
        val usedNeighbours = combinations.elements(chosenCombination).map { it.second }
        val behavior = ApplicableBehavior(i, ageOfMainAgent, behaviour, usedNeighbours)
        // adds applicable to current agent, then to the neighbours it uses
        collector.add(i, behavior)
        usedNeighbours.forEach { collector.add(it.index, behavior) }
    }

    /** Processes one cell: death, ageing, behaviour deliberation and field update. */
    private fun processCell(
        i: Int,
        context: ThreadContext,
        collector: BehaviourCollector,
        currentCount: IntArray,
        currentFieldAmounts: FloatArray,
        dead: MutableList<Int>,
        random: SimulationRandom,
        fields: Array<FloatArray?>,
        nextFields: Array<FloatArray?>
    ) {
        val cell = context.cell
        // Coordonnées sans allocation : une seule division sur une grille plate (depth == 1), là
        // où `toPosition` en faisait deux et créait un objet par cellule et par pas. La Position
        // elle-même n'est construite que si un mur fermé la demande (cellPosition).
        val z = if (simulation.depth > 1) i / simulation.levelSize else 0
        val rest = i - z * simulation.levelSize
        val y = rest / simulation.width
        val x = rest - y * simulation.width
        cell.step = step
        cell.x = x
        cell.y = y
        cell.z = z
        cell.position = null
        cell.evaluator = context.evaluator
        cell.fieldSlot = fieldSlot
        // the field formulas read the evaluator directly (position and step)
        context.evaluator.step = step.v
        context.evaluator.x = x.v
        context.evaluator.y = y.v
        context.evaluator.z = z.v
        val numeric = context.numericContext
        numeric.cellIndex = i
        numeric.x = x.toFloat()
        numeric.y = y.toFloat()
        numeric.z = z.toFloat()
        numeric.step = step.toFloat()
        numeric.current = 0f
        cell.numericContext = numeric
        if (cell.fieldValues.size != fields.size) cell.fieldValues = FloatArray(fields.size)
        for (slot in fields.indices) {
            cell.fieldValues[slot] = fields[slot]?.get(i) ?: 0f
        }

        // neighbours and their counts, computed once for the whole cell (no allocation)
        val base = i * CellContext.DIRECTIONS.size
        cell.counts.clear()
        var empty = 0
        for (k in CellContext.DIRECTIONS.indices) {
            val index = neighbourIndex[base + k]
            val id = currentAgents[index]
            cell.neighbourIndices[k] = index
            cell.neighbourIds[k] = id
            cell.neighbourAges[k] = readAges[index]
            if (id >= 0) cell.counts.add(id) else empty += 1
            if (needsSpatialAges) {
                cell.spatialAges[CellContext.SPATIAL_INDEX[k]] = if (id >= 0) cell.neighbourAges[k] else -1
            }
        }
        if (needsSpatialAges) {
            cell.spatialAges[4] = if (currentAgents[i] >= 0) readAges[i] else -1
        }
        cell.spatialAgesFilled = needsSpatialAges
        cell.emptyCount = empty
        cell.occupiedCount = CellContext.DIRECTIONS.size - empty
        cell.counts[COUNT_ALL_AGENTS] = cell.occupiedCount
        cell.counts[COUNT_EMPTY_CELLS] = empty

        val entity = entityAtIndex(i)
        cell.entity = entity
        if (entity != null) {
            // does the entity dies ?
            val explicitHalfLife = EntityProxyBehaviour(entity.id, EntityProxyKind.HALF_LIFE) in explicitProxyBehaviours
            if (!explicitHalfLife && entity.halfLife > 0.0 && random.nextDouble(i) <= entity.deathProbability) {
                // it dies, doesn't count
                transform(i, i, null)
                dead.add(i)
            } else {
                currentCount[entitySlot[entity.id]] += 1
                ageEntity(i)
                cell.age = ageAtIndex(i)

                val candidates = behaviourIndexes[entity.id + 1]
                if (candidates.isNotEmpty()) {
                    // searches for applicable behaviours and filters by probability
                    val applicable = ArrayList<Int>(4)
                    for (bi in candidates) {
                        if (!runtimeEnabled[bi]) continue
                        cell.conditionProgram = behaviourPrograms[bi]
                        if (allBehaviours[bi].applicable(cell) && random.nextDouble(i) < speedOf[bi]) {
                            applicable.add(bi)
                        }
                    }

                    // selects behaviour if any is applicable, then one at random
                    if (applicable.isNotEmpty()) {
                        val behaviour = allBehaviours[applicable[random.nextInt(i, applicable.size)]]
                        applyBehaviour(i, cell, behaviour, collector, random, readAges[i])
                    }
                }
            }
        } else {
            // empty cell: check for generation behaviours (mainReactiveId == -1)
            // for generation, use the simulation step as the "age" value
            cell.age = step
            val applicable = ArrayList<Int>(2)
            for (bi in behaviourIndexes[0]) {
                if (!runtimeEnabled[bi]) continue
                cell.conditionProgram = behaviourPrograms[bi]
                if (allBehaviours[bi].applicable(cell) && random.nextDouble(i) < speedOf[bi]) {
                    applicable.add(bi)
                }
            }
            if (applicable.isNotEmpty()) {
                val behaviour = allBehaviours[applicable[random.nextInt(i, applicable.size)]]
                applyBehaviour(i, cell, behaviour, collector, random, 0)
            }
        }

        // compute fields values for step
        // count() in field formulas: number of agents in the 8 adjacent cells
        if (fieldsRequireCount) {
            context.evaluator.agentCounts = cell.counts
            context.evaluator.emptyCount = cell.emptyCount
        }
        // Voisins de la case : la table construite à l'init donne les mêmes indices pour tous
        // les champs, et le masque des bords n'est calculé qu'une fois par case.
        val neighbourBase = i * CellContext.DIRECTIONS.size
        if (hasNonToricField || fieldWallOverrides.isNotEmpty()) {
            val position = cell.cellPosition()
            for (k in CellContext.DIRECTIONS.indices) {
                wallOfDirection[k] = wallCrossedBy(position, CellContext.DIRECTIONS[k], simulation.width, simulation.height)
            }
        }

        for (slot in model.fields.indices) {
            val field = model.fields[slot]
            val current = fields[slot]
            val next = nextFields[slot]

            // an inactive field is frozen: its values pass through unchanged, and neither the
            // production nor the diffusion nor the decay of the step is applied to it
            if (next != null && current != null && !isFieldActive(field.id)) {
                next[i] = current[i]
                currentFieldAmounts[slot] += next[i]
                continue
            }

            // A field driven by an equation system (PDE or kernel) keeps its value through the
            // built-in field pass; the system phase computes its evolution after the swap.
            if (next != null && current != null && field.id in solverOwnedFieldIds) {
                next[i] = current[i]
                currentFieldAmounts[slot] += next[i]
                continue
            }

            val count = field.allowedDirection.size

            // parois du champ : Neumann et Dirichlet bloquent le passage vers l'extérieur,
            // seule la paroi torique laisse passer (et reboucle sur le côté opposé)
            val walls = wallsOf(field)
            val customWalls = !walls.isAllToric

            /** État de la paroi traversée par la direction [k], TORIC quand on reste dans la grille. */
            fun stateOf(k: Int): FieldWallState {
                // géométries : une case-frontière en Neumann bloque le flux sur ses quatre arêtes ;
                // en transparent (ou en ghost Dirichlet) le flux passe
                if (hasGeometry) {
                    val here = boundaryFieldState(i, field.id)
                    if (here != null && here.first == BoundaryFieldMode.NEUMANN) return FieldWallState.NEUMANN
                    val other = boundaryFieldState(neighbourIndex[neighbourBase + k], field.id)
                    if (other != null && other.first == BoundaryFieldMode.NEUMANN) return FieldWallState.NEUMANN
                }
                if (!customWalls) return FieldWallState.TORIC
                val wall = wallOfDirection[k]
                return if (wall < 0) FieldWallState.TORIC else walls.state(wall)
            }

            // la perméabilité de la case centrale compte aussi : un agent imperméable
            // (perméabilité 0) ne doit ni recevoir ni céder de champ, sinon il traverse le
            // champ et le champ apparaît sur la case de l'agent.
            val selfPermeability = permeabilityAt(slot, i)
            var permeableSum = 0f
            for (allowed in field.allowedDirection) {
                val k = directionSlot[allowed.ordinal]
                if (stateOf(k) != FieldWallState.TORIC) continue
                permeableSum += selfPermeability * permeabilityAt(slot, neighbourIndex[neighbourBase + k])
            }

            if (next != null && current != null) {
                var diffusionSum = 0f
                for (opposite in field.oppositeDirections) {
                    val k = directionSlot[opposite.ordinal]
                    if (stateOf(k) != FieldWallState.TORIC) continue
                    val index = neighbourIndex[neighbourBase + k]
                    diffusionSum += current[index] * field.speed * selfPermeability * permeabilityAt(slot, index)
                }

                val level =
                    // current value cut down
                    current[i] * (1.0f - field.speed * permeableSum / count) +
                            // adding or removing from current agent if any
                            (if (entity == null) 0f else entityFieldProduction[slot * entityStride + entity.id]) +
                            // diffusion from agent around using opposite directions
                            diffusionSum / count

                val diffused = level * (1f - field.deathProbability)
                val evaluated = context.fieldEvaluators[slot]?.evaluateField(diffused) ?: diffused

                // Une paroi de Dirichlet impose sa valeur aux cellules de bord qu'elle borde.
                // Au coin de deux parois imposées, on prend leur moyenne : c'est la seule
                // combinaison symétrique, donc indépendante de l'ordre dans lequel les parois
                // sont parcourues. Choisir « la première paroi » faisait dépendre le coin de
                // l'ordre d'énumération, et la valeur d'une paroi changeait à ses deux extrémités.
                val imposed = if (customWalls) {
                    var sum = 0f
                    var count = 0
                    for (wall in 0..3) {
                        if (walls.state(wall) != FieldWallState.DIRICHLET) continue
                        if (wallOfDirection.any { it == wall }) {
                            sum += walls.value(wall)
                            count++
                        }
                    }
                    if (count > 0) sum / count else null
                } else null

                // géométries : une case-frontière en Dirichlet est un ghost maintenu à sa valeur imposée
                val ghost = if (hasGeometry) {
                    boundaryFieldState(i, field.id)
                        ?.takeIf { it.first == BoundaryFieldMode.DIRICHLET }?.second?.toFloat()
                } else null
                next[i] = projectField(field, imposed ?: ghost ?: evaluated)

                // count current field amounts
                currentFieldAmounts[slot] += next[i]
            }
        }
    }

    /**
     * Applique `SetBoundary` : la paroi visée passe à l'état demandé, pour un élément ou pour
     * toute sa famille. Le modèle n'est pas touché — la surcharge vit dans le simulateur et
     * disparaît au rembobinage.
     */
    private fun applyBoundary(action: Action.SetBoundary, evaluator: NetbioDynEvaluator) {
        val rawValue = action.value?.evalFloat(evaluator) ?: 0f
        val target = action.target?.evalInt(evaluator)
        val side = action.side.index
        when (action.kind) {
            BoundaryKind.Agent -> {
                val ids = if (target == null) model.entities.map { it.id } else listOf(target)
                for (id in ids) {
                    val entity = model.entityForId(id) ?: continue
                    entityWallOverrides[id] = boundaryOf(entity).withOpen(side, action.mode != BoundaryMode.Neumann)
                }
            }
            BoundaryKind.Behaviour -> {
                val ids = if (target == null) model.behaviours.map { it.id } else listOf(target)
                for (id in ids) {
                    val behaviour = model.behaviours.firstOrNull { it.id == id } ?: continue
                    behaviourWallOverrides[id] =
                        boundaryOf(behaviour).withOpen(side, action.mode != BoundaryMode.Neumann)
                }
            }
            BoundaryKind.Field -> {
                val ids = if (target == null) model.fields.map { it.id } else listOf(target)
                for (id in ids) {
                    val field = model.fields.firstOrNull { it.id == id } ?: continue
                    val state = when (action.mode) {
                        BoundaryMode.Neumann -> FieldWallState.NEUMANN
                        BoundaryMode.Toric -> FieldWallState.TORIC
                        BoundaryMode.Dirichlet -> FieldWallState.DIRICHLET
                    }
                    var walls = wallsOf(field).withState(side, state)
                    if (state == FieldWallState.DIRICHLET) {
                        walls = walls.withValue(side, projectField(field, rawValue))
                    }
                    fieldWallOverrides[id] = walls
                }
            }
        }
    }

    // ------------------------------------------------------------------ equation systems

    private fun setEvaluatorCell(evaluator: NetbioDynEvaluator, index: Int) {
        evaluator.step = step.v
        evaluator.x = cellXs[index].v
        evaluator.y = cellYs[index].v
        evaluator.z = cellZs[index].v
        if (equationUsesCellCounts) {
            val counts = equationNeighbourCounts
            counts.clear()
            var empty = 0
            var occupied = 0
            for (direction in Direction.entries) {
                val id = currentAgents[simulation.moveIndex(index, direction)]
                if (id >= 0) {
                    counts.add(id)
                    occupied += 1
                } else {
                    empty += 1
                }
            }
            counts[COUNT_ALL_AGENTS] = occupied
            counts[COUNT_EMPTY_CELLS] = empty
            evaluator.agentCounts = counts
            evaluator.emptyCount = empty
        }
    }

    private fun applyEquationSystems() {
        if (compiledEquationSystems.isEmpty()) return
        val evaluator = expressionEvaluator
        try {
            evaluator.solverMode = true
            evaluator.solverLaplacian = null
            evaluator.solverGradientX = null
            evaluator.solverGradientY = null
            evaluator.solverChemotaxis = null
            evaluator.absoluteCoordinates = false
            for (compiled in compiledEquationSystems) {
                when (compiled.system.kind) {
                    SYSTEM_KIND_ODE -> applyOdeSystem(compiled, evaluator)
                    SYSTEM_KIND_FIELD -> applyFieldSystem(compiled, evaluator)
                    SYSTEM_KIND_FORMULA -> applyFormulaSystem(compiled, evaluator)
                    SYSTEM_KIND_KERNEL -> applyKernelSystem(compiled, evaluator)
                }
            }
        } catch (e: Throwable) {
            journal.add(step, JournalLevel.WARNING, "Equation system failed: " + (e.message ?: e.toString()))
        } finally {
            evaluator.solverMode = false
            evaluator.solverLaplacian = null
            evaluator.solverGradientX = null
            evaluator.solverGradientY = null
            evaluator.solverChemotaxis = null
            evaluator.absoluteCoordinates = false
        }
    }

    private fun applyOdeSystem(compiled: CompiledEquationSystem, evaluator: NetbioDynEvaluator) {
        val dtValue = com.centyllion.expression.FloatValue(compiled.system.dt.toFloat())
        val system = compiled.system
        when (system.target.kind) {
            SYSTEM_TARGET_AGENT -> applyOdeAgentSystem(compiled, evaluator, dtValue)
            SYSTEM_TARGET_VARIABLES -> repeat(system.substeps) {
                // Pas de case courante : coordonnées absolues pour field(id, x, y),
                // agent(x, y) et count(id) global ; rand() tire sur le flux global.
                evaluator.absoluteCoordinates = true
                evaluator.step = step.v
                evaluator.x = (-1).v
                evaluator.y = (-1).v
                evaluator.z = 0.v
                val computed = LinkedHashMap<String, com.centyllion.expression.Value>()
                for ((state, expression) in compiled.rates) {
                    val declared = model.variableForName(state) ?: continue
                    val current = runtimeVariables[state] ?: com.centyllion.expression.Value.Zero
                    evaluator.current = current
                    val rate = evaluator.evaluate(expression)
                    val updated = current + rate * dtValue
                    val value = updated.toPropertyValueOrNull(declared.type) ?: continue
                    computed[state] = value.toExpressionValue()
                }
                computed.forEach { (name, value) -> runtimeVariables[name] = value }
            }
        }
    }

    private fun applyOdeAgentSystem(
        compiled: CompiledEquationSystem,
        evaluator: NetbioDynEvaluator,
        dtValue: com.centyllion.expression.FloatValue,
    ) {
        val system = compiled.system
        val entityId = system.target.entity
        val entity = model.entityForId(entityId) ?: return
        val names = system.target.properties
        val buffered = parallelUpdate && inStep

        val states = ArrayList<OdeDoubleState>(compiled.rates.size)
        var fast = true
        for ((state, _) in compiled.rates) {
            val type = entity.property(state)?.type ?: continue
            val store = propertyStores[state]
            val program = compiled.numericRates[state]
            if (program == null || store == null || !store.isRealDouble ||
                (type != PropertyType.DOUBLE && type != PropertyType.POSITIVE_DOUBLE)
            ) {
                fast = false
                break
            }
            states.add(OdeDoubleState(program, store, type == PropertyType.POSITIVE_DOUBLE, state in names))
        }
        if (!fast) {
            applyOdeAgentGeneric(compiled, evaluator, entityId, names, dtValue)
            return
        }
        if (states.isEmpty()) return

        val ctx = numericContext
        prepareNumericContext(ctx, buffered)
        val dataSize = simulation.dataSize
        val scratch = Array(states.size) { DoubleArray(dataSize) }
        val valid = Array(states.size) { BooleanArray(dataSize) }
        val dtFloat = system.dt.toFloat()
        repeat(system.substeps) {
            for (index in 0 until dataSize) {
                if (agents[index] != entityId) continue
                ctx.cellIndex = index
                ctx.x = cellXs[index].toFloat()
                ctx.y = cellYs[index].toFloat()
                ctx.z = cellZs[index].toFloat()
                for (slot in states.indices) {
                    val state = states[slot]
                    valid[slot][index] = false
                    val store = state.store
                    val current = store.doubleAt(index, buffered).toFloat()
                    ctx.current = current
                    val rate = state.program.evaluate(ctx)
                    val updated = current + rate * dtFloat
                    if (state.writeBack) {
                        scratch[slot][index] = if (state.positive) {
                            updated.toDouble().coerceAtLeast(0.0)
                        } else {
                            updated.toDouble()
                        }
                        valid[slot][index] = true
                    }
                }
            }
            for (slot in states.indices) {
                val state = states[slot]
                if (!state.writeBack) continue
                val values = scratch[slot]
                val ok = valid[slot]
                for (index in 0 until dataSize) {
                    if (agents[index] != entityId) continue
                    if (ok[index]) state.store.setDoubleAt(index, values[index], buffered)
                }
            }
        }
    }

    /** Chemin historique d'une EDO d'agent (types non scalaires, vecteurs, textes, booléens). */
    private fun applyOdeAgentGeneric(
        compiled: CompiledEquationSystem,
        evaluator: NetbioDynEvaluator,
        entityId: Int,
        names: List<String>,
        dtValue: com.centyllion.expression.FloatValue,
    ) {
        val entity = model.entityForId(entityId) ?: return
        val system = compiled.system
        repeat(system.substeps) {
            val results = names.associateWith { arrayOfNulls<PropertyValue>(simulation.dataSize) }
            for (index in 0 until simulation.dataSize) {
                if (agents[index] != entityId) continue
                setEvaluatorCell(evaluator, index)
                for ((state, expression) in compiled.rates) {
                    val type = entity.property(state)?.type ?: continue
                    val current = propertyValue(index, state) ?: continue
                    evaluator.current = current.toExpressionValue()
                    val rate = evaluator.evaluate(expression)
                    val updated = current.toExpressionValue() + rate * dtValue
                    val value = updated.toPropertyValueOrNull(type) ?: continue
                    results[state]?.set(index, value)
                }
            }
            for (index in 0 until simulation.dataSize) {
                if (agents[index] != entityId) continue
                for (state in names) {
                    results[state]?.get(index)?.let { setPropertyValue(index, state, it) }
                }
            }
        }
    }

    /**
     * Discrete Laplacian (five-point stencil) of field [fieldId] at [index], reading the current
     * fields. A toric wall wraps; Neumann uses the centre value (zero flux); Dirichlet uses the
     * imposed wall value. Geometry masks are not part of this first version.
     */
    private fun laplacianAt(fieldId: Int, index: Int): Float {
        val field = model.fieldForId(fieldId) ?: return 0f
        val array = fields[fieldId] ?: return 0f
        val center = array[index]
        val walls = wallsOf(field)
        val sim = simulation
        val width = sim.width
        val levelSize = sim.levelSize
        val z = if (sim.depth > 1) index / levelSize else 0
        val rest = index - z * levelSize
        val y = rest / width
        val x = rest - y * width
        if (walls.isAllToric) {
            // Chemin courant : stencil 5 points sans objet Position ni tableau de directions.
            val height = sim.height
            val left = if (x == 0) index + width - 1 else index - 1
            val right = if (x == width - 1) index - width + 1 else index + 1
            val up = if (y == 0) index + (height - 1) * width else index - width
            val down = if (y == height - 1) index - (height - 1) * width else index + width
            return (array[left] + array[right] + array[up] + array[down]) - 4f * center
        }
        val height = sim.height
        var sum = 0f
        // gauche (paroi 0)
        sum += if (x > 0) array[index - 1] else when (walls.state(0)) {
            FieldWallState.TORIC -> array[index + width - 1]
            FieldWallState.NEUMANN -> center
            FieldWallState.DIRICHLET -> walls.value(0)
        }
        // droite (paroi 1)
        sum += if (x < width - 1) array[index + 1] else when (walls.state(1)) {
            FieldWallState.TORIC -> array[index - width + 1]
            FieldWallState.NEUMANN -> center
            FieldWallState.DIRICHLET -> walls.value(1)
        }
        // haut (paroi 2)
        sum += if (y > 0) array[index - width] else when (walls.state(2)) {
            FieldWallState.TORIC -> array[index + (height - 1) * width]
            FieldWallState.NEUMANN -> center
            FieldWallState.DIRICHLET -> walls.value(2)
        }
        // bas (paroi 3)
        sum += if (y < height - 1) array[index + width] else when (walls.state(3)) {
            FieldWallState.TORIC -> array[index - (height - 1) * width]
            FieldWallState.NEUMANN -> center
            FieldWallState.DIRICHLET -> walls.value(3)
        }
        return sum - 4f * center
    }

    /**
     * Gradient component of a field at [index] (central difference, spacing 1).
     * A closed (Neumann) wall mirrors the inner neighbour, so the normal component is zero on
     * the boundary exactly as in the notebook (np.gradient then zeroing the normal at edges);
     * a Dirichlet wall uses its imposed value as the ghost cell; a toric wall wraps.
     */
    private fun gradientComponentAt(fieldId: Int, index: Int, horizontal: Boolean): Float {
        val field = model.fieldForId(fieldId) ?: return 0f
        val array = fields[fieldId] ?: return 0f
        val walls = wallsOf(field)
        val position = simulation.toPosition(index)
        val width = simulation.width
        val height = simulation.height
        val dirPlus = if (horizontal) Direction.Right else Direction.Down
        val dirMinus = if (horizontal) Direction.Left else Direction.Up
        val sidePlus = wallCrossedBy(position, dirPlus, width, height)
        val sideMinus = wallCrossedBy(position, dirMinus, width, height)
        val plus = when {
            sidePlus < 0 -> array[simulation.moveIndex(index, dirPlus)]
            walls.state(sidePlus) == FieldWallState.TORIC -> array[simulation.moveIndex(index, dirPlus)]
            walls.state(sidePlus) == FieldWallState.NEUMANN -> {
                // mur fermé : cellule virtuelle miroir = voisin intérieur opposé
                if (sideMinus < 0) array[simulation.moveIndex(index, dirMinus)]
                else array[index]
            }
            else -> walls.value(sidePlus)
        }
        val minus = when {
            sideMinus < 0 -> array[simulation.moveIndex(index, dirMinus)]
            walls.state(sideMinus) == FieldWallState.TORIC -> array[simulation.moveIndex(index, dirMinus)]
            walls.state(sideMinus) == FieldWallState.NEUMANN -> {
                if (sidePlus < 0) array[simulation.moveIndex(index, dirPlus)]
                else array[index]
            }
            else -> walls.value(sideMinus)
        }
        return (plus - minus) * 0.5f
    }

    /** Chimiotactic velocity chi * grad(c) / sqrt(1 + (|grad c|/g0)^2) at [index]. */
    private fun chemotaxisVelocity(attractantId: Int, index: Int, chi: Float, g0: Float): Pair<Float, Float> {
        val gx = gradientComponentAt(attractantId, index, true)
        val gy = gradientComponentAt(attractantId, index, false)
        val magnitude = kotlin.math.sqrt(gx * gx + gy * gy)
        val denominator = if (g0 > 0f) kotlin.math.sqrt(1f + (magnitude / g0) * (magnitude / g0)) else 1f
        val factor = chi / denominator
        return factor * gx to factor * gy
    }

    /**
     * Finite-volume, upwind discretisation of -div(n * chi * grad(c) / sqrt(1 + (|grad c|/g0)^2)).
     * The face velocity is the average of the two cell-centred velocities; the density is
     * taken on the upstream side of the face; a closed wall has zero normal flux.
     */
    private fun chemotaxisAt(densityId: Int, attractantId: Int, chi: Float, g0: Float, index: Int): Float {
        val nArray = fields[densityId] ?: return 0f
        val densityField = model.fieldForId(densityId) ?: return 0f
        val walls = wallsOf(densityField)
        val position = simulation.toPosition(index)
        val width = simulation.width
        val height = simulation.height
        val nCell = nArray[index]
        val (vxCell, vyCell) = chemotaxisVelocity(attractantId, index, chi, g0)

        fun neighborIndex(direction: Direction): Int? {
            val side = wallCrossedBy(position, direction, width, height)
            if (side >= 0 && walls.state(side) != FieldWallState.TORIC) return null
            return simulation.moveIndex(index, direction)
        }

        fun xFlux(direction: Direction, cellIsLeft: Boolean): Float {
            val other = neighborIndex(direction) ?: return 0f
            val (vxOther, _) = chemotaxisVelocity(attractantId, other, chi, g0)
            val face = 0.5f * (vxCell + vxOther)
            val nLeft = if (cellIsLeft) nCell else nArray[other]
            val nRight = if (cellIsLeft) nArray[other] else nCell
            return face * if (face > 0f) nLeft else nRight
        }

        fun yFlux(direction: Direction, cellIsTop: Boolean): Float {
            val other = neighborIndex(direction) ?: return 0f
            val (_, vyOther) = chemotaxisVelocity(attractantId, other, chi, g0)
            val face = 0.5f * (vyCell + vyOther)
            val nTop = if (cellIsTop) nCell else nArray[other]
            val nBottom = if (cellIsTop) nArray[other] else nCell
            return face * if (face > 0f) nTop else nBottom
        }

        val fluxRight = xFlux(Direction.Right, cellIsLeft = true)
        val fluxLeft = xFlux(Direction.Left, cellIsLeft = false)
        val fluxDown = yFlux(Direction.Down, cellIsTop = true)
        val fluxUp = yFlux(Direction.Up, cellIsTop = false)
        return -((fluxRight - fluxLeft) + (fluxDown - fluxUp))
    }

    private fun applyFieldSystem(compiled: CompiledEquationSystem, evaluator: NetbioDynEvaluator) {
        val system = compiled.system
        val byName = compiled.targetFields.associateBy { it.name }
        val arrays = compiled.targetFields.associate { it.id to fields[it.id]!! }
        var currentCell = 0
        evaluator.solverLaplacian = { fieldId -> laplacianAt(fieldId, currentCell) }
        evaluator.solverGradientX = { fieldId -> gradientComponentAt(fieldId, currentCell, true) }
        evaluator.solverGradientY = { fieldId -> gradientComponentAt(fieldId, currentCell, false) }
        evaluator.solverChemotaxis = { densityId, attractantId, chi, g0 ->
            chemotaxisAt(densityId, attractantId, chi, g0, currentCell)
        }
        if (step == 1 && compiled.initialRates.isNotEmpty()) {
            val outputs = arrays.mapValues { it.value.copyOf() }
            for (index in 0 until simulation.dataSize) {
                setEvaluatorCell(evaluator, index)
                for ((state, expression) in compiled.initialRates) {
                    val target = byName[state] ?: continue
                    evaluator.current = arrays[target.id]!![index].v
                    val value = evaluator.evaluate(expression).float
                    outputs[target.id]!![index] = projectField(target, value)
                }
            }
            outputs.forEach { (id, values) -> values.copyInto(arrays[id]!!) }
            return
        }
        // Un taux littéralement nul (devMap dans Dictyostelium) ne change rien : inutile de
        // parcourir la grille et d'évaluer l'expression à chaque sous-pas.
        val rateStates = ArrayList<FieldRateState>(compiled.rates.size)
        val drivenIds = HashSet<Int>()
        for ((state, expression) in compiled.rates) {
            val target = byName[state] ?: continue
            drivenIds.add(target.id)
            if (isLiteralZero(expression)) continue
            val array = arrays[target.id] ?: continue
            rateStates.add(FieldRateState(expression, compiled.numericRates[state], target.id, array))
        }
        if (system.substeps > 0) {
            for (field in compiled.targetFields) {
                if (field.id !in drivenIds) arrays[field.id]?.fill(field.baseValue())
            }
        }
        if (rateStates.isEmpty()) return
        val outputs = LinkedHashMap<Int, FloatArray>()
        for (rate in rateStates) {
            if (rate.fieldId !in outputs) {
                val field = compiled.targetFields.firstOrNull { it.id == rate.fieldId }
                outputs[rate.fieldId] = FloatArray(simulation.dataSize) { field?.baseValue() ?: minField }
            }
        }
        val hasFallback = rateStates.any { it.program == null }
        val ctx = numericContext
        prepareNumericContext(ctx, parallelUpdate && inStep)
        val dt = system.dt.toFloat()
        repeat(system.substeps) {
            for ((id, values) in outputs) values.fill(baseValueOf(id))
            for (index in 0 until simulation.dataSize) {
                currentCell = index
                ctx.cellIndex = index
                ctx.x = cellXs[index].toFloat()
                ctx.y = cellYs[index].toFloat()
                ctx.z = cellZs[index].toFloat()
                if (hasFallback) setEvaluatorCell(evaluator, index)
                for (rate in rateStates) {
                    val array = rate.array
                    val current = array[index]
                    val evaluated = if (rate.program != null) {
                        ctx.current = current
                        rate.program.evaluate(ctx)
                    } else {
                        evaluator.current = current.v
                        evaluator.evaluate(rate.expression).float
                    }
                    val field = compiled.targetFields.first { it.id == rate.fieldId }
                    val value = projectField(field, current + dt * evaluated)
                    outputs[rate.fieldId]!![index] = value
                }
            }
            outputs.forEach { (id, values) -> values.copyInto(arrays[id]!!) }
        }
    }

    /** Vrai pour un taux réduit à un littéral numérique nul. */
    private fun isLiteralZero(expression: Expression): Boolean = when (expression) {
        is com.centyllion.expression.NumberLiteral -> when (val value = expression.value) {
            is com.centyllion.expression.FloatValue -> value.value == 0f
            is com.centyllion.expression.IntegerValue -> value.value == 0
            else -> false
        }
        is com.centyllion.expression.ParenthesisExpression -> isLiteralZero(expression.child)
        is com.centyllion.expression.UnaryExpression ->
            expression.operator == com.centyllion.expression.UnaryOperator.Plus && isLiteralZero(expression.child)
        else -> false
    }
    private val numericContext = EquationNumericContext()

    /** Contexte numérique d'une condition de comportement (un par thread). */
    private inner class BehaviourNumericContext : NumericContext {
        override var cellIndex: Int = 0
        override var x: Float = 0f
        override var y: Float = 0f
        override var z: Float = 0f
        override var step: Float = 0f
        override var current: Float = 0f

        override fun field(fieldId: Int): Float = fields[fieldId]?.getOrNull(cellIndex) ?: 0f

        override fun fieldOffset(fieldId: Int, dx: Int, dy: Int): Float {
            val sim = simulation
            val px = wrapCoordinate(x.toInt() + dx, sim.width)
            val py = wrapCoordinate(y.toInt() + dy, sim.height)
            return fields[fieldId]?.getOrNull(sim.toIndex(px, py)) ?: 0f
        }

        override fun property(property: NumericProperty): Float {
            if (cellIndex !in agents.indices) return 0f
            val id = agents[cellIndex]
            if (id < 0 || id >= property.owners.size || !property.owners[id]) return 0f
            return property.store.doubleAt(cellIndex, parallelUpdate && inStep).toFloat()
        }

        override fun laplacian(fieldId: Int): Float = laplacianAt(fieldId, cellIndex)
        override fun gradx(fieldId: Int): Float = gradientComponentAt(fieldId, cellIndex, true)
        override fun grady(fieldId: Int): Float = gradientComponentAt(fieldId, cellIndex, false)
        override fun chemotaxis(densityId: Int, attractantId: Int, chi: Float, g0: Float): Float =
            chemotaxisAt(densityId, attractantId, chi, g0, cellIndex)

        override fun agent(ax: Float, ay: Float): Float {
            val sim = simulation
            val px = wrapCoordinate(ax.toInt(), sim.width)
            val py = wrapCoordinate(ay.toInt(), sim.height)
            return agents[sim.toIndex(px, py)].toFloat()
        }

        override fun currentAgent(): Float = agents[cellIndex].toFloat()

        override fun global(name: String): Float = globalVariableValue(name)?.float ?: 0f
    }

    private inner class EquationNumericContext : NumericContext {
        override var cellIndex: Int = 0
        override var x: Float = 0f
        override var y: Float = 0f
        override var z: Float = 0f
        override var step: Float = 0f
        override var current: Float = 0f
        var fieldArrays: Array<FloatArray?> = emptyArray()
        var buffered: Boolean = false

        override fun field(fieldId: Int): Float =
            fieldArrays.getOrNull(fieldId)?.getOrNull(cellIndex) ?: 0f

        override fun fieldOffset(fieldId: Int, dx: Int, dy: Int): Float {
            val sim = simulation
            val px = wrapCoordinate(x.toInt() + dx, sim.width)
            val py = wrapCoordinate(y.toInt() + dy, sim.height)
            return fieldArrays.getOrNull(fieldId)?.getOrNull(sim.toIndex(px, py)) ?: 0f
        }

        override fun property(property: NumericProperty): Float {
            if (cellIndex !in agents.indices) return 0f
            val id = agents[cellIndex]
            if (id < 0 || id >= property.owners.size || !property.owners[id]) return 0f
            return property.store.doubleAt(cellIndex, buffered).toFloat()
        }

        override fun laplacian(fieldId: Int): Float = laplacianAt(fieldId, cellIndex)
        override fun gradx(fieldId: Int): Float = gradientComponentAt(fieldId, cellIndex, true)
        override fun grady(fieldId: Int): Float = gradientComponentAt(fieldId, cellIndex, false)
        override fun chemotaxis(densityId: Int, attractantId: Int, chi: Float, g0: Float): Float =
            chemotaxisAt(densityId, attractantId, chi, g0, cellIndex)

        override fun agent(ax: Float, ay: Float): Float {
            val sim = simulation
            val px = wrapCoordinate(ax.toInt(), sim.width)
            val py = wrapCoordinate(ay.toInt(), sim.height)
            return agents[sim.toIndex(px, py)].toFloat()
        }

        override fun currentAgent(): Float = agents[cellIndex].toFloat()

        override fun global(name: String): Float = globalVariableValue(name)?.float ?: 0f
    }

    private fun prepareNumericContext(ctx: EquationNumericContext, buffered: Boolean) {
        ctx.fieldArrays = Array(fieldMaxId + 1) { fields[it] }
        ctx.buffered = buffered
        ctx.step = step.toFloat()
    }

    /**
     * Système « Champ » : laisse le pas intégré du champ (diffusion, production, demi-vie),
     * puis ajoute le taux des équations par Euler. La formule historique d'un champ est ainsi
     * une équation de taux comme les autres ; le champ garde sa diffusion et sa demi-vie.
     */
    private fun applyFormulaSystem(compiled: CompiledEquationSystem, evaluator: NetbioDynEvaluator) {
        val system = compiled.system
        val byName = compiled.targetFields.associateBy { it.name }
        val arrays = compiled.targetFields.associate { it.id to fields[it.id]!! }
        evaluator.solverLaplacian = null
        if (step == 1 && compiled.initialRates.isNotEmpty()) {
            val outputs = arrays.mapValues { it.value.copyOf() }
            for (index in 0 until simulation.dataSize) {
                setEvaluatorCell(evaluator, index)
                for ((state, expression) in compiled.initialRates) {
                    val target = byName[state] ?: continue
                    evaluator.current = arrays[target.id]!![index].v
                    val value = evaluator.evaluate(expression).float
                    outputs[target.id]!![index] = projectField(target, value)
                }
            }
            outputs.forEach { (id, values) -> values.copyInto(arrays[id]!!) }
            return
        }
        repeat(system.substeps) {
            val outputs = arrays.mapValues { it.value.copyOf() }
            for (index in 0 until simulation.dataSize) {
                setEvaluatorCell(evaluator, index)
                for ((state, expression) in compiled.rates) {
                    val target = byName[state] ?: continue
                    val current = arrays[target.id]!![index]
                    evaluator.current = current.v
                    val rate = evaluator.evaluate(expression).float
                    val value = current + system.dt.toFloat() * rate
                    outputs[target.id]!![index] = projectField(target, value)
                }
            }
            outputs.forEach { (id, values) -> values.copyInto(arrays[id]!!) }
        }
    }

    private fun kernelIndex(index: Int, dx: Int, dy: Int): Int {
        val position = simulation.toPosition(index)
        val x = wrapCoordinate(position.x + dx, simulation.width)
        val y = wrapCoordinate(position.y + dy, simulation.height)
        return simulation.toIndex(x, y, position.z)
    }

    private fun applyKernelSystem(compiled: CompiledEquationSystem, evaluator: NetbioDynEvaluator) {
        val system = compiled.system
        val kernel = system.kernel ?: return
        val field = compiled.targetFields.firstOrNull() ?: return
        val array = fields[field.id] ?: return
        val size = simulation.dataSize
        val dt = system.dt
        val substeps = system.substeps.coerceAtLeast(1)
        if (step == 1 && compiled.initialRates.isNotEmpty()) {
            val expression = compiled.initialRates[field.name] ?: compiled.initialRates.values.firstOrNull()
            if (expression != null) {
                for (index in 0 until size) {
                    setEvaluatorCell(evaluator, index)
                    evaluator.current = array[index].v
                    array[index] = projectField(field, evaluator.evaluate(expression).float)
                }
                return
            }
        }
        when (kernel.preset) {
            "lenia" -> {
                val radius = kernel.radius.coerceAtLeast(1)
                val rank = kernel.rank.coerceAtLeast(1)
                val beta = if (kernel.beta.isEmpty()) listOf(1.0) else kernel.beta
                val taps = ArrayList<FloatArray>() // dx, dy, weight
                var total = 0.0
                for (dy in -radius..radius) for (dx in -radius..radius) {
                    val rho = hypot(dx.toDouble(), dy.toDouble()) / radius
                    if (rho <= 0.0 || rho >= 1.0) continue
                    val scaled = rank * rho
                    val ring = kotlin.math.floor(scaled).toInt().coerceIn(0, rank - 1)
                    val frac = scaled - kotlin.math.floor(scaled)
                    if (frac <= 0.0 || frac >= 1.0) continue
                    val core = when (kernel.core) {
                        "exponential" -> exp(4.0 - 1.0 / (frac * (1.0 - frac)))
                        "rectangular" -> if (frac in 0.25..0.75) 1.0 else 0.0
                        else -> (4.0 * frac * (1.0 - frac)).pow(4)
                    }
                    val weight = beta.getOrElse(ring) { beta.last() } * core
                    if (weight > 0.0) {
                        taps.add(floatArrayOf(dx.toFloat(), dy.toFloat(), weight.toFloat()))
                        total += weight
                    }
                }
                if (taps.isEmpty() || total <= 0.0) return
                for (tap in taps) tap[2] = (tap[2] / total).toFloat()
                repeat(substeps) {
                    val output = FloatArray(size)
                    for (index in 0 until size) {
                        var u = 0f
                        for (tap in taps) {
                            u += tap[2] * array[kernelIndex(index, tap[0].toInt(), tap[1].toInt())]
                        }
                        val growth = when (kernel.growth) {
                            "rectangular" -> if (abs(u - kernel.mu) <= kernel.sigma) 1.0 else -1.0
                            "polynomial" -> {
                                val d = u - kernel.mu
                                if (abs(d) <= 3.0 * kernel.sigma) 2.0 * (1.0 - d * d / (9.0 * kernel.sigma * kernel.sigma)).pow(4) - 1.0 else -1.0
                            }
                            else -> 2.0 * exp(-((u - kernel.mu) * (u - kernel.mu)) / (2.0 * kernel.sigma * kernel.sigma)) - 1.0
                        }
                        output[index] = projectField(field, (array[index] + dt * growth).toFloat())
                    }
                    output.copyInto(array)
                }
            }
            "smoothlife" -> {
                val innerTaps = ArrayList<FloatArray>()
                val outerTaps = ArrayList<FloatArray>()
                val innerR2 = kernel.innerRadius * kernel.innerRadius
                val outerR2 = kernel.radius * kernel.radius
                for (dy in -kernel.radius..kernel.radius) for (dx in -kernel.radius..kernel.radius) {
                    val d2 = dx * dx + dy * dy
                    if (d2 <= innerR2) innerTaps.add(floatArrayOf(dx.toFloat(), dy.toFloat()))
                    else if (d2 <= outerR2) outerTaps.add(floatArrayOf(dx.toFloat(), dy.toFloat()))
                }
                if (innerTaps.isEmpty() || outerTaps.isEmpty()) return
                fun sigmoid(x: Double, x0: Double, alpha: Double): Double =
                    1.0 / (1.0 + exp(-4.0 / alpha * (x - x0)))
                repeat(substeps) {
                    val output = FloatArray(size)
                    for (index in 0 until size) {
                        var mSum = 0.0
                        for (tap in innerTaps) mSum += array[kernelIndex(index, tap[0].toInt(), tap[1].toInt())]
                        var nSum = 0.0
                        for (tap in outerTaps) nSum += array[kernelIndex(index, tap[0].toInt(), tap[1].toInt())]
                        val m = mSum / innerTaps.size
                        val n = nSum / outerTaps.size
                        val alive = sigmoid(m, 0.5, kernel.alphaM)
                        val t1 = kernel.birth1 + (kernel.survival1 - kernel.birth1) * alive
                        val t2 = kernel.birth2 + (kernel.survival2 - kernel.birth2) * alive
                        val s1 = sigmoid(n, t1, kernel.alphaN)
                        val s2 = sigmoid(n, t2, kernel.alphaN)
                        output[index] = projectField(field, (s1 * (1.0 - s2)).toFloat())
                    }
                    output.copyInto(array)
                }
            }
        }
    }

    fun reset() {
        // rewind: the walls changed by a meta-action come back to the model values
        entityWallOverrides.clear()
        behaviourWallOverrides.clear()
        fieldWallOverrides.clear()
        // the activation state comes back to what it was at the start of the run
        activationSnapshot().copyInto(runtimeEnabled)
        modifierSnapshot().copyInto(runtimeModifierEnabled)
        measureSnapshot().copyInto(runtimeMeasureEnabled)
        geometrySnapshot().copyInto(runtimeGeometryEnabled)
        exportSnapshot().copyInto(runtimeExportEnabled)
        // un rewind repart aussi d'un historique d'export vide
        exportHistories.clear()
        exportExpressionCache.clear()
        // the masks come back to the design: what the modifiers drew is rewound with the step
        seedSensorMasks()
        // géométries : surcharges oubliées, table recalculée (enabled revient au modèle)
        geometryFieldOverrides.clear()
        rebuildGeometry()
        // every field is live again after a rewind
        inactiveFields = emptySet()
        activationChanged = true
        clearControlRequests()
        // a rewind or a restart discards the pauses that were not shown yet
        modifierPauseCount = 0
        // ... and the captures that were not taken yet (the image they asked for is gone)
        captureRequestCount = 0
        exportWriteRequests.clear()
        // commands queued by a step that is now rewound are meaningless
        gridCommands.clear()
        initialAgents.copyInto(agents)
        runtimeVariables.clear()
        runtimeVariables.putAll(initialVariableValues)
        for (i in ages.indices) {
            ages[i] = if (agents[i] != -1) model.initialAgeOf(agents[i]) else -1
        }
        fields.forEach { (id, array) -> array.fill(baseValueOf(id)) }
        applyInitialFieldPreview()
        // les propriétés reprennent les valeurs par défaut des agents de la grille de départ
        for (i in agents.indices) if (agents[i] >= 0) resetPropertyValues(i, agents[i])
        // Also reset the parallel buffers so they don't hold stale state
        agents.copyInto(nextAgents)
        ages.copyInto(nextAges)
        propertyStores.values.forEach { it.copyToNext() }

        step = 0
        // rewind the streams: running again after a reset repeats the same trajectory
        random.reset()
        resetCount()
    }

    /**
     * Test/initialisation support: set the initial value of field [fieldId]
     * at [index]. Must be called before the first step (the current field
     * buffer is filled with [minField] at construction and by [reset]).
     * Values are clamped to [minField]..1f, like every field update.
     */
    fun setInitialField(fieldId: Int, index: Int, value: Float) {
        val f = fields[fieldId] ?: error("setInitialField: unknown field id $fieldId")
        check(index in 0 until f.size) { "setInitialField: index $index out of range 0..${f.size - 1}" }
        val field = model.fields.firstOrNull { it.id == fieldId }
        f[index] = if (field != null) projectField(field, value) else minField
    }

    /** Releases the parallel executor. Call when the simulator is no longer used. */
    fun close() {
        parallelExecutor?.close()
        parallelExecutor = null
        threadContexts.clear()
    }

    fun resetCount() {
        val counts = entitiesCounts()
        entityCountHistory.forEach {
            it.value.clear()
            it.value.add(counts.getOrElse(it.key.id) { 0 })
        }

        maxEntityCount.clear()
        entitiesCounts().forEach { (k, v) -> maxEntityCount[k] = v }

        fieldAmountHistory.forEach {
            it.value.clear()
            it.value.add(0.0f)
        }
        maxFieldAmount.clear()
        maxFieldAmount.forEach { (k, v) -> maxFieldAmount[k] = 0f }
    }

    fun idAtIndex(index: Int) = currentAgents[index]

    fun ageAtIndex(index: Int): Int = readAges[index]

    fun ageEntity(index: Int) {
        // In parallel mode, ages are pre-incremented at the start of the step.
        if (!parallelUpdate) {
            ages[index] += 1
        }
    }

    fun fieldsAtIndex(index: Int) = fields.map { it.key to it.value[index] }

    fun transform(sourceIndex: Int, targetIndex: Int, newId: Int?, newAge: Int = -1) {
        // le produit garde les valeurs de la case transformée, puis ses lignes « Propriétés » les modifient
        copyPropertyValues(sourceIndex, targetIndex)
        val targetAgents = if (parallelUpdate) nextAgents else agents
        val targetAges = if (parallelUpdate) nextAges else ages
        targetAgents[sourceIndex] = -1
        targetAges[sourceIndex] = -1
        targetAgents[targetIndex] = newId ?: -1
        targetAges[targetIndex] = when {
            newId != null -> if (newAge >= 0) newAge else model.initialAgeOf(newId)
            else -> -1
        }
    }

    /** Parsed conditions and actions of the simulation modifiers. */
    private val parsedModifierConditions = mutableMapOf<SimulationModifier, com.centyllion.expression.Expression>()
    private val parsedModifierActions = mutableMapOf<SimulationModifier, List<Action>>()

    /**
     * Applies the simulation modifiers: each one is evaluated **once per step**, outside any
     * cell, and executes its meta-actions when its condition holds.
     */
    private fun applyModifiers() {
        if (model.modifiers.isEmpty()) return
        val evaluator = mainContext.evaluator
        evaluator.absoluteCoordinates = true
        // the condition of a modifier is the only place where the state tests are allowed
        evaluator.stateTestsAllowed = true
        evaluator.step = step.v
        try {
            for (modifierIndex in model.modifiers.indices) {
                val modifier = model.modifiers[modifierIndex]
                // Set(M, id, ON|OFF) drives this state; the model gives the initial value
                if (!runtimeModifierEnabled[modifierIndex]) continue
                // probability drawn once per step, like the behaviour probabilities
                if (modifier.probability < 1.0 && random.nextDouble(0) >= modifier.probability) continue
                val condition = modifier.formula
                val holds = if (condition.isBlank()) true else runCatching {
                    val expression = parsedModifierConditions.getOrPut(modifier) { condition.parseExpression() }
                    evaluator.evaluate(expression).boolean
                }.getOrDefault(false)
                if (!holds) continue
                val actions = parsedModifierActions.getOrPut(modifier) {
                    runCatching { modifier.actions.parseModifierActions() }.getOrDefault(emptyList())
                }
                executeMetaActions(actions, evaluator)
            }
        } finally {
            evaluator.absoluteCoordinates = false
            evaluator.stateTestsAllowed = false
        }
    }

    /**
     * Text of [action] with its arguments evaluated at run time, for the journal: `Pause(2)`,
     * `AddRect(0, 10, 2, 2, 8, 8)`. It only reads the state; an argument that cannot be
     * evaluated throws, exactly like the action itself would, and the entry is then skipped.
     */
    private fun describeMetaAction(action: Action, evaluator: NetbioDynEvaluator): String {
        fun int(expression: Expression): String = expression.evalInt(evaluator).toString()
        fun shape(name: String, arguments: List<String>, fill: Boolean): String =
            metaActionCall(name, if (fill) arguments else arguments + "false")
        fun worldId(expression: Expression?, evaluator: NetbioDynEvaluator): String =
            (expression?.evalInt(evaluator) ?: 0).toString()
        return when (action) {
            Action.Pause -> metaActionCall("Pause")
            is Action.TimedPause ->
                metaActionCall("Pause", listOf(formatPauseSeconds(action.seconds.evalDouble(evaluator))))
            Action.RunOneStep -> metaActionCall("RunOneStep")
            is Action.RunNStep -> metaActionCall("RunNStep", listOf(int(action.count)))
            Action.Rewind -> metaActionCall("Rewind")
            Action.Restart -> metaActionCall("Restart")
            Action.Capture -> metaActionCall("Capture")
            is Action.WriteExport -> metaActionCall("WriteExport", listOf(int(action.export)))
            is Action.SetBoundary -> metaActionCall(
                "SetBoundary",
                listOf(action.kind.code, action.side.code, action.mode.code)
            )
            is Action.AddMany -> shape(
                "AddAgent",
                listOf("world", worldId(action.worldId, evaluator), int(action.entity), int(action.count)),
                action.fill
            )
            is Action.AddRect -> shape(
                "AddAgent",
                listOf("rect", worldId(action.worldId, evaluator), int(action.entity), int(action.count),
                    int(action.x1), int(action.y1), int(action.x2), int(action.y2)),
                action.fill
            )
            is Action.AddCircle -> shape(
                "AddAgent",
                listOf("circle", worldId(action.worldId, evaluator), int(action.entity), int(action.count),
                    int(action.x), int(action.y), int(action.radius)),
                action.fill
            )
            is Action.AddPoint -> metaActionCall(
                "AddAgent",
                listOf("point", worldId(action.worldId, evaluator), int(action.entity), int(action.x), int(action.y))
            )
            is Action.EraseRectAll -> shape(
                "EraseAgent",
                listOf("rect", worldId(action.worldId, evaluator),
                    int(action.x1), int(action.y1), int(action.x2), int(action.y2)), action.fill
            )
            is Action.EraseCircleAll -> shape(
                "EraseAgent",
                listOf("circle", worldId(action.worldId, evaluator),
                    int(action.x), int(action.y), int(action.radius)), action.fill
            )
            is Action.EraseRect -> shape(
                "EraseAgent",
                listOf("rect", worldId(action.worldId, evaluator), int(action.entity),
                    int(action.x1), int(action.y1), int(action.x2), int(action.y2)),
                action.fill
            )
            is Action.EraseCircle -> shape(
                "EraseAgent",
                listOf("circle", worldId(action.worldId, evaluator), int(action.entity),
                    int(action.x), int(action.y), int(action.radius)), action.fill
            )
            is Action.EraseEntity -> shape(
                "EraseAgent",
                listOf("world", worldId(action.worldId, evaluator), int(action.entity)), action.fill
            )
            is Action.DrawLine -> metaActionCall(
                "AddAgent",
                listOf("line", worldId(action.worldId, evaluator), int(action.entity), int(action.count),
                    int(action.x1), int(action.y1), int(action.x2), int(action.y2))
            )
            is Action.EraseLineAll -> metaActionCall(
                "EraseAgent",
                listOf("line", worldId(action.worldId, evaluator),
                    int(action.x1), int(action.y1), int(action.x2), int(action.y2))
            )
            is Action.EraseLine -> metaActionCall(
                "EraseAgent",
                listOf("line", worldId(action.worldId, evaluator), int(action.entity),
                    int(action.x1), int(action.y1), int(action.x2), int(action.y2))
            )
            is Action.ErasePointAll -> metaActionCall(
                "EraseAgent",
                listOf("point", worldId(action.worldId, evaluator), int(action.x), int(action.y))
            )
            is Action.ErasePoint -> metaActionCall(
                "EraseAgent",
                listOf("point", worldId(action.worldId, evaluator), int(action.entity), int(action.x), int(action.y))
            )
            is Action.SetActivation -> metaActionCall(
                "Set", listOf(action.target.code, int(action.targetId), if (action.on) "ON" else "OFF")
            )

            // the call keeps its arguments as written (they are literals and numbers)
            is Action.Grid -> action.call.toString()
            is Action.FieldPaint -> {
                val name = when (action.mode) {
                    FieldPaintMode.Add -> "AddField"
                    FieldPaintMode.Erase -> "EraseField"
                    FieldPaintMode.Replace -> "SetField"
                }
                val shapeName = when (action.shape) {
                    FieldPaintShape.Point -> "point"
                    FieldPaintShape.Line -> "line"
                    FieldPaintShape.Rect -> "rect"
                    FieldPaintShape.Circle -> "circle"
                    FieldPaintShape.World -> "world"
                }
                val arguments = ArrayList<String>()
                arguments.add(shapeName)
                arguments.add(action.field?.let { int(it) } ?: "All")
                when (action.shape) {
                    FieldPaintShape.Point -> { arguments.add(int(action.x1)); arguments.add(int(action.y1)) }
                    FieldPaintShape.Line, FieldPaintShape.Rect -> {
                        arguments.add(int(action.x1)); arguments.add(int(action.y1))
                        arguments.add(int(action.x2)); arguments.add(int(action.y2))
                    }
                    FieldPaintShape.Circle -> {
                        arguments.add(int(action.x1)); arguments.add(int(action.y1)); arguments.add(int(action.x2))
                    }
                    FieldPaintShape.World -> Unit
                }
                if (action.mode != FieldPaintMode.Erase) {
                    arguments.add("force=" + action.force.evalDouble(evaluator))
                }
                arguments.add("hardness=" + action.hardness.evalDouble(evaluator))
                if (action.shape == FieldPaintShape.Point || action.shape == FieldPaintShape.Line) {
                    arguments.add("size=" + int(action.size))
                }
                if (action.shape != FieldPaintShape.Point && action.shape != FieldPaintShape.Line) {
                    arguments.add("fill=" + action.fill)
                }
                if (action.excludeAll) arguments.add("exclude=All")
                else action.excludeEntity?.let { arguments.add("exclude=" + int(it)) }
                metaActionCall(name, arguments)
            }
            is Action.FieldFill -> {
                val arguments = ArrayList<String>()
                arguments.add(action.field?.let { int(it) } ?: "All")
                arguments.add(int(action.x)); arguments.add(int(action.y))
                arguments.add("force=" + action.force.evalDouble(evaluator))
                arguments.add("effect=" + if (action.add) "Add" else "Replace")
                if (action.excludeAll) arguments.add("exclude=All")
                else action.excludeEntity?.let { arguments.add("exclude=" + int(it)) }
                metaActionCall("FillField", arguments)
            }
            else -> ""
        }
    }

    /** Identifiants des champs visés par une méta-action (`All` = tous les champs du modèle). */
    private fun targetFieldIds(field: Expression?, evaluator: NetbioDynEvaluator): List<Int> =
        if (field == null) model.fields.map { it.id } else listOf(field.evalInt(evaluator))

    private fun fieldExcludedAt(index: Int, excludeAll: Boolean, excludeEntity: Int?): Boolean {
        val agentId = agents[index]
        if (agentId < 0) return false
        return excludeAll || (excludeEntity != null && agentId == excludeEntity)
    }

    /** Peinture géométrique d'un champ par une méta-action, avec dureté, force et exclusion. */
    private fun applyMetaFieldPaint(action: Action.FieldPaint, evaluator: NetbioDynEvaluator): Boolean {
        val fieldIds = targetFieldIds(action.field, evaluator)
        if (fieldIds.isEmpty()) return false
        val force = action.force.evalDouble(evaluator).coerceIn(0.0, 1.0)
        val hardness = action.hardness.evalDouble(evaluator).coerceIn(0.0, 1.0)
        val size = action.size.evalInt(evaluator).coerceAtLeast(1)
        val x1 = action.x1.evalInt(evaluator)
        val y1 = action.y1.evalInt(evaluator)
        val x2 = action.x2.evalInt(evaluator)
        val y2 = action.y2.evalInt(evaluator)
        val weights = fieldShapeWeights(
            simulation.width, simulation.height, action.shape,
            x1, y1, x2, y2, size, hardness, action.fill
        )
        if (weights.isEmpty()) return false
        val excludeEntity = action.excludeEntity?.evalInt(evaluator)
        val erasing = action.mode == FieldPaintMode.Erase
        val effect = if (action.mode == FieldPaintMode.Add) FieldPaintEffect.Add else FieldPaintEffect.Replace
        var applied = false
        for (fieldId in fieldIds) {
            val array = fields[fieldId] ?: continue
            val field = model.fields.firstOrNull { it.id == fieldId }
            for ((index, weight) in weights) {
                if (index !in array.indices) continue
                if (fieldExcludedAt(index, action.excludeAll, excludeEntity)) continue
                array[index] = paintedFieldValue(
                    array[index], force, weight, effect, erasing,
                    baseValue = field?.baseValue() ?: minField,
                    project = { value -> if (field != null) projectField(field, value) else value.coerceIn(minField, 1f) },
                )
                applied = true
            }
        }
        return applied
    }

    /** Remplissage 4-connexe d'un champ par une méta-action, avec murs d'agents exclus. */
    private fun applyMetaFieldFill(action: Action.FieldFill, evaluator: NetbioDynEvaluator): Boolean {
        val fieldIds = targetFieldIds(action.field, evaluator)
        if (fieldIds.isEmpty()) return false
        val x = action.x.evalInt(evaluator)
        val y = action.y.evalInt(evaluator)
        if (x !in 0 until simulation.width || y !in 0 until simulation.height) return false
        val excludeEntity = action.excludeEntity?.evalInt(evaluator)
        val start = y * simulation.width + x
        val cells = floodFillCells(simulation.width, simulation.height, start) { index ->
            fieldExcludedAt(index, action.excludeAll, excludeEntity)
        }
        if (cells.isEmpty()) return false
        val force = action.force.evalDouble(evaluator).coerceIn(0.0, 1.0)
        val effect = if (action.add) FieldPaintEffect.Add else FieldPaintEffect.Replace
        var applied = false
        for (fieldId in fieldIds) {
            val array = fields[fieldId] ?: continue
            val field = model.fields.firstOrNull { it.id == fieldId }
            for (index in cells) {
                if (index in array.indices) {
                    array[index] = paintedFieldValue(
                        array[index], force, 1.0, effect,
                        baseValue = field?.baseValue() ?: minField,
                        project = { value -> if (field != null) projectField(field, value) else value.coerceIn(minField, 1f) },
                    )
                    applied = true
                }
            }
        }
        return applied
    }

    /** Executes the meta-actions of a modifier, directly on the current state (no cell). */
    private fun executeMetaActions(actions: List<Action>, evaluator: NetbioDynEvaluator) {
        // the view must redraw even when no behaviour was applied
        if (actions.any {
                it is Action.AddMany || it is Action.AddRect || it is Action.AddCircle ||
                    it is Action.EraseRectAll || it is Action.EraseCircleAll ||
                    it is Action.EraseRect || it is Action.EraseCircle || it is Action.EraseEntity ||
                    it is Action.DrawLine || it is Action.SetBoundary || it is Action.AddPoint ||
                    it is Action.EraseLineAll || it is Action.EraseLine ||
                    it is Action.ErasePointAll || it is Action.ErasePoint ||
                    // a grid command changes the view (selection, clipboard, visibility): the
                    // run loop must then call the view, which drains the queue
                    it is Action.Grid || it is Action.SensorAddRect || it is Action.SensorAddCircle ||
                    it is Action.SensorAddPoint || it is Action.SensorAddWorld ||
                    it is Action.SensorDrawLine || it is Action.SensorEraseRect ||
                    it is Action.SensorEraseCircle || it is Action.SensorEraseLine ||
                    it is Action.SensorErasePoint || it is Action.SensorErase ||
                    it is Action.SensorGrid || it is Action.SensorPaste || it is Action.AsAgent
            }
        ) modifiersChanged = true
        for (action in actions) {
            // a meta-action that really runs leaves one line in the journal; the ones that are
            // ignored (unknown entity, non-positive count…) skip it with a `continue`
            var executed: String? = null
            try {
                val call = describeMetaAction(action, evaluator)
                when (action) {
                    // a pause asked by the model is flagged for the view: it writes a WARNING line
                    Action.Pause -> {
                        pauseRequested = true
                        modifierPauseCount += 1
                    }
                    is Action.TimedPause -> {
                        // Pause(t): same pause, but the loop resumes by itself at the deadline.
                        // A duration <= 0 asks for no pause at all, like RunNStep(N <= 0).
                        val seconds = action.seconds.evalDouble(evaluator)
                        if (seconds <= 0.0) continue
                        pauseRequested = true
                        modifierPauseCount += 1
                        // two timed pauses in the same step: the longest one wins
                        pauseDurationSeconds = max(pauseDurationSeconds, seconds)
                    }
                    is Action.SetBoundary -> applyBoundary(action, evaluator)
                    Action.RunOneStep -> stepsRequested += 1
                    is Action.RunNStep -> {
                        // N <= 0 is ignored: it asks for no step at all
                        val count = action.count.evalInt(evaluator)
                        if (count <= 0) continue
                        stepsRequested += count
                    }
                    Action.Rewind -> rewindRequested = true
                    Action.Restart -> restartRequested = true
                    // the view owns the canvas: it reads the counter after the step and writes
                    // the picture (the core only counts the request)
                    Action.Capture -> captureRequestCount += 1
                    is Action.WriteExport -> {
                        val id = action.export.evalInt(evaluator)
                        if (model.exports.none { it.id == id }) continue
                        exportWriteRequests.add(id)
                    }

                    is Action.AddMany -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        if (entityForId(id) == null) continue
                        val candidates = ArrayList<Int>()
                        forEachShapeCell(worldRows(action.fill)) { slot ->
                            if (agents[slot] < 0 && !(hasGeometry && boundaryBlocked(slot, id, emptyCell = true))) candidates.add(slot)
                        }
                        repeat(minOf(action.count.evalInt(evaluator), candidates.size)) {
                            val slot = candidates.removeAt(random.nextInt(0, candidates.size))
                            agents[slot] = id
                            ages[slot] = 0
                        }
                    }

                    is Action.AddRect -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        if (entityForId(id) == null) continue
                        val candidates = ArrayList<Int>()
                        forEachShapeCell(
                            rectangleRows(
                                action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                                action.x2.evalInt(evaluator), action.y2.evalInt(evaluator), action.fill
                            )
                        ) { slot -> if (agents[slot] < 0 && !(hasGeometry && boundaryBlocked(slot, id, emptyCell = true))) candidates.add(slot) }
                        repeat(minOf(action.count.evalInt(evaluator), candidates.size)) {
                            val slot = candidates.removeAt(random.nextInt(0, candidates.size))
                            agents[slot] = id
                            ages[slot] = 0
                        }
                    }

                    is Action.AddCircle -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        if (entityForId(id) == null) continue
                        val candidates = ArrayList<Int>()
                        forEachShapeCell(
                            circleRows(
                                action.x.evalInt(evaluator), action.y.evalInt(evaluator),
                                action.radius.evalInt(evaluator), action.fill
                            )
                        ) { slot -> if (agents[slot] < 0 && !(hasGeometry && boundaryBlocked(slot, id, emptyCell = true))) candidates.add(slot) }
                        repeat(minOf(action.count.evalInt(evaluator), candidates.size)) {
                            val slot = candidates.removeAt(random.nextInt(0, candidates.size))
                            agents[slot] = id
                            ages[slot] = 0
                        }
                    }

                    is Action.AddPoint -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        if (entityForId(id) == null) continue
                        val x = action.x.evalInt(evaluator)
                        val y = action.y.evalInt(evaluator)
                        if (x !in 0 until simulation.width || y !in 0 until simulation.height) continue
                        val slot = y * simulation.width + x
                        if (agents[slot] < 0 && !(hasGeometry && boundaryBlocked(slot, id, emptyCell = true))) {
                            agents[slot] = id
                            ages[slot] = 0
                        }
                    }

                    is Action.EraseRectAll -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        forEachShapeCell(
                            rectangleRows(
                                action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                                action.x2.evalInt(evaluator), action.y2.evalInt(evaluator), action.fill
                            )
                        ) { slot -> agents[slot] = -1; ages[slot] = -1 }
                    }

                    is Action.EraseCircleAll -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        forEachShapeCell(
                            circleRows(
                                action.x.evalInt(evaluator), action.y.evalInt(evaluator),
                                action.radius.evalInt(evaluator), action.fill
                            )
                        ) { slot -> agents[slot] = -1; ages[slot] = -1 }
                    }

                    is Action.EraseRect -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        forEachShapeCell(
                            rectangleRows(
                                action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                                action.x2.evalInt(evaluator), action.y2.evalInt(evaluator), action.fill
                            )
                        ) { slot -> if (agents[slot] == id) { agents[slot] = -1; ages[slot] = -1 } }
                    }

                    is Action.EraseCircle -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        forEachShapeCell(
                            circleRows(
                                action.x.evalInt(evaluator), action.y.evalInt(evaluator),
                                action.radius.evalInt(evaluator), action.fill
                            )
                        ) { slot -> if (agents[slot] == id) { agents[slot] = -1; ages[slot] = -1 } }
                    }

                    is Action.EraseLineAll -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val cells = ArrayList<Int>()
                        MeasureShape.Line(
                            action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                            action.x2.evalInt(evaluator) - action.x1.evalInt(evaluator),
                            action.y2.evalInt(evaluator) - action.y1.evalInt(evaluator)
                        ).forEachCell(simulation.width, simulation.height) { cells.add(it) }
                        for (slot in cells) { agents[slot] = -1; ages[slot] = -1 }
                    }

                    is Action.EraseLine -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        MeasureShape.Line(
                            action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                            action.x2.evalInt(evaluator) - action.x1.evalInt(evaluator),
                            action.y2.evalInt(evaluator) - action.y1.evalInt(evaluator)
                        ).forEachCell(simulation.width, simulation.height) {
                            if (agents[it] == id) { agents[it] = -1; ages[it] = -1 }
                        }
                    }

                    is Action.ErasePointAll -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val x = action.x.evalInt(evaluator); val y = action.y.evalInt(evaluator)
                        if (x in 0 until simulation.width && y in 0 until simulation.height) {
                            val slot = y * simulation.width + x
                            agents[slot] = -1; ages[slot] = -1
                        }
                    }

                    is Action.ErasePoint -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        val x = action.x.evalInt(evaluator); val y = action.y.evalInt(evaluator)
                        if (x in 0 until simulation.width && y in 0 until simulation.height) {
                            val slot = y * simulation.width + x
                            if (agents[slot] == id) { agents[slot] = -1; ages[slot] = -1 }
                        }
                    }

                    is Action.DrawLine -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        modifiersChanged = true
                        val id = action.entity.evalInt(evaluator)
                        if (entityForId(id) == null) continue
                        val candidates = ArrayList<Int>()
                        MeasureShape.Line(
                            action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                            action.x2.evalInt(evaluator) - action.x1.evalInt(evaluator),
                            action.y2.evalInt(evaluator) - action.y1.evalInt(evaluator)
                        ).forEachCell(simulation.width, simulation.height) { slot ->
                            if (agents[slot] < 0 && !(hasGeometry && boundaryBlocked(slot, id, emptyCell = true))) candidates.add(slot)
                        }
                        repeat(minOf(action.count.evalInt(evaluator), candidates.size)) {
                            val slot = candidates.removeAt(random.nextInt(0, candidates.size))
                            agents[slot] = id
                            ages[slot] = 0
                        }
                    }

                    is Action.EraseEntity -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        forEachShapeCell(worldRows(action.fill)) { slot ->
                            if (agents[slot] == id) { agents[slot] = -1; ages[slot] = -1 }
                        }
                    }

                    is Action.SetActivation -> setActivation(
                        action.targetId.evalInt(evaluator), action.target, action.on
                    )

                    is Action.SetVariable -> {
                        val value = action.value.evalPropertyValue(evaluator) ?: continue
                        if (setGlobalVariableValue(action.name, value.toExpressionValue())) modifiersChanged = true
                    }

                    is Action.FieldPaint -> {
                        if (!applyMetaFieldPaint(action, evaluator)) continue
                        modifiersChanged = true
                    }

                    is Action.FieldFill -> {
                        if (!applyMetaFieldFill(action, evaluator)) continue
                        modifiersChanged = true
                    }

                    is Action.Grid -> {
                        val command = action.call.resolve(evaluator)
                        // la sélection et le presse-papiers sont tenus par le noyau depuis que
                        // les modificateurs y dessinent : la commande s'applique ici, tout de
                        // suite (Select puis Copy puis Paste dans une même ligne), et la vue la
                        // rejoue seulement pour son état d'affichage
                        applyCoreGridCommand(command)
                        gridCommands.add(command)
                    }

                    is Action.SensorAddRect -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        sensorAddRect(
                            action.sensor.evalInt(evaluator), action.count.evalInt(evaluator),
                            action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                            action.x2.evalInt(evaluator), action.y2.evalInt(evaluator), action.fill
                        )
                    }

                    is Action.SensorAddCircle -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        sensorAddCircle(
                            action.sensor.evalInt(evaluator), action.count.evalInt(evaluator),
                            action.x.evalInt(evaluator), action.y.evalInt(evaluator),
                            action.radius.evalInt(evaluator), action.fill
                        )
                    }

                    is Action.SensorAddPoint -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val x = action.x.evalInt(evaluator); val y = action.y.evalInt(evaluator)
                        if (x in 0 until simulation.width && y in 0 until simulation.height) {
                            sensorMaskFor(action.sensor.evalInt(evaluator))?.set(y * simulation.width + x, true)
                        }
                    }

                    is Action.SensorAddWorld -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        sensorAddWorld(action.sensor.evalInt(evaluator), action.count.evalInt(evaluator), action.fill)
                    }

                    is Action.SensorDrawLine -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        sensorDrawLine(
                            action.sensor.evalInt(evaluator), action.count.evalInt(evaluator),
                            action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                            action.x2.evalInt(evaluator), action.y2.evalInt(evaluator)
                        )
                    }

                    is Action.SensorEraseRect -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        sensorEraseRect(
                            action.sensor?.evalInt(evaluator), action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                            action.x2.evalInt(evaluator), action.y2.evalInt(evaluator), action.fill
                        )
                    }

                    is Action.SensorEraseCircle -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        sensorEraseCircle(
                            action.sensor?.evalInt(evaluator), action.x.evalInt(evaluator),
                            action.y.evalInt(evaluator), action.radius.evalInt(evaluator), action.fill
                        )
                    }

                    is Action.SensorEraseLine -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        sensorEraseLine(
                            action.sensor?.evalInt(evaluator), action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                            action.x2.evalInt(evaluator), action.y2.evalInt(evaluator)
                        )
                    }

                    is Action.SensorErasePoint -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        sensorErasePoint(
                            action.sensor?.evalInt(evaluator), action.x.evalInt(evaluator), action.y.evalInt(evaluator)
                        )
                    }

                    is Action.SensorErase -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        sensorEraseWorld(action.sensor.evalInt(evaluator), action.fill)
                    }

                    is Action.SensorGrid -> {
                        val command = action.call.resolve(evaluator)
                        when (command) {
                            is GridCommand.Select -> scriptSelection = scriptRect(command.x1, command.y1, command.x2, command.y2)
                            GridCommand.Copy -> scriptClipboard = sensorCopyFromSelection()
                            GridCommand.Cut -> {
                                scriptClipboard = sensorCopyFromSelection()
                                sensorClearSelection()
                            }
                            GridCommand.EraseSelection -> sensorClearSelection()
                            GridCommand.FlushSelection -> {
                                scriptClipboard = null
                                scriptSelection = null
                            }
                            GridCommand.Unselect -> scriptSelection = null
                            else -> Unit
                        }
                        if (command.dropsSelection) scriptSelection = null
                    }

                    is Action.SensorPaste -> {
                        sensorPaste(
                            action.sensor.evalInt(evaluator), action.x.evalInt(evaluator),
                            action.y.evalInt(evaluator), action.overwrite
                        )
                        if (action.flush) {
                            scriptClipboard = null
                            scriptSelection = null
                        }
                    }

                    is Action.SetGeometryBoundary -> {
                        val geometryId = action.geometry.evalInt(evaluator)
                        val fieldId = action.field.evalInt(evaluator)
                        val value = action.value?.evalFloat(evaluator)?.toDouble() ?: 0.0
                        geometryFieldOverrides[geometryId to fieldId] = action.mode to value
                    }

                    is Action.AsAgent -> {
                        val entity = action.entity.evalInt(evaluator)
                        if (entityForId(entity) == null) continue
                        for (inner in action.actions) {
                            if (inner !is Action.Grid) continue
                            val command = inner.call.resolve(evaluator)
                            when (command) {
                                is GridCommand.Paste -> pasteAgents(
                                    scriptClipboard, command.x, command.y, command.overwrite, forcedEntity = entity
                                )
                                is GridCommand.PasteAndFlush -> {
                                    pasteAgents(scriptClipboard, command.x, command.y, command.overwrite, forcedEntity = entity)
                                    scriptClipboard = null
                                    scriptSelection = null
                                }
                                else -> Unit
                            }
                        }
                    }

                    // a cell action cannot appear in a modifier: nothing ran, nothing is logged
                    else -> continue
                }
                executed = call
            } catch (_: Exception) {
                // invalid argument at run time: ignore the action
            }
            if (executed != null) {
                // the step counter is incremented after the modifiers, so the entry carries the
                // number the interface displays once the step is over (same rule as a capture name)
                // the step is counted before the modifiers run: the entry carries it as is
                journal.add(step, JournalLevel.META, journalMetaAction(locale, executed))
            }
        }
    }

    /** Parsed actions formulas, cached per behaviour (a Simulator is recreated on model change). */
    private val parsedActions = mutableMapOf<Behaviour, List<Action>>()

    private fun actionsFor(behaviour: Behaviour): List<Action> = parsedActions.getOrPut(behaviour) {
        runCatching { behaviour.actions.parseActionFormula() }.getOrDefault(emptyList())
    }

    /** Target index at offset (dx, dy) from [index], toroidal (consistent with [com.centyllion.model.Simulation.moveIndex]). */
    private fun offsetIndex(index: Int, dx: Int, dy: Int): Int {
        var target = index
        if (dx != 0) {
            target = simulation.moveIndex(target, if (dx < 0) Direction.Left else Direction.Right, abs(dx))
        }
        if (dy != 0) {
            target = simulation.moveIndex(target, if (dy < 0) Direction.Up else Direction.Down, abs(dy))
        }
        return target
    }

    /**
     * Case voisine d'un comportement à l'offset (dx, dy) : elle suit les parois du comportement —
     * ouverte (torique) la case se replie modulo la grille, fermée l'action ne l'atteint pas.
     */
    private fun offsetIndexFor(behaviour: Behaviour, index: Int, dx: Int, dy: Int): Int? {
        val width = simulation.width
        val height = simulation.height
        var position = simulation.toPosition(index)
        var target = index
        if (dx != 0) {
            val direction = if (dx < 0) Direction.Left else Direction.Right
            repeat(abs(dx)) {
                if (boundaryOf(behaviour).crossed(position, direction, width, height)) return null
                target = simulation.moveIndex(target, direction, 1)
                position = simulation.toPosition(target)
            }
        }
        if (dy != 0) {
            val direction = if (dy < 0) Direction.Up else Direction.Down
            repeat(abs(dy)) {
                if (boundaryOf(behaviour).crossed(position, direction, width, height)) return null
                target = simulation.moveIndex(target, direction, 1)
                position = simulation.toPosition(target)
            }
        }
        return target
    }

    /** Cases vides du voisinage (8 directions) visibles selon les parois du comportement. */
    private fun nearbyTargets(behaviour: Behaviour, index: Int, empty: (Int) -> Boolean): MutableList<Int> {
        val targets = ArrayList<Int>(8)
        val walls = boundaryOf(behaviour)
        for (dx in -1..1) for (dy in -1..1) {
            if (dx == 0 && dy == 0) continue
            // Cas torique par défaut : pas de test de paroi par pas ; une paroi fermée
            // filtre les voisins au-delà d'elle comme le reste du comportement.
            val target = if (walls.isToric) offsetIndex(index, dx, dy) else offsetIndexFor(behaviour, index, dx, dy) ?: continue
            if (empty(target) && target !in targets) targets.add(target)
        }
        return targets
    }

    /** Valeur d'une expression pour `set(...)` : nombre, booléen ou texte. */
    private fun Expression.evalPropertyValue(evaluator: NetbioDynEvaluator): PropertyValue? =
        when (val value = evaluator.evaluate(this)) {
            is IntegerValue -> PropertyValue.Integer(value.value)
            is FloatValue -> PropertyValue.Real(value.value.toDouble())
            is BooleanValue -> PropertyValue.Bool(value.value)
            is StringValue -> PropertyValue.Text(value.value)
            // un vecteur s'écrit dans une propriété vectorielle : set("v", product(1), get("v") * 2)
            is VectorValue -> PropertyValue.Vector(value.components.map { it.toDouble() })
            is MatrixValue -> PropertyValue.Matrix(value.rows, value.cols, value.components.map { it.toDouble() })
        }

    private fun Expression.evalInt(evaluator: NetbioDynEvaluator): Int =
        evaluator.evaluate(this).float.roundToInt()

    private fun Expression.evalFloat(evaluator: NetbioDynEvaluator): Float =
        evaluator.evaluate(this).float

    private fun Expression.evalDouble(evaluator: NetbioDynEvaluator): Double =
        evaluator.evaluate(this).float.toDouble()

    /**
     * Executes the [behaviour]'s actions (if any) at [index].
     *
     * Agent mutations follow the same double-buffering rules as [transform];
     * field mutations are written into the next fields buffer (which becomes
     * current at the end of the step). Offsets are relative to the behaviour
     * cell and wrap around the grid (toroidal).
     *
     * An action failing at runtime (e.g. a negative field id) is ignored:
     * invalid formulas are reported as model problems in the editor.
     *
     * [ages] provides the `age(n)` formula values, 1-based "reactive"
     * numbering (same as the age-inheritance column): index 0 is the main
     * agent (0 for generation behaviours), index k (k >= 1) is the neighbour
     * of reaction k.
     */
    fun applyActions(
        behaviour: Behaviour,
        index: Int,
        ages: List<Int>,
        reactiveCells: IntArray = IntArray(0),
        productCells: IntArray = IntArray(0)
    ) {
        val actions = actionsFor(behaviour)
        if (actions.isEmpty()) return

        val evaluator = expressionEvaluator
        evaluator.reactiveCells = reactiveCells
        val position = simulation.toPosition(index)
        evaluator.step = step.v
        evaluator.ages = ages
        evaluator.x = position.x.v
        evaluator.y = position.y.v
        evaluator.z = position.z.v
        // agent counts around the behaviour cell, from the start-of-step state
        // (same source as the predicate in applicable() and field formulas)
        // âges du voisinage pour age(dx, dy), seulement si une formule les lit
        val spatial = if (needsSpatialAges) IntArray(9) { -1 } else null
        val counts = NeighbourCounts()
        var emptyNeighbours = 0
        var occupiedNeighbours = 0
        for (d in Direction.entries) {
            val at = simulation.moveIndex(index, d)
            val id = currentAgents[at]
            if (id >= 0) {
                counts.add(id)
                occupiedNeighbours += 1
            } else {
                emptyNeighbours += 1
            }
            if (spatial != null) {
                spatial[CellContext.SPATIAL_INDEX[d.ordinal]] = if (id >= 0) this.ages[at] else -1
            }
        }
        if (spatial != null) {
            spatial[4] = if (currentAgents[index] >= 0) (ages.firstOrNull() ?: 0) else -1
            evaluator.neighbourAges = spatial
            evaluator.spatialAgesAllowed = true
        }
        counts[COUNT_ALL_AGENTS] = occupiedNeighbours
        counts[COUNT_EMPTY_CELLS] = emptyNeighbours
        evaluator.agentCounts = counts
        evaluator.emptyCount = emptyNeighbours

        // les agents créés par les Add de cette liste d'actions, dans l'ordre : created(1), ...
        val createdCells = mutableListOf<Int>()
        val targetAgents = if (parallelUpdate) nextAgents else agents
        val targetAges = if (parallelUpdate) nextAges else this.ages

        // a meta-action acts on the simulation: applying it once per cell would flood the
        // grid (a behaviour applicable on twelve cells would spawn twelve times N agents)
        val hasMetaAction = actions.any { isMetaAction(it) }
        val runMetaActions = !hasMetaAction || metaActionsDone.add(behaviour)

        for (action in actions) {
            if (isMetaAction(action) && !runMetaActions) continue
            try {
                when (action) {
                    is Action.Add -> {
                        val id = action.entity.evalInt(evaluator)
                        if (entityForId(id) == null) continue
                        val dx = action.dx.evalInt(evaluator)
                        val dy = action.dy.evalInt(evaluator)
                        val walls = boundaryOf(behaviour)
                        val target = if (walls.isToric) offsetIndex(index, dx, dy)
                        else offsetIndexFor(behaviour, index, dx, dy) ?: continue
                        if (targetAgents[target] < 0 && !(hasGeometry && boundaryBlocked(target, id, emptyCell = true))) {
                            targetAgents[target] = id
                            targetAges[target] = model.initialAgeOf(id)
                            resetPropertyValues(target, id)
                            createdCells.add(target)
                        }
                    }

                    is Action.AddNearby -> {
                        val id = action.entity.evalInt(evaluator)
                        if (entityForId(id) == null) continue
                        val count = action.count.evalInt(evaluator)
                        if (count <= 0) continue
                        val candidates = nearbyTargets(behaviour, index) { cell ->
                            targetAgents[cell] < 0 && !(hasGeometry && boundaryBlocked(cell, id, emptyCell = true))
                        }
                        repeat(minOf(count, candidates.size)) {
                            val target = candidates.removeAt(random.nextInt(index, candidates.size))
                            targetAgents[target] = id
                            targetAges[target] = model.initialAgeOf(id)
                            resetPropertyValues(target, id)
                            createdCells.add(target)
                        }
                    }

                    is Action.Remove -> {
                        val id = action.entity.evalInt(evaluator)
                        val dx = action.dx.evalInt(evaluator)
                        val dy = action.dy.evalInt(evaluator)
                        val walls = boundaryOf(behaviour)
                        val target = if (walls.isToric) offsetIndex(index, dx, dy)
                        else offsetIndexFor(behaviour, index, dx, dy) ?: continue
                        if (targetAgents[target] == id) {
                            targetAgents[target] = -1
                            targetAges[target] = -1
                        }
                    }

                    is Action.Property -> {
                        val from = propertyCell(action.from, index, reactiveCells, productCells, createdCells)
                        val to = propertyCell(action.to, index, reactiveCells, productCells, createdCells)
                        val source = propertyValueOf(from, action.property)
                        val destination = propertyValueOf(to, action.property)
                        // même propriété, même type, sur les deux agents : sinon rien n'est écrit
                        if (source != null && destination != null) {
                            when (action.operation) {
                                PropertyOperation.COPY -> setPropertyValueOf(to, action.property, source)
                                PropertyOperation.TRANSFER -> {
                                    setPropertyValueOf(to, action.property, source)
                                    defaultPropertyOf(from, action.property)?.let {
                                        setPropertyValueOf(from, action.property, it)
                                    }
                                }
                                PropertyOperation.ADD -> setPropertyValueOf(
                                    to, action.property, combinePropertyValues(source, destination, true)
                                )
                                PropertyOperation.SUB -> setPropertyValueOf(
                                    to, action.property, combinePropertyValues(source, destination, false)
                                )
                            }
                        }
                    }

                    is Action.PropertySet -> {
                        val cell = propertyCell(action.address, index, reactiveCells, productCells, createdCells)
                        // la valeur est une expression : nombre, booléen ou texte
                        action.value.evalPropertyValue(evaluator)?.let {
                            setPropertyValueOf(cell, action.property, it)
                        }
                    }

                    is Action.SetVariable -> {
                        val value = action.value.evalPropertyValue(evaluator) ?: continue
                        setGlobalVariableValue(action.name, value.toExpressionValue())
                    }

                    is Action.Move -> {
                        val id = action.entity.evalInt(evaluator)
                        val source = offsetIndexFor(behaviour, index, action.dx1.evalInt(evaluator), action.dy1.evalInt(evaluator)) ?: continue
                        val target = offsetIndexFor(behaviour, index, action.dx2.evalInt(evaluator), action.dy2.evalInt(evaluator)) ?: continue
                        // géométries : une case-frontière fermée pour ce type refuse le mouvement,
                        // à l'arrivée comme au départ (un agent dessus reste immobile)
                        if (targetAgents[source] == id &&
                            !(hasGeometry && (boundaryBlocked(target, id, from = source) || boundaryBlocked(source, id, from = source)))
                        ) {
                            val movedAge = targetAges[source]
                            when {
                                targetAgents[target] < 0 -> {
                                    targetAgents[target] = id
                                    targetAges[target] = movedAge
                                    copyPropertyValues(source, target)
                                    targetAgents[source] = -1
                                    targetAges[source] = -1
                                    // la case quittée reprend les valeurs par défaut de son type
                                    resetPropertyValues(source, id)
                                }
                                targetAgents[target] == id -> {
                                    // same type on the target: swap the two agents (and their ages)
                                    val targetAge = targetAges[target]
                                    targetAges[target] = movedAge
                                    targetAges[source] = targetAge
                                    swapPropertyValues(source, target)
                                }
                            }
                        }
                    }

                    is Action.SetField -> {
                        val fieldId = action.field.evalInt(evaluator)
                        val target = offsetIndex(index, action.dx.evalInt(evaluator), action.dy.evalInt(evaluator))
                        nextFields[fieldId]?.let { array ->
                            val field = model.fields.firstOrNull { it.id == fieldId }
                            val value = action.value.evalFloat(evaluator)
                            array[target] = if (field != null) projectField(field, value) else value
                        }
                    }

                    is Action.AddField -> {
                        val fieldId = action.field.evalInt(evaluator)
                        val target = offsetIndex(index, action.dx.evalInt(evaluator), action.dy.evalInt(evaluator))
                        nextFields[fieldId]?.let { array ->
                            val field = model.fields.firstOrNull { it.id == fieldId }
                            val value = array[target] + action.delta.evalFloat(evaluator)
                            array[target] = if (field != null) projectField(field, value) else value
                        }
                    }

                    is Action.SetBoundary -> applyBoundary(action, evaluator)

                    Action.Pause -> pauseRequested = true
                    is Action.TimedPause -> {
                        // kept for the models that still write meta-actions in a behaviour
                        val seconds = action.seconds.evalDouble(evaluator)
                        if (seconds > 0.0) {
                            pauseRequested = true
                            pauseDurationSeconds = max(pauseDurationSeconds, seconds)
                        }
                    }
                    Action.RunOneStep -> stepsRequested += 1
                    is Action.RunNStep -> {
                        // N <= 0 is ignored: it asks for no step at all
                        val count = action.count.evalInt(evaluator)
                        if (count > 0) stepsRequested += count
                    }
                    Action.Rewind -> rewindRequested = true
                    Action.Restart -> restartRequested = true

                    is Action.AddMany -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        if (entityForId(id) == null) continue
                        val candidates = ArrayList<Int>()
                        forEachShapeCell(worldRows(action.fill)) { slot ->
                            if (targetAgents[slot] < 0) candidates.add(slot)
                        }
                        repeat(minOf(action.count.evalInt(evaluator), candidates.size)) {
                            val slot = candidates.removeAt(random.nextInt(index, candidates.size))
                            targetAgents[slot] = id
                            targetAges[slot] = 0
                        }
                    }

                    is Action.AddRect -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        if (entityForId(id) == null) continue
                        // N positions drawn among the empty cells of the zone (selection sampling)
                        val candidates = ArrayList<Int>()
                        forEachShapeCell(
                            rectangleRows(
                                action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                                action.x2.evalInt(evaluator), action.y2.evalInt(evaluator), action.fill
                            )
                        ) { slot -> if (targetAgents[slot] < 0) candidates.add(slot) }
                        repeat(minOf(action.count.evalInt(evaluator), candidates.size)) {
                            val slot = candidates.removeAt(random.nextInt(index, candidates.size))
                            targetAgents[slot] = id
                            targetAges[slot] = 0
                        }
                    }

                    is Action.AddCircle -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        if (entityForId(id) == null) continue
                        // N positions drawn among the empty cells of the disc (selection sampling)
                        val candidates = ArrayList<Int>()
                        forEachShapeCell(
                            circleRows(
                                action.x.evalInt(evaluator), action.y.evalInt(evaluator),
                                action.radius.evalInt(evaluator), action.fill
                            )
                        ) { slot -> if (targetAgents[slot] < 0) candidates.add(slot) }
                        repeat(minOf(action.count.evalInt(evaluator), candidates.size)) {
                            val slot = candidates.removeAt(random.nextInt(index, candidates.size))
                            targetAgents[slot] = id
                            targetAges[slot] = 0
                        }
                    }

                    is Action.EraseRectAll -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        forEachShapeCell(
                            rectangleRows(
                                action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                                action.x2.evalInt(evaluator), action.y2.evalInt(evaluator), action.fill
                            )
                        ) { slot ->
                            targetAgents[slot] = -1
                            targetAges[slot] = -1
                        }
                    }

                    is Action.EraseCircleAll -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        forEachShapeCell(
                            circleRows(
                                action.x.evalInt(evaluator), action.y.evalInt(evaluator),
                                action.radius.evalInt(evaluator), action.fill
                            )
                        ) { slot ->
                            targetAgents[slot] = -1
                            targetAges[slot] = -1
                        }
                    }

                    is Action.EraseRect -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        forEachShapeCell(
                            rectangleRows(
                                action.x1.evalInt(evaluator), action.y1.evalInt(evaluator),
                                action.x2.evalInt(evaluator), action.y2.evalInt(evaluator), action.fill
                            )
                        ) { slot ->
                            if (targetAgents[slot] == id) {
                                targetAgents[slot] = -1
                                targetAges[slot] = -1
                            }
                        }
                    }

                    is Action.EraseCircle -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        forEachShapeCell(
                            circleRows(
                                action.x.evalInt(evaluator), action.y.evalInt(evaluator),
                                action.radius.evalInt(evaluator), action.fill
                            )
                        ) { slot ->
                            if (targetAgents[slot] == id) {
                                targetAgents[slot] = -1
                                targetAges[slot] = -1
                            }
                        }
                    }

                    is Action.EraseEntity -> {
                        if (!worldMatches(action.worldId, evaluator)) continue
                        val id = action.entity.evalInt(evaluator)
                        forEachShapeCell(worldRows(action.fill)) { slot ->
                            if (targetAgents[slot] == id) {
                                targetAgents[slot] = -1
                                targetAges[slot] = -1
                            }
                        }
                    }

                    is Action.SetActivation -> if (action.target == ActivationTarget.Behaviour) setActivation(
                        action.targetId.evalInt(evaluator), ActivationTarget.Behaviour, action.on
                    )

                    is Action.DrawLine, is Action.Grid, Action.Capture, is Action.WriteExport,
                    is Action.AsAgent, is Action.SensorAddRect, is Action.SensorAddCircle,
                    is Action.SensorAddPoint, is Action.SensorAddWorld,
                    is Action.SensorDrawLine, is Action.SensorEraseRect, is Action.SensorEraseCircle,
                    is Action.SensorEraseLine, is Action.SensorErasePoint,
                    is Action.SensorErase, is Action.SensorGrid, is Action.SensorPaste,
                    is Action.SetGeometryBoundary, is Action.AddPoint,
                    is Action.FieldPaint, is Action.FieldFill,
                    is Action.EraseLineAll, is Action.EraseLine, is Action.ErasePointAll, is Action.ErasePoint -> {
                        /* meta-actions: they belong to the simulation modifiers */
                    }

                    is Action.ClearField -> {
                        val fieldId = action.field.evalInt(evaluator)
                        val target = offsetIndex(index, action.dx.evalInt(evaluator), action.dy.evalInt(evaluator))
                        nextFields[fieldId]?.set(target, 0f)
                    }
                }
            } catch (e: Exception) {
                // invalid argument at runtime: ignore the action (diagnosed in the editor)
            }
        }
        // the neighbourhood of this cell is not the current context any more
        evaluator.spatialAgesAllowed = false
    }

    fun setIdAtIndex(index: Int, id: Int) {
        currentAgents[index] = id
        // un agent déposé naît avec l'âge initial et les propriétés par défaut de son type
        ages[index] = model.initialAgeOf(id)
        resetPropertyValues(index, id)
    }

    fun resetIdAtIndex(index: Int) {
        currentAgents[index] = -1
        ages[index] = -1
    }

    /** Valeur de la propriété [name] sur la case [index], null si la propriété n'existe pas. */
    fun propertyValue(index: Int, name: String): PropertyValue? =
        propertyStores[name]?.get(index, parallelUpdate && inStep)

    /** Écrit la propriété [name] de la case [index] (type incompatible : ignoré). */
    fun setPropertyValue(index: Int, name: String, value: PropertyValue) {
        propertyStores[name]?.set(index, value, parallelUpdate && inStep)
    }

    /** Valeur par défaut de [name] pour un agent de type [entityId]. */
    fun defaultPropertyValue(entityId: Int, name: String): PropertyValue? =
        model.entityForId(entityId)?.property(name)?.defaultValue

    /** Case désignée par une adresse de propriété, -1 quand elle n'existe pas. */
    private fun propertyCell(
        address: PropertyAddress,
        index: Int,
        reactiveCells: IntArray,
        productCells: IntArray = IntArray(0),
        createdCells: List<Int> = emptyList()
    ): Int = when (address) {
        is PropertyAddress.Reactive -> reactiveCells.getOrElse(address.index - 1) { -1 }
        is PropertyAddress.Product -> productCells.getOrElse(address.index - 1) { -1 }
        is PropertyAddress.Created -> createdCells.getOrElse(address.index - 1) { -1 }
        is PropertyAddress.Offset -> offsetIndex(index, address.dx, address.dy)
    }

    /** Propriété déclarée par l'agent de la case [cell], `age` comprise. */
    private fun declaredProperty(cell: Int, property: PropertyRef): AgentProperty? {
        if (cell < 0) return null
        // pendant un pas, un produit vient de naître : il n'existe que dans le tampon d'écriture,
        // et c'est SON type qui déclare les propriétés qu'on veut écrire (product(2), created(1))
        val agentsNow = if (parallelUpdate && inStep) nextAgents else currentAgents
        val entity = model.entityForId(agentsNow[cell]) ?: return null
        return when (property) {
            is PropertyRef.Named -> entity.property(property.name)
            is PropertyRef.Identified -> entity.propertyById(property.id)
        }
    }

    /** Valeur de [property] sur la case [cell] ; null si l'agent ne la déclare pas. */
    private fun propertyValueOf(cell: Int, property: PropertyRef): PropertyValue? {
        val declared = declaredProperty(cell, property) ?: return null
        if (declared.name == AGE_PROPERTY) return PropertyValue.Integer(ageAt(cell))
        return propertyValue(cell, declared.name)
    }

    /** Écrit [value] dans [property] sur la case [cell] ; false si l'agent ne la déclare pas. */
    private fun setPropertyValueOf(cell: Int, property: PropertyRef, value: PropertyValue): Boolean {
        val declared = declaredProperty(cell, property) ?: return false
        if (declared.name == AGE_PROPERTY) {
            val age = when (value) {
                is PropertyValue.Integer -> value.value
                is PropertyValue.Real -> value.value.toInt()
                else -> return false
            }
            setAgeAt(cell, age.coerceAtLeast(0))
            return true
        }
        setPropertyValue(cell, declared.name, value)
        return true
    }

    /** Valeur par défaut de [property] pour l'agent de la case [cell]. */
    private fun defaultPropertyOf(cell: Int, property: PropertyRef): PropertyValue? =
        declaredProperty(cell, property)?.defaultValue

    /**
     * Un agent apparaît sur la case [index] : ses propriétés prennent la valeur par défaut de son
     * type. `age` n'est pas concernée (elle vit dans [ages]).
     */
    /** Remet les propriétés de [index] à leurs valeurs par défaut pour un agent de [entityId]. */
    fun resetPropertyValues(index: Int, entityId: Int) {
        val entity = model.entityForId(entityId) ?: return
        val next = parallelUpdate && inStep
        entity.properties.forEach { property ->
            val store = propertyStores[property.name] ?: return@forEach
            val value = property.defaultValue ?: return@forEach
            store.set(index, value, next)
        }
    }

    /** Les valeurs suivent l'agent qui se déplace ou se transforme. */
    /** Recopie les propriétés d'une case vers une autre, dans le tampon du pas en cours. */
    fun copyPropertyValues(from: Int, to: Int) {
        if (from == to) return
        if (parallelUpdate && inStep) {
            // la source est lue dans l'état du début du pas, la destination écrite dans le tampon
            propertyStores.values.forEach { it.copyCurrentToNext(from, to) }
        } else {
            propertyStores.values.forEach { it.copyValues(from, to, false) }
        }
    }

    /** Échange les valeurs de deux cases (échange de deux agents de même type). */
    private fun swapPropertyValues(a: Int, b: Int) {
        if (a == b) return
        val next = parallelUpdate && inStep
        propertyStores.values.forEach { it.swapValues(a, b, next) }
    }

    /** Âge de l'agent de la case [index] (-1 si la case est vide). */
    fun ageAt(index: Int): Int = readAges.getOrElse(index) { -1 }

    /** Écrit l'âge de la case [index], dans le tampon que le pas courant utilise. */
    fun setAgeAt(index: Int, value: Int) {
        if (index < 0 || index >= ages.size) return
        val buffer = if (parallelUpdate && inStep) nextAges else ages
        buffer[index] = value
    }

    /** Returns all neighbours agents in all directions */
    fun neighbours(index: Int): List<Pair<Direction, Agent>> {
        val all = Direction.entries.toTypedArray()
        return List(all.size) { i ->
            val direction = all[i]
            direction to simulation.moveIndex(index, direction).let { id ->
                val fieldValues = if (model.fields.isEmpty()) emptyFloatArray
                else FloatArray(fieldMaxId + 1) { field(it).getOrNull(id) ?: 0f }
                Agent(id, direction, currentAgents[id], readAges[id], fieldValues)
            }
        }
    }

    fun entitiesCounts(): MutableMap<Int, Int> {
        val result = mutableMapOf<Int, Int>()
        for (i in currentAgents) {
            if (i >= 0) {
                result[i] = 1 + (result[i] ?: 0)
            }
        }
        return result
    }

    fun fieldAmounts(): Map<Int, Float> =
        fields.map { it.key to it.value.sum() }.toMap()

    val maxEntityCount: MutableMap<Int, Int> = entitiesCounts()

    var maxFieldAmount: MutableMap<Int, Float> = fields.map { it.key to 0f }.toMap().toMutableMap()

}

/** Receives the applicable behaviours, indexed by the cells they occupy. */
private interface BehaviourCollector {
    fun add(cellIndex: Int, behaviour: ApplicableBehavior)
}

/** Collector used by the parallel path: one list per cell, merged afterwards. */
private class MapCollector(val map: MutableMap<Int, MutableList<ApplicableBehavior>>) : BehaviourCollector {
    override fun add(cellIndex: Int, behaviour: ApplicableBehavior) {
        map.getOrPut(cellIndex) { mutableListOf() }.add(behaviour)
    }
}

/**
 * Allocation-free collector: one head index per cell, chained through [next], all reused
 * across steps. Cells are registered in index order, so the conflict resolution is
 * deterministic (the former implementation iterated a HashMap).
 */
private class FastCollector(private val dataSize: Int) : BehaviourCollector {
    private val pool = ArrayList<ApplicableBehavior>()
    private val touched = ArrayList<Int>()
    private var head = IntArray(dataSize) { -1 }
    private var next = IntArray(256)

    fun reset() {
        for (cell in touched) head[cell] = -1
        touched.clear()
        pool.clear()
    }

    override fun add(cellIndex: Int, behaviour: ApplicableBehavior) {
        if (head[cellIndex] < 0) touched.add(cellIndex)
        if (pool.size == next.size) next = next.copyOf(next.size * 2)
        next[pool.size] = head[cellIndex]
        head[cellIndex] = pool.size
        pool.add(behaviour)
    }

    /** Keeps one behaviour per cell at random, drops the others, and deduplicates. */
    fun resolve(random: SimulationRandom): List<ApplicableBehavior> {
        val excluded = HashSet<ApplicableBehavior>()
        for (cellIndex in touched) {
            var pointer = head[cellIndex]
            var count = 0
            while (pointer >= 0) {
                count += 1
                pointer = next[pointer]
            }
            if (count <= 1) continue
            val kept = random.nextInt(cellIndex, count)
            pointer = head[cellIndex]
            var index = 0
            while (pointer >= 0) {
                if (index != kept) excluded.add(pool[pointer])
                index += 1
                pointer = next[pointer]
            }
        }
        val result = LinkedHashSet<ApplicableBehavior>()
        for (behaviour in pool) if (behaviour !in excluded) result.add(behaviour)
        return result.toList()
    }
}
