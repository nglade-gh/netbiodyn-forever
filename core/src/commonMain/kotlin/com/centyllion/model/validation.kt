package com.centyllion.model

import com.centyllion.expression.parseExpression
import com.centyllion.i18n.Locale

/** Ids of the agents of this model: a entity list names them explicitly. */
private fun EntityModel.entityIds(): Set<Int> = entities.mapTo(mutableSetOf()) { it.id }

/**
 * Reports, on the formula that uses them, the four set predicates over the neighbourhood when the
 * model declares more agent types than their 32-bit mask can hold ([NEIGHBOUR_SET_MAX_TYPES]).
 *
 * The mask is an ordinary number at run time, so an overflowing model would simply answer a wrong
 * result: this diagnostic is the only place where the limit can be seen, hence the explicit
 * message rather than a silent truncation.
 */
private fun addNeighbourSetLimitProblem(
    source: ModelElement,
    property: String,
    formula: String,
    model: EntityModel,
    locale: Locale,
    result: MutableList<Problem>
) {
    if (model.entities.size <= NEIGHBOUR_SET_MAX_TYPES) return
    val used = runCatching { formula.parseExpression().neighbourSetUsed() }.getOrDefault(false)
    if (!used) return
    result.add(
        Problem(
            source, property, locale.i18n(
                "The neighbourhood set predicates (hasAnyOf, hasAllOf, hasOnly, hasExactly) encode at most %0 agent types, but this model declares %1: the mask cannot represent every type and the test would answer a wrong result. Reduce the model to %0 types or use count() instead.",
                NEIGHBOUR_SET_MAX_TYPES, model.entities.size
            )
        )
    )
}

/**
 * Recouvrements entre géométries aux conditions différentes (GEOMETRY.md §7) : la plus basse
 * dans l'explorateur (la dernière de la liste) l'emporte. Sans taille de grille connue (0),
 * rien n'est calculé.
 */
private fun addGeometryOverlapProblems(
    geometries: List<Geometry>, width: Int, height: Int, locale: Locale, result: MutableList<Problem>
) {
    if (width <= 0 || height <= 0) return
    val active = geometries.filter { it.enabled }
    if (active.size < 2) return
    val masks = active.map { it.mask(width, height) }
    for (i in active.indices) for (j in i + 1 until active.size) {
        if (active[i].targets == active[j].targets) continue
        var cells = 0
        for (cell in masks[i].indices) if (masks[i][cell] && masks[j][cell]) cells += 1
        if (cells > 0) result.add(
            Problem(
                active[j], "Shapes",
                locale.i18n(
                    "The geometries '%0' and '%1' overlap on %2 cells with different boundary conditions: '%1', lower in the explorer, wins",
                    active[i].label, active[j].label, cells
                ),
                warning = true
            )
        )
    }
}

fun EntityModel.diagnose(
    locale: Locale,
    width: Int = 0,
    height: Int = 0,
): List<Problem> = buildList {
    entities.forEach { it.diagnose(this@diagnose, locale, this) }
    // variables globales : nom, unicité et valeur initiale
    val variableNames = mutableSetOf<String>()
    variables.forEach { variable ->
        when {
            variable.name.isBlank() -> add(Problem(this@diagnose, "Variables", locale.i18n("A variable has no name")))
            !isPropertyName(variable.name) -> add(Problem(this@diagnose, "Variables", locale.i18n(
                "The variable name '%0' is invalid: a letter or _ first, then letters, digits or _, no space",
                variable.name
            )))
            !variableNames.add(variable.name) -> add(Problem(this@diagnose, "Variables", locale.i18n(
                "The variable '%0' is declared twice", variable.name
            )))
        }
        variable.valueProblem?.let { message ->
            add(Problem(this@diagnose, "Variables", locale.i18n(
                "Variable '%0': %1", variable.name, message
            )))
        }
    }
    // un nom de propriété porte un seul type dans tout le modèle : c'est ce qui permet de le
    // stocker une fois, et de transférer une valeur d'un type d'agent à un autre
    val types = mutableMapOf<String, MutableList<Pair<Entity, PropertyType>>>()
    entities.forEach { entity ->
        entity.properties.forEach { property ->
            types.getOrPut(property.name) { mutableListOf() }.add(entity to property.type)
        }
    }
    types.forEach { (name, declared) ->
        val distinct = declared.map { it.second }.distinct()
        if (distinct.size > 1) {
            val first = declared.first()
            val other = declared.first { it.second != first.second }
            add(
                Problem(
                    other.first, "Properties", locale.i18n(
                        "Property '%0' is a %1 on agent %2 and a %3 on agent %4: a property name " +
                            "has one type in the whole model",
                        name, first.second.name, first.first.label(), other.second.name, other.first.label()
                    )
                )
            )
        }
    }
    behaviours.forEach { it.diagnose(this@diagnose, locale, this) }
    fields.forEach { it.diagnose(this@diagnose, locale, this) }
    modifiers.forEach { it.diagnose(this@diagnose, locale, this) }
    measures.forEach { it.diagnose(this@diagnose, locale, this) }
    geometries.forEach { it.diagnose(this@diagnose, locale, this) }
    exports.forEach { it.diagnose(this@diagnose, locale, this) }
    equationSystems.forEach { it.diagnose(this@diagnose, locale, this) }
    diagnoseEquationSystemOverlaps(equationSystems, this@diagnose, locale, this)
    // recouvrement entre géométries aux conditions différentes : la plus basse dans l'explorateur l'emporte
    addGeometryOverlapProblems(geometries, width, height, locale, this)
}

/**
 * Diagnostics d'une mesure : une mesure qui n'observe rien, une forme dégénérée, une propriété
 * incomplète ou qui cite un agent ou une propriété d'agent inexistants, une cadence nulle.
 *
 * Aucune de ces erreurs n'empêche le chargement : la valeur fautive vaut simplement 0 à
 * l'exécution. C'est justement pourquoi elles doivent être dites ici — une courbe plate passerait
 * sinon pour un résultat.
 */
fun Measure.diagnose(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    if (name.isBlank()) {
        result.add(Problem(this, "Name", locale.i18n("A sensor has no name")))
    }

    if (model.measures.count { it.name == name && name.isNotBlank() } > 1) {
        result.add(
            Problem(
                this, "Name",
                locale.i18n(
                    "The sensor name '%0' is used twice: measure(id, \"name\") would be ambiguous", name
                )
            )
        )
    }

    if (shapes.isEmpty()) {
        result.add(
            Problem(
                this, "Shapes",
                locale.i18n("The sensor '%0' observes nothing: add a shape", label),
                warning = true
            )
        )
    }

    shapes.forEach { shape ->
        when (shape) {
            is MeasureShape.Circle -> if (shape.radius < 1) {
                result.add(
                    Problem(
                        this, "Shapes",
                        locale.i18n(
                            "A circle of radius %0 at (%1, %2) observes no cell: the radius must be at least 1",
                            shape.radius, shape.cx, shape.cy
                        )
                    )
                )
            }
            is MeasureShape.Stencil -> if (parseStencil(shape.text) is StencilParse.Rejected) {
                result.add(
                    Problem(
                        this, "Shapes",
                        locale.i18n("The stencil placed at (%0, %1) cannot be read", shape.x, shape.y)
                    )
                )
            }
            else -> Unit
        }
    }

    if (cadence < 1) {
        result.add(
            Problem(this, "Cadence", locale.i18n("The cadence must be at least one step, not %0", cadence))
        )
    }

    val names = mutableSetOf<String>()
    properties.forEach { property ->
        val label = property.name.ifBlank { "?" }
        when {
            property.name.isBlank() -> result.add(
                Problem(this, "Properties", locale.i18n("A sensor property has no name"))
            )
            !names.add(property.name) -> result.add(
                Problem(
                    this, "Properties",
                    locale.i18n("The sensor declares the property '%0' twice", property.name)
                )
            )
            property.operation == MeasureOperation.COUNT || property.operation == MeasureOperation.DENSITY -> {
                val entity = property.entity
                when {
                    entity == null -> result.add(
                        Problem(
                            this, "Properties",
                            locale.i18n("The property '%0' needs an agent type", label)
                        )
                    )
                    model.entityForId(entity) == null -> result.add(
                        Problem(
                            this, "Properties",
                            locale.i18n("The property '%0' cites the agent type %1, which does not exist", label, entity)
                        )
                    )
                }
            }
            property.operation == MeasureOperation.AREA -> {}
            else -> {
                val name = property.property
                when {
                    name.isNullOrBlank() -> result.add(
                        Problem(
                            this, "Properties",
                            locale.i18n("The property '%0' needs an agent property name", label)
                        )
                    )
                    model.entities.none { it.property(name) != null } -> result.add(
                        Problem(
                            this, "Properties",
                            locale.i18n("No agent type declares the property '%0', read by the measure property '%1'", name, label)
                        )
                    )
                }
            }
        }
    }
}

fun Entity.hasNoError(model: EntityModel, locale: Locale) =
    buildList { diagnose(model,locale, this) }.isEmpty()

/**
 * Ce que le diagnostic dit d'une géométrie : masque vide ou dégénéré, cibles qui citent un
 * agent ou un champ inexistant, mode D sans valeur, valeur sans D (GEOMETRY.md §7).
 */
fun Geometry.diagnose(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    if (name.isBlank()) {
        result.add(Problem(this, "Name", locale.i18n("A geometry has no name")))
    }
    if (shapes.isEmpty()) {
        result.add(
            Problem(this, "Shapes", locale.i18n("The geometry '%0' has no shape", label), warning = true)
        )
    }
    shapes.forEach { shape ->
        when (shape) {
            is MeasureShape.Circle -> if (shape.radius < 1) result.add(
                Problem(this, "Shapes", locale.i18n("A circle of radius %0 at (%1, %2) observes no cell: the radius must be at least 1", shape.radius, shape.cx, shape.cy))
            )
            is MeasureShape.Stencil -> if (parseStencil(shape.text) is StencilParse.Rejected) result.add(
                Problem(this, "Shapes", locale.i18n("The stencil placed at (%0, %1) cannot be read", shape.x, shape.y))
            )
            else -> Unit
        }
    }
    targets.forEach { target ->
        when (target) {
            is BoundaryTarget.Agent -> if (target.entity != null && model.entityForId(target.entity) == null) result.add(
                Problem(this, "Targets", locale.i18n("The geometry cites the agent type %0, which does not exist", target.entity))
            )
            is BoundaryTarget.Field -> {
                if (target.field != null && model.fields.none { it.id == target.field }) result.add(
                    Problem(this, "Targets", locale.i18n("The geometry cites the field %0, which does not exist", target.field))
                )
                if (target.mode == BoundaryFieldMode.DIRICHLET && target.value == null) result.add(
                    Problem(this, "Targets", locale.i18n("A Dirichlet boundary on a field needs a value"))
                )
                if (target.mode != BoundaryFieldMode.DIRICHLET && target.value != null) result.add(
                    Problem(this, "Targets", locale.i18n("A value only makes sense for a Dirichlet boundary"))
                )
            }
        }
        val predicate = when (target) {
            is BoundaryTarget.Agent -> target.predicate
            is BoundaryTarget.Field -> target.predicate
        }
        if (predicate.isNotBlank()) {
            validateBoundaryPredicate(predicate, model.entityIds(), model.variables)?.let { error ->
                result.add(Problem(this, "Targets", locale.i18n("Invalid predicate: %0", error)))
            }
        }
    }
}

fun Entity.diagnose(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    if (halfLife < 0) {
        result.add(Problem(this, "Half-life", locale.i18n("Half-life must be positive or zero")))
    }

    if (movementProbability < 0.0 || movementProbability > 1.0) {
        result.add(Problem(this, "Speed", locale.i18n("Speed must be between 0 and 1")))
    }

    // propriétés : la propriété intégrée age, puis les propriétés déclarées
    if (initialAge < 0) {
        result.add(Problem(this, "Age", locale.i18n("The initial age must be positive or zero, not %0", initialAge)))
    }
    val names = mutableSetOf<String>()
    properties.forEach { property ->
        when {
            property.name.isBlank() -> result.add(
                Problem(this, "Properties", locale.i18n("A property has no name"))
            )
            !isPropertyName(property.name) -> result.add(
                Problem(
                    this, "Properties",
                    locale.i18n(
                        "The property name '%0' is invalid: a letter or _ first, then letters, " +
                            "digits or _, no space and no other character", property.name
                    )
                )
            )
            property.name == AGE_PROPERTY -> result.add(
                Problem(this, "Properties", locale.i18n("'age' is built in: it cannot be declared again"))
            )
            !names.add(property.name) -> result.add(
                Problem(this, "Properties", locale.i18n("The property '%0' is declared twice", property.name))
            )
        }
        property.defaultProblem?.let { message ->
            result.add(Problem(this, "Properties", locale.i18n("Property '%0': %1", property.name, message)))
        }
    }

    fieldProductions.forEach { entry ->
        if (entry.value < -1 || entry.value > 1) {
            val field = model.fieldForId(entry.key)
            result.add(Problem(this, "Field production", locale.i18n("Field production for %0 must be between -1 and 1", field?.name ?: "")))
        }

        if ((fieldPermeable[entry.key] ?: 1f) <= 0f && entry.value != 0f) {
            val field = model.fieldForId(entry.key)
            result.add(Problem(this, "Field permeability", locale.i18n("Field permeability will prevent production for %0", field?.name ?: "")))
        }
    }

    fieldInfluences.forEach { entry ->
        if (entry.value < -1 || entry.value > 1) {
            val field = model.fieldForId(entry.key)
            result.add(Problem(this, "Field influence", locale.i18n("Field influence for %0 must be between -1 and 1", field?.name ?: "")))
        }
    }

    fieldPermeable.forEach {entry ->
        if (entry.value < 0 || entry.value > 1) {
            val field = model.fieldForId(entry.key)
            Problem(this, "Field permeability", locale.i18n("Field permeability for %0 must be between 0 and 1", field?.name ?: ""))
        }
    }
}

fun Behaviour.hasNoError(model: EntityModel, locale: Locale) =
    buildList { diagnose(model,locale, this) }.isEmpty()

fun Behaviour.diagnose(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    // ANY_AGENT est accepté pour le réactif principal : le comportement s'applique alors à tout
    // agent, quel que soit son type. Seuls les autres identifiants négatifs sont invalides.
    if (mainReactiveId < -1 && mainReactiveId != ANY_AGENT) {
        result.add(Problem(this, "Main Reactive", locale.i18n("Behaviour must have a main reactive")))
    }

    if (probability < 0.0 || probability > 1.0) {
        result.add(Problem(this, "Speed", locale.i18n("Speed must be between 0 and 1")))
    }

    if (agePredicate.constant < 0) {
        result.add(Problem(this, "Age Predicate", locale.i18n("Age predicate value must be positive or zero")))
    }

    agePredicates.forEach { predicate ->
        if (predicate.constant < 0) {
            result.add(Problem(this, "Age Predicate", locale.i18n("Age predicate value must be positive or zero")))
        }
    }

    fieldPredicates.forEach { predicate ->
        if (predicate.second.constant < 0f || predicate.second.constant > 1f) {
            val field = model.fieldForId(predicate.first)
            result.add(Problem(this, "Threshold", locale.i18n("Field threshold value for %0 must be between 0 and 1", field?.name ?: "")))
        }
    }

    agentCountPredicates.forEach { predicate ->
        if (predicate.entityId >= 0 && model.entityForId(predicate.entityId) == null) {
            result.add(Problem(this, "Agent Count", locale.i18n("Agent with id %0 doesn't exist for agent count predicate", predicate.entityId)))
        }
        if (predicate.count < 0) {
            result.add(Problem(this, "Agent Count", locale.i18n("Agent count predicate value must be positive or zero")))
        }
    }

    if (formula.isNotBlank()) {
        val error = validatePredicateFormula(formula, model.entityIds(), model.variables)
        if (error != null) {
            result.add(Problem(this, "Predicate", error))
        } else {
            addNeighbourSetLimitProblem(this, "Predicate", formula, model, locale, result)
        }
    }

    if (actions.isNotBlank()) {
        val error = validateActionFormula(actions)
        if (error != null) {
            result.add(Problem(this, "Actions", error))
        }
    }

    reaction.forEachIndexed { index, reaction ->
        reaction.diagnose(model, this, index+1, locale, result)
    }

    // lignes « Propriétés » du produit principal
    transfers.forEach { transfer ->
        if (transfer.sourceReactive > reactiveCount) {
            result.add(Problem(this, "Properties", locale.i18n(
                "Reactive %0 doesn't exist: this behaviour has %1", transfer.sourceReactive, reactiveCount
            )))
        } else {
            transfer.diagnose(reactiveEntityId(transfer.sourceReactive), mainProductId, this, locale, model, result)
        }
    }

    // Check for meaningless behaviour: None -> None
    if (mainReactiveId == -1 && mainProductId == -1 && reaction.all { it.reactiveId == -1 && it.productId == -1 }) {
        // with actions the behaviour is not inert: it acts on the simulation (SetField…)
        // without producing any agent, which is legitimate but worth an explicit warning
        val message = if (actions.isBlank()) "Behaviour has no effect (None -> None)"
        else "Behaviour produces no agent (None -> None): its actions alone act on the simulation, for example SetField(0, 0, 0, 1), possibly under a predicate on the simulation step."
        result.add(Problem(this, "Meaningless", locale.i18n(message), warning = actions.isNotBlank()))
    }
}

fun Reaction.diagnose(model: EntityModel, behaviour: Behaviour, index: Int, locale: Locale, result: MutableList<Problem>) {
    // the reactive may be a entity id, -1 (an empty neighbour cell) or ANY_AGENT, which names
    // any occupied neighbour whatever its entity
    when {
        reactiveId == ANY_AGENT -> Unit
        reactiveId == -1 -> Unit
        reactiveId >= 0 -> if (model.entityForId(reactiveId) == null) {
            result.add(Problem(behaviour, "Reactive Id", locale.i18n("Agent with id %0 doesn't exist for reactive %1", reactiveId, index)))
        }
        else -> result.add(
            Problem(behaviour, "Reactive Id", locale.i18n(
                "Invalid id %0 for reactive %1: a reactive is an agent id, none (-1) or any agent (%2)",
                reactiveId, index, ANY_AGENT
            ))
        )
    }

    // a product is always a concrete entity (or -1 for no product): "any agent" names a
    // neighbour to replace, so it has no meaning on the product side
    when {
        productId == ANY_AGENT -> result.add(
            Problem(behaviour, "Product Id", locale.i18n(
                "Any agent can only be a reactive of a reaction, never its product (reactive %0)", index
            ))
        )
        productId >= 0 -> if (model.entityForId(productId) == null) {
            result.add(Problem(behaviour, "Product Id", locale.i18n("Agent with id %0 doesn't exist for reactive %1", productId, index)))
        }
        productId == -1 -> Unit
        else -> result.add(
            Problem(behaviour, "Product Id", locale.i18n(
                "Invalid id %0 for the product of reactive %1: a product is an agent id or none (-1)", productId, index
            ))
        )
    }

    if (allowedDirection.isEmpty()) {
        result.add(Problem(behaviour, "Direction", locale.i18n("No direction allowed for reactive %0", index)))
    }

    // lignes « Propriétés » de ce produit : la source est un réactif du comportement
    transfers.forEach { transfer ->
        transfer.diagnose(
            behaviour.reactiveEntityId(transfer.sourceReactive), productId, behaviour, locale, model, result
        )
    }
}

/**
 * Contrôle d'une ligne « Propriétés » : le réactif source existe, et les deux types d'agents
 * déclarent la **même propriété, du même type** — c'est la condition pour que l'opération ait un
 * sens. Un réactif « n'importe quel agent » ou vide n'a pas de type connu : le contrôle est alors
 * laissé à l'exécution, qui ignore l'opération si les types ne se correspondent pas.
 */
fun PropertyTransfer.diagnose(
    sourceEntityId: Int, destinationEntityId: Int, owner: ModelElement, locale: Locale,
    model: EntityModel, result: MutableList<Problem>
) {
    val source = model.entityForId(sourceEntityId) ?: return
    val destination = model.entityForId(destinationEntityId) ?: return
    // « toutes » : il faut au moins une propriété commune, sinon la ligne ne ferait rien
    if (property == ALL_PROPERTIES) {
        val shared = destination.properties.count { candidate ->
            source.property(candidate.name)?.type == candidate.type
        }
        if (shared == 0) {
            result.add(Problem(owner, "Properties", locale.i18n(
                "Agents %0 and %1 share no property of the same type: 'all properties' would do nothing",
                source.label(), destination.label()
            )))
        }
        return
    }
    val from = source.property(property)
    if (from == null) {
        result.add(Problem(owner, "Properties", locale.i18n(
            "Agent %0 has no property '%1'", source.label(), property
        )))
        return
    }
    val to = destination.property(property)
    if (to == null) {
        result.add(Problem(owner, "Properties", locale.i18n(
            "Agent %0 has no property '%1'", destination.label(), property
        )))
        return
    }
    if (from.type != to.type) {
        result.add(Problem(owner, "Properties", locale.i18n(
            "Property '%0' is a %1 on agent %2 and a %3 on agent %4: an operation needs the same type",
            property, from.type.name, source.label(), to.type.name, destination.label()
        )))
        return
    }
    if (operation.arithmetic && !from.type.numeric) {
        result.add(Problem(owner, "Properties", locale.i18n(
            "%0 needs a numeric property, and '%1' is a %2 on agent %3",
            operation.name.lowercase(), property, from.type.name, source.label()
        )))
    }
}

fun Field.diagnose(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    if (halfLife < 0) {
        result.add(Problem(this, "Half-life", locale.i18n("Half-life must be positive or zero")))
    }

    if (speed < 0.0 || speed > 1.0) {
        result.add(Problem(this, "Diffusion", locale.i18n("Diffusion must be between 0 and 1")))
    }

    if (range == FieldRange.UNIT && (sign == FieldSignConstraint.NON_POSITIVE || sign == FieldSignConstraint.NEGATIVE)) {
        result.add(Problem(this, "Domain", locale.i18n("The unit domain [0, 1] conflicts with a non-positive sign constraint")))
    }

    val walls = effectiveWalls
    for (side in 0..3) {
        if (walls.state(side) == FieldWallState.DIRICHLET) {
            val value = walls.value(side)
            if (!allows(value)) {
                result.add(Problem(this, "Boundary conditions", locale.i18n(
                    "The Dirichlet value %0 of field '%1' is outside its domain or violates its sign constraint", value, name
                )))
            }
        }
    }

    if (formula.isNotBlank()) {
        val error = validateNumericFormula(formula, model.entityIds(), model.variables)
        if (error != null) {
            result.add(Problem(this, "Formula", error))
        } else {
            addNeighbourSetLimitProblem(this, "Formula", formula, model, locale, result)
        }
    }
}

/**
 * Diagnoses a simulation modifier: its condition (the only place where the state tests are
 * allowed) and its actions (meta-actions only). Without this, a formula the simulator cannot
 * parse would be silently ignored at run time instead of being reported in the editor.
 */
fun SimulationModifier.diagnose(model: EntityModel, locale: Locale, result: MutableList<Problem>) {
    if (formula.isNotBlank()) {
        validateModifierCondition(formula, model.variables)?.let { result.add(Problem(this, "Condition", it)) }
    }
    if (actions.isNotBlank()) {
        validateModifierActions(actions)?.let { result.add(Problem(this, "Actions", it)) }
    }
}
