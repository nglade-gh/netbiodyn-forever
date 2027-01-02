package com.centyllion.client.controller.model

import bulma.*
import bulma.extension.Switch
import com.centyllion.client.controller.utils.EditableStringController
import com.centyllion.client.controller.utils.blockSeparator
import com.centyllion.client.controller.utils.blockTitle
import com.centyllion.client.controller.utils.editorBox
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.EquationSystem
import com.centyllion.model.EquationTarget
import com.centyllion.model.EntityModel
import com.centyllion.model.SYSTEM_KIND_FIELD
import com.centyllion.model.SYSTEM_KIND_FORMULA
import com.centyllion.model.SYSTEM_KIND_KERNEL
import com.centyllion.model.SYSTEM_KIND_ODE
import com.centyllion.model.SYSTEM_METHOD_EULER
import com.centyllion.model.SYSTEM_TARGET_AGENT
import com.centyllion.model.SYSTEM_TARGET_FIELD
import com.centyllion.model.SYSTEM_TARGET_VARIABLES
import com.centyllion.model.SystemEquation
import com.centyllion.model.SystemKernel
import com.centyllion.model.diagnose
import com.centyllion.model.validateSystemRate
import com.centyllion.model.Field as ModelField
import kotlin.properties.Delegates.observable
import bulma.Field as BField
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.events.Event

/**
 * Éditeur d'un système d'équations (onglet Modèle) : identité (nom, description, activation,
 * nature, pas et sous-pas), puis un bloc qui dépend de la nature :
 *
 * - **EDO** : cible (propriétés numériques d'un type d'agent ou variables globales), états cochés
 *   et une ligne `d(état)/dt = taux` par état ;
 * - **EDP** : champs ciblés cochés et une ligne `d(champ)/dt = taux` par champ, `laplacian(nom)`
 *   disponible ; les champs et les variables globales se lisent par leur nom nu ; le champ ignore
 *   sa diffusion et sa demi-vie intégrées ;
 * - **Champ** : équation de taux ajoutée à l'évolution intégrée du champ (diffusion, production,
 *   demi-vie) ; c'est là qu'est déplacée la formule historique d'un champ ;
 * - **Noyau** : un champ cible et les paramètres Lenia ou SmoothLife.
 *
 * Comme les autres éditeurs, les lignes d'équations ne sont reconstruites qu'à l'ajout ou au retrait
 * d'un état (case cochée, type d'agent, liste de champs, nature, preset) : une saisie en cours ne
 * perd ni le curseur ni le focus. Chaque taux est validé par `validateSystemRate`, le même
 * contrôle que le diagnostic du modèle, et le détail du diagnostic est affiché en bas.
 */
class EquationSystemEditController(
    initialData: EquationSystem,
    initialContext: EntityModel,
    val page: BulmaPage,
    var onUpdate: (old: EquationSystem, new: EquationSystem, controller: EquationSystemEditController) -> Unit = { _, _, _ -> }
) : Controller<EquationSystem, EntityModel, Div> {

    override var data: EquationSystem by observable(initialData) { _, old, new ->
        if (old != new) {
            nameController.data = new.name
            descriptionController.data = new.description
            enabledSwitch.checked = new.enabled
            dtController.data = formatNumber(new.dt)
            substepsController.data = "${new.substeps}"
            onUpdate(old, new, this@EquationSystemEditController)
        }
        refresh()
    }

    override var context: EntityModel by observable(initialContext) { _, old, new ->
        if (old != new) refresh()
    }

    override var readOnly: Boolean by observable(false) { _, _, new ->
        nameController.readOnly = new
        descriptionController.readOnly = new
        dtController.readOnly = new
        substepsController.readOnly = new
        enabledSwitch.disabled = new
        kindSelect.disabled = new
        // les cases et les contrôles dépendant de la nature ne sont pas gardés en champs : on les
        // reconstruit avec le nouvel état de lecture
        renderKind()
    }

    // ------------------------------------------------------------------ informations

    val enabledSwitch = Switch(
        page.i18n("Active"), checked = data.enabled, rounded = true, outlined = true
    ) { _, checked -> this.data = this.data.copy(enabled = checked) }

    val nameController = EditableStringController(data.name, page.i18n("Name")) { _, new, _ ->
        this.data = this.data.copy(name = new)
    }

    val descriptionController = EditableStringController(data.description, page.i18n("Description"), columns = 40) { _, new, _ ->
        this.data = this.data.copy(description = new)
    }

    val dtController = EditableStringController(
        formatNumber(data.dt), page.i18n("Step (dt)"), columns = 5,
        isValid = { text ->
            val value = parseDecimal(text)
            when {
                value == null || !value.isFinite() -> page.i18n("A number is expected")
                value <= 0.0 -> page.i18n("dt must be a positive finite number")
                else -> null
            }
        }
    ) { _, new, _ ->
        parseDecimal(new)?.takeIf { it.isFinite() && it > 0.0 }?.let { this.data = this.data.copy(dt = it) }
    }

    val substepsController = EditableStringController(
        "${data.substeps}", page.i18n("Substeps"), columns = 4,
        isValid = { text ->
            val value = text.trim().toIntOrNull()
            when {
                value == null -> page.i18n("An integer is expected")
                value !in 1..100 -> page.i18n("Substeps must be between 1 and 100")
                else -> null
            }
        }
    ) { _, new, _ ->
        new.trim().toIntOrNull()?.takeIf { it in 1..100 }?.let { this.data = this.data.copy(substeps = it) }
    }

    private val kinds = listOf(SYSTEM_KIND_ODE, SYSTEM_KIND_FIELD, SYSTEM_KIND_KERNEL, SYSTEM_KIND_FORMULA)

    private fun kindLabel(kind: String): String = page.i18n(when (kind) {
        SYSTEM_KIND_ODE -> "ODE"
        SYSTEM_KIND_FIELD -> "PDE"
        SYSTEM_KIND_KERNEL -> "Kernel"
        SYSTEM_KIND_FORMULA -> "Field formula"
        else -> kind
    })

    val kindSelect = Select(
        currentFirst(kinds, data.kind).map { Option(kindLabel(it), it) }, rounded = true
    ) { _: Event, selected: List<Option> ->
        val chosen = selected.firstOrNull()?.value ?: return@Select
        if (chosen != data.kind) {
            this.data = withKind(data, chosen)
            renderKind()
        }
    }

    // ------------------------------------------------------------------ bloc selon la nature

    private val kindBody = Div()

    /** Messages d'erreur des lignes d'équations, mis à jour par [refresh] sans reconstruire la ligne. */
    private val rateErrors = mutableMapOf<String, Label>()

    /** Messages d'erreur des conditions initiales, par nom de champ. */
    private val initialErrors = mutableMapOf<String, Label>()

    /** Contrôleurs de taux par état, exposés aux tutoriels (champ de saisie à guider). */
    private val rateControllers = mutableMapOf<String, EditableStringController>()

    fun rateController(state: String): EditableStringController? = rateControllers[state]

    /** Contrôleurs de conditions initiales par champ, exposés aux tutoriels. */
    private val initialControllers = mutableMapOf<String, EditableStringController>()

    fun initialController(state: String): EditableStringController? = initialControllers[state]

    private fun renderKind() {
        rateErrors.clear()
        initialErrors.clear()
        rateControllers.clear()
        initialControllers.clear()
        kindBody.body = when (data.kind) {
            SYSTEM_KIND_ODE -> renderOde()
            SYSTEM_KIND_FIELD -> renderField(formulaKind = false)
            SYSTEM_KIND_FORMULA -> renderField(formulaKind = true)
            SYSTEM_KIND_KERNEL -> renderKernel()
            else -> listOf(warning(page.i18n("Unknown equation system kind '%0'", data.kind)))
        }
    }

    private fun renderOde(): List<BulmaElement> = buildList {
        add(blockTitle(page.i18n("Target")))
        val targetKinds = listOf(SYSTEM_TARGET_AGENT, SYSTEM_TARGET_VARIABLES)
        val targetKindSelect = Select(
            currentFirst(targetKinds, data.target.kind).map {
                Option(page.i18n(if (it == SYSTEM_TARGET_AGENT) "Agent properties" else "Global variables"), it)
            },
            rounded = true
        ) { _: Event, selected: List<Option> ->
            val chosen = selected.firstOrNull()?.value ?: return@Select
            val current = this@EquationSystemEditController.data
            if (chosen != current.target.kind) {
                this@EquationSystemEditController.data = withOdeTargetKind(current, chosen)
                renderKind()
            }
        }
        targetKindSelect.disabled = readOnly
        add(HorizontalField(Label(page.i18n("Target")), BField(Control(targetKindSelect))))

        if (data.target.kind == SYSTEM_TARGET_AGENT) {
            add(HorizontalField(Label(page.i18n("Agent type")), agentSelect()))
            add(Label(page.i18n("State properties")))
            add(stateCheckboxes(numericProperties(), "No numeric property on this agent type"))
            add(note(page.i18n("Only the declared numeric properties are offered: age and non-numeric properties cannot be integrated by an ODE.")))
        } else {
            add(Label(page.i18n("Global variables")))
            add(stateCheckboxes(numericVariables(), "No numeric global variable in the model"))
        }

        add(blockTitle(page.i18n("Equations")))
        if (data.equations.isEmpty()) {
            add(note(page.i18n("Check at least one state: each selected state gets a line d(state)/dt = rate.")))
        } else {
            addAll(equationRows(hint = "-v"))
        }
        add(note(page.i18n("The rate is a formula on the states and the global variables; for example -v or 0.1 * y.")))
    }

    private fun renderField(formulaKind: Boolean): List<BulmaElement> = buildList {
        add(blockTitle(page.i18n("Target fields")))
        val fields = context.fields.filter { it.name.isNotBlank() }
        if (fields.isEmpty()) {
            add(warning(page.i18n("No named field in the model: create a field and give it a name before driving it by an equation.")))
        } else {
            add(fieldCheckboxes(fields))
            fields.filter { it.id in data.target.fields }.forEach { field ->
                addAll(fieldWarnings(field, kernel = false, formulaKind = formulaKind))
            }
        }
        add(blockTitle(page.i18n("Equations")))
        if (data.equations.isEmpty()) {
            add(note(page.i18n("Check at least one field: each selected field gets a line d(field)/dt = rate.")))
        } else {
            val hint = if (formulaKind) "0.5 * sin(x / 10 + step / 5) - current"
                       else "0.2 * laplacian(State) + State * (1 - State)"
            addAll(equationRows(hint = hint))
        }
        if (formulaKind) {
            add(note(page.i18n("This rate is added to the field's built-in diffusion, production and half-life; laplacian is reserved to PDE systems. The historical field formula becomes such an equation, with rate (formula) - current and dt 1.")))
        } else {
            add(note(page.i18n("The rate names the fields directly and may use laplacian(name), gradx(name), grady(name), chemotaxis(n, c, chi, g0) and agent(x, y). A driven field ignores its own formula, diffusion and half-life.")))
        }

        add(blockTitle(page.i18n("Initial conditions")))
        val targeted = context.fields.filter { it.name.isNotBlank() && it.id in data.target.fields }
        if (targeted.isEmpty()) {
            add(note(page.i18n("Check a field to give it an initial condition.")))
        } else {
            addAll(initialRows(targeted.map { it.name }))
            add(initialNote())
        }
    }

    private fun renderKernel(): List<BulmaElement> = buildList {
        val kernel = data.kernel ?: SystemKernel()
        add(blockTitle(page.i18n("Target field")))
        add(HorizontalField(Label(page.i18n("Field")), kernelFieldSelect()))
        context.fieldForId(data.target.fields.firstOrNull() ?: -1)?.let { field ->
            addAll(fieldWarnings(field, kernel = true))
        }

        add(blockTitle(page.i18n("Kernel")))
        val presets = listOf("lenia", "smoothlife")
        val presetSelect = Select(
            currentFirst(presets, kernel.preset).map {
                Option(page.i18n(if (it == "lenia") "Lenia" else "SmoothLife"), it)
            },
            rounded = true
        ) { _: Event, selected: List<Option> ->
            val chosen = selected.firstOrNull()?.value ?: return@Select
            val current = this@EquationSystemEditController.data
            if (chosen != (current.kernel?.preset ?: kernel.preset)) {
                // changer de preset repart des valeurs par défaut du preset choisi
                this@EquationSystemEditController.data =
                    current.copy(kernel = SystemKernel(preset = chosen), equations = emptyList())
                renderKind()
            }
        }
        presetSelect.disabled = readOnly
        add(HorizontalField(Label(page.i18n("Kernel preset")), BField(Control(presetSelect))))

        if (kernel.preset == "smoothlife") {
            add(HorizontalField(Label(page.i18n("Inner radius")), intKernelField(
                kernel.innerRadius, page.i18n("Inner radius"),
                validate = { value -> if (value < 0) page.i18n("SmoothLife inner radius must be zero or more") else null }
            ) { value -> updateKernel { it.copy(innerRadius = value) } }.container))
            add(HorizontalField(Label(page.i18n("Radius")), intKernelField(
                kernel.radius, page.i18n("Radius"),
                validate = { value ->
                    when {
                        value < 1 -> page.i18n("Kernel radius must be between 1 and 64")
                        value <= (data.kernel?.innerRadius ?: 0) -> page.i18n("SmoothLife needs 0 <= innerRadius < radius")
                        else -> null
                    }
                }
            ) { value -> updateKernel { it.copy(radius = value) } }.container))
            add(HorizontalField(Label(page.i18n("Birth 1")), doubleKernelField(kernel.birth1) { v -> updateKernel { it.copy(birth1 = v) } }.container))
            add(HorizontalField(Label(page.i18n("Birth 2")), doubleKernelField(kernel.birth2) { v -> updateKernel { it.copy(birth2 = v) } }.container))
            add(HorizontalField(Label(page.i18n("Survival 1")), doubleKernelField(kernel.survival1) { v -> updateKernel { it.copy(survival1 = v) } }.container))
            add(HorizontalField(Label(page.i18n("Survival 2")), doubleKernelField(kernel.survival2) { v -> updateKernel { it.copy(survival2 = v) } }.container))
            add(HorizontalField(Label(page.i18n("Alpha N")), doubleKernelField(
                kernel.alphaN,
                validate = { value -> if (value <= 0.0) page.i18n("SmoothLife sigmoid widths must be positive") else null }
            ) { v -> updateKernel { it.copy(alphaN = v) } }.container))
            add(HorizontalField(Label(page.i18n("Alpha M")), doubleKernelField(
                kernel.alphaM,
                validate = { value -> if (value <= 0.0) page.i18n("SmoothLife sigmoid widths must be positive") else null }
            ) { v -> updateKernel { it.copy(alphaM = v) } }.container))
        } else {
            add(HorizontalField(Label(page.i18n("Radius")), intKernelField(
                kernel.radius, page.i18n("Radius"),
                validate = { value -> if (value !in 1..64) page.i18n("Kernel radius must be between 1 and 64") else null }
            ) { value -> updateKernel { it.copy(radius = value) } }.container))
            val cores = listOf("polynomial", "exponential", "rectangular")
            val coreSelect = Select(
                currentFirst(cores, kernel.core).map { Option(page.i18n(it), it) }, rounded = true
            ) { _: Event, selected: List<Option> ->
                val chosen = selected.firstOrNull()?.value ?: return@Select
                if (chosen != (data.kernel?.core ?: "")) updateKernel { it.copy(core = chosen) }
            }
            coreSelect.disabled = readOnly
            add(HorizontalField(Label(page.i18n("Core")), BField(Control(coreSelect))))
            add(HorizontalField(Label(page.i18n("Rank")), intKernelField(
                kernel.rank, page.i18n("Rank"),
                validate = { value -> if (value !in 1..8) page.i18n("Kernel rank must be between 1 and 8") else null }
            ) { value -> updateKernel { it.copy(rank = value) } }.container))
            add(HorizontalField(Label(page.i18n("Beta (peaks)")), betaField(kernel.beta).container))
            val growths = listOf("gaussian", "polynomial", "rectangular")
            val growthSelect = Select(
                currentFirst(growths, kernel.growth).map { Option(page.i18n(it), it) }, rounded = true
            ) { _: Event, selected: List<Option> ->
                val chosen = selected.firstOrNull()?.value ?: return@Select
                if (chosen != (data.kernel?.growth ?: "")) updateKernel { it.copy(growth = chosen) }
            }
            growthSelect.disabled = readOnly
            add(HorizontalField(Label(page.i18n("Growth")), BField(Control(growthSelect))))
            add(HorizontalField(Label(page.i18n("Mu")), doubleKernelField(kernel.mu) { v -> updateKernel { it.copy(mu = v) } }.container))
            add(HorizontalField(Label(page.i18n("Sigma")), doubleKernelField(
                kernel.sigma,
                validate = { value -> if (value <= 0.0) page.i18n("Growth width sigma must be positive") else null }
            ) { v -> updateKernel { it.copy(sigma = v) } }.container))
        }
        add(note(page.i18n("Lenia combines rings of neighbours (radius, core, rank, beta) and a growth function (mu, sigma). SmoothLife compares the inner and outer averages (radius, innerRadius) to sigmoid thresholds (birth, survival, alpha).")))

        add(blockTitle(page.i18n("Initial condition")))
        val targetField = context.fieldForId(data.target.fields.firstOrNull() ?: -1)
        val fieldName = targetField?.name?.takeIf { it.isNotBlank() }
        if (targetField == null || fieldName == null) {
            add(note(page.i18n("Choose a named field to give it an initial condition.")))
        } else {
            addAll(initialRows(listOf(fieldName)))
            add(initialNote())
        }
    }

    /** Une ligne par champ cible : expression de condition initiale, vide = champ inchangé. */
    private fun initialRows(names: List<String>): List<BulmaElement> = names.map { name ->
        val controller = EditableStringController(
            data.initial[name] ?: "", "x == 20 && y == 20 ? 1 : 0", readOnly = readOnly, columns = 26,
            isValid = { value ->
                val expression = value.trim()
                if (expression.isEmpty()) null
                else runCatching { validateSystemRate(data, SystemEquation(name, expression), context) }.getOrNull()
            }
        ) { _, new, _ -> setInitial(name, new) }
        controller.container.root.style.flex = "1"

        val error = Label("").apply {
            root.classList.add("is-size-7", "has-text-danger")
            root.style.marginLeft = "0.4rem"
            root.style.flex = "none"
        }
        initialErrors[name] = error
        initialControllers[name] = controller

        Level(
            left = listOf(Label("$name (x, y) =").apply { root.classList.add("has-text-weight-bold") }),
            center = listOf(controller.container, error),
            mobile = true
        )
    }

    private fun initialNote() = note(page.i18n(
        "Evaluated cell by cell at the first step, with the variables x, y and step available. Step 1 only initialises the field, without applying the dynamics; an empty expression leaves the field unchanged."
    ))

    private fun setInitial(name: String, value: String) {
        val expression = value.trim()
        val initial = data.initial.toMutableMap()
        if (expression.isEmpty()) initial.remove(name) else initial[name] = expression
        val updated = data.copy(initial = initial)
        if (updated != data) this.data = updated
    }

    private fun initialProblem(name: String): String? {
        val expression = data.initial[name]?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { validateSystemRate(data, SystemEquation(name, expression), context) }.getOrNull()
    }

    // ------------------------------------------------------------------ cibles

    /**
     * Bulma Kotlin 0.5 a un défaut dans `Checkbox.disabled` : son setter force l'état désactivé
     * sans tenir compte de la valeur reçue, ce qui rend les cases inutilisables dès le premier
     * rendu. On pilote directement l'entrée et l'attribut de la racine.
     */
    private fun Checkbox.setDisabled(disabled: Boolean) {
        (root.querySelector("input") as? HTMLInputElement)?.disabled = disabled
        if (disabled) root.setAttribute("disabled", "") else root.removeAttribute("disabled")
    }

    private fun currentFirst(entries: List<String>, current: String): List<String> =
        if (current in entries) listOf(current) + entries.filter { it != current } else entries

    private fun agentSelect(): BField {
        val entities = context.entities
        if (entities.isEmpty()) {
            return BField(Label(page.i18n("No agent type")).apply { root.classList.add("has-text-danger") })
        }
        val current = entities.firstOrNull { it.id == data.target.entity } ?: entities.first()
        val ordered = listOf(current) + entities.filter { it.id != current.id }
        val select = Select(
            ordered.map { Option("${it.label()} (${it.id})", "${it.id}") }, rounded = true
        ) { _: Event, selected: List<Option> ->
            val id = selected.firstOrNull()?.value?.toIntOrNull() ?: return@Select
            if (id != data.target.entity) {
                this.data = data.copy(
                    target = EquationTarget(kind = SYSTEM_TARGET_AGENT, entity = id),
                    equations = emptyList()
                )
                renderKind()
            }
        }
        select.disabled = readOnly
        return BField(Control(select))
    }

    private fun numericProperties(): List<String> {
        val entity = context.entityForId(data.target.entity) ?: return emptyList()
        return entity.properties
            .filter { it.type.numeric && it.type.arity == 1 }
            .map { it.name }
            .distinct()
    }

    private fun numericVariables(): List<String> =
        context.variables.filter { it.type.numeric && it.type.arity == 1 }.map { it.name }.distinct()

    /** Cases à cocher des états d'une EDO : chaque case ajoute ou retire une ligne d'équation. */
    private fun stateCheckboxes(names: List<String>, emptyMessage: String): BulmaElement {
        if (names.isEmpty()) {
            return warning(page.i18n(emptyMessage))
        }
        val selected = when {
            data.kind == SYSTEM_KIND_ODE && data.target.kind == SYSTEM_TARGET_VARIABLES -> data.target.variables
            else -> data.target.properties
        }
        val column = Div().apply {
            root.style.setProperty("display", "flex")
            root.style.setProperty("flex-wrap", "wrap")
            root.style.setProperty("gap", "0.4rem 1rem")
        }
        column.body = names.map { name ->
            val box = Checkbox(name, name in selected) { _, checked -> toggleState(name, checked) }
            box.setDisabled(readOnly)
            BField(Control(box))
        }
        return column
    }

    /** Cases à cocher des champs pilotés : chaque case ajoute ou retire une ligne d'équation. */
    private fun fieldCheckboxes(fields: List<ModelField>): BulmaElement {
        val column = Div().apply {
            root.style.setProperty("display", "flex")
            root.style.setProperty("flex-wrap", "wrap")
            root.style.setProperty("gap", "0.4rem 1rem")
        }
        column.body = fields.map { field ->
            val box = Checkbox("${field.name} (${field.id})", field.id in data.target.fields) { _, checked ->
                toggleField(field, checked)
            }
            box.setDisabled(readOnly)
            BField(Control(box))
        }
        return column
    }

    private fun kernelFieldSelect(): BField {
        val fields = context.fields
        if (fields.isEmpty()) {
            return BField(Label(page.i18n("No field")).apply { root.classList.add("has-text-danger") })
        }
        val currentId = data.target.fields.firstOrNull()
        val current = fields.firstOrNull { it.id == currentId } ?: fields.first()
        val ordered = listOf(current) + fields.filter { it.id != current.id }
        val select = Select(
            ordered.map { Option("${it.label()} (${it.id})", "${it.id}") }, rounded = true
        ) { _: Event, selected: List<Option> ->
            val id = selected.firstOrNull()?.value?.toIntOrNull() ?: return@Select
            if (data.target.fields != listOf(id)) {
                // la condition initiale de l'ancien champ suit le nouveau champ cible
                val oldName = context.fieldForId(data.target.fields.firstOrNull() ?: -1)?.name
                val newName = context.fieldForId(id)?.name?.takeIf { it.isNotBlank() }
                val value = data.initial[oldName] ?: data.initial.values.firstOrNull()
                this.data = data.copy(
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(id)),
                    equations = emptyList(),
                    initial = if (newName != null && value != null) mapOf(newName to value) else emptyMap()
                )
                renderKind()
            }
        }
        select.disabled = readOnly
        return BField(Control(select))
    }

    /** Change de nature : la cible et les équations repartent sur ce qui convient à la nouvelle. */
    private fun withKind(system: EquationSystem, kind: String): EquationSystem = when (kind) {
        SYSTEM_KIND_ODE -> {
            val entity = context.entityForId(system.target.entity)?.id ?: context.entities.firstOrNull()?.id ?: -1
            system.copy(
                kind = kind,
                target = EquationTarget(kind = SYSTEM_TARGET_AGENT, entity = entity),
                equations = emptyList(),
                initial = emptyMap(),
                kernel = null
            )
        }

        SYSTEM_KIND_FIELD, SYSTEM_KIND_FORMULA -> {
            // un système de noyau ne vise qu'un champ : le passer en champ le garde coché
            val fields = system.target.fields.filter { context.fieldForId(it) != null }
            val names = fields.mapNotNull { context.fieldForId(it)?.name?.takeIf { n -> n.isNotBlank() } }
            val previous = system.equations.associate { it.state to it.rate }
            system.copy(
                kind = kind,
                target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = fields),
                equations = names.map { SystemEquation(it, previous[it] ?: "") },
                initial = system.initial.filterKeys { it in names },
                kernel = null
            )
        }

        else -> {
            val field = system.target.fields.firstOrNull()?.takeIf { context.fieldForId(it) != null }
                ?: context.fields.firstOrNull()?.id
            val name = field?.let { context.fieldForId(it)?.name }?.takeIf { it.isNotBlank() }
            val initialValue = name?.let { system.initial[it] ?: system.initial.values.firstOrNull() }
                ?: system.initial.values.firstOrNull()
            system.copy(
                kind = kind,
                target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOfNotNull(field)),
                equations = emptyList(),
                initial = if (name != null && initialValue != null) mapOf(name to initialValue) else emptyMap(),
                kernel = system.kernel ?: SystemKernel()
            )
        }
    }

    private fun withOdeTargetKind(system: EquationSystem, targetKind: String): EquationSystem = when (targetKind) {
        SYSTEM_TARGET_VARIABLES -> system.copy(
            target = EquationTarget(kind = SYSTEM_TARGET_VARIABLES),
            equations = emptyList(),
            initial = emptyMap()
        )

        else -> {
            val entity = context.entityForId(system.target.entity)?.id ?: context.entities.firstOrNull()?.id ?: -1
            system.copy(
                target = EquationTarget(kind = SYSTEM_TARGET_AGENT, entity = entity),
                equations = emptyList(),
                initial = emptyMap()
            )
        }
    }

    /**
     * Coche ou décoche un état d'EDO. Les taux déjà saisis sont conservés pour les états qui
     * restent sélectionnés, et les équations suivent exactement la cible (une par état).
     */
    private fun toggleState(name: String, checked: Boolean) {
        val previous = data.equations.associate { it.state to it.rate }
        val system = data
        val equations: List<SystemEquation>
        val updated = when {
            system.target.kind == SYSTEM_TARGET_VARIABLES -> {
                val available = numericVariables()
                val selected = system.target.variables.filter { it in available }.toMutableSet()
                if (checked) selected.add(name) else selected.remove(name)
                val ordered = available.filter { it in selected }
                equations = ordered.map { state -> SystemEquation(state, previous[state] ?: "") }
                system.copy(target = system.target.copy(variables = ordered), equations = equations)
            }

            else -> {
                val available = numericProperties()
                val selected = system.target.properties.filter { it in available }.toMutableSet()
                if (checked) selected.add(name) else selected.remove(name)
                val ordered = available.filter { it in selected }
                equations = ordered.map { state -> SystemEquation(state, previous[state] ?: "") }
                system.copy(target = system.target.copy(properties = ordered), equations = equations)
            }
        }
        if (updated != system) {
            this.data = updated
            renderKind()
        }
    }

    /** Coche ou décoche un champ d'un système de champ ; une équation par champ ciblé. */
    private fun toggleField(field: ModelField, checked: Boolean) {
        val previous = data.equations.associate { it.state to it.rate }
        val available = context.fields.filter { it.name.isNotBlank() }
        val selected = data.target.fields.toMutableSet()
        if (checked) selected.add(field.id) else selected.remove(field.id)
        val ordered = available.filter { it.id in selected }
        val equations = ordered.map { SystemEquation(it.name, previous[it.name] ?: "") }
        val updated = data.copy(
            target = data.target.copy(kind = SYSTEM_TARGET_FIELD, fields = ordered.map { it.id }),
            equations = equations,
            initial = data.initial.filterKeys { name -> ordered.any { it.name == name } }
        )
        if (updated != data) {
            this.data = updated
            renderKind()
        }
    }

    // ------------------------------------------------------------------ équations

    private fun equationRows(hint: String): List<BulmaElement> = data.equations.map { equation ->
        equationRow(equation, hint)
    }

    private fun equationRow(equation: SystemEquation, hint: String): BulmaElement {
        val state = equation.state
        val rateController = EditableStringController(
            equation.rate, hint, readOnly = readOnly, columns = 26,
            isValid = { value ->
                if (value.isBlank()) page.i18n("The rate is empty")
                else runCatching { validateSystemRate(data, SystemEquation(state, value), context) }.getOrNull()
            }
        ) { _, new, _ ->
            val list = data.equations.toMutableList()
            val index = list.indexOfFirst { it.state == state }
            if (index >= 0 && list[index].rate != new) {
                list[index] = list[index].copy(rate = new)
                this.data = data.copy(equations = list)
            }
        }
        rateController.container.root.style.flex = "1"

        val error = Label("").apply {
            root.classList.add("is-size-7", "has-text-danger")
            root.style.marginLeft = "0.4rem"
            root.style.flex = "none"
        }
        rateErrors[state] = error
        rateControllers[state] = rateController

        return Level(
            left = listOf(Label("d($state)/dt =").apply { root.classList.add("has-text-weight-bold") }),
            center = listOf(rateController.container, error),
            mobile = true
        )
    }

    private fun rateProblem(equation: SystemEquation): String? {
        if (equation.rate.isBlank()) return page.i18n("The rate is empty")
        return runCatching { validateSystemRate(data, equation, context) }.getOrNull()
    }

    // ------------------------------------------------------------------ champs numériques

    private fun formatNumber(value: Double): String {
        val long = value.toLong()
        return if (value.isFinite() && value == long.toDouble()) "$long" else "$value"
    }

    private fun parseDecimal(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

    private fun intKernelField(
        value: Int, placeHolder: String, validate: (Int) -> String?, onChange: (Int) -> Unit
    ): EditableStringController = EditableStringController(
        "$value", placeHolder, readOnly = readOnly, columns = 6,
        isValid = { text ->
            val parsed = text.trim().toIntOrNull()
            if (parsed == null) page.i18n("An integer is expected") else validate(parsed)
        }
    ) { _, new, _ ->
        new.trim().toIntOrNull()?.takeIf { validate(it) == null }?.let(onChange)
    }

    private fun doubleKernelField(
        value: Double, validate: (Double) -> String? = { null }, onChange: (Double) -> Unit
    ): EditableStringController = EditableStringController(
        formatNumber(value), page.i18n("Value"), readOnly = readOnly, columns = 8,
        isValid = { text ->
            val parsed = parseDecimal(text)
            if (parsed == null || !parsed.isFinite()) page.i18n("A number is expected") else validate(parsed)
        }
    ) { _, new, _ ->
        parseDecimal(new)?.takeIf { it.isFinite() && validate(it) == null }?.let(onChange)
    }

    private fun betaField(beta: List<Double>): EditableStringController = EditableStringController(
        beta.joinToString(", ") { formatNumber(it) }, page.i18n("Beta (peaks)"), readOnly = readOnly, columns = 16,
        isValid = { text ->
            val tokens = splitBeta(text)
            when {
                tokens.isEmpty() -> page.i18n("Kernel peaks beta cannot be empty")
                tokens.any { it.toDoubleOrNull()?.isFinite() != true } ->
                    page.i18n("Beta is a list of numbers separated by commas (for example 1, 0.5)")

                else -> null
            }
        }
    ) { _, new, _ ->
        val tokens = splitBeta(new)
        val values = tokens.mapNotNull { it.toDoubleOrNull()?.takeIf { v -> v.isFinite() } }
        if (tokens.isNotEmpty() && values.size == tokens.size) updateKernel { it.copy(beta = values) }
    }

    private fun splitBeta(text: String): List<String> =
        text.split(',', ';', ' ', '\t', '\n').filter { it.isNotBlank() }

    private fun updateKernel(transform: (SystemKernel) -> SystemKernel) {
        val kernel = data.kernel ?: return
        val updated = transform(kernel)
        if (updated != kernel) this.data = data.copy(kernel = updated)
    }

    // ------------------------------------------------------------------ messages

    private fun note(text: String): BulmaElement = p(text).apply {
        root.classList.add("is-size-7", "has-text-grey")
    }

    private fun warning(text: String): BulmaElement = p(text).apply {
        root.classList.add("is-size-7")
        root.style.color = "#b8860b"
    }

    private fun fieldWarnings(field: ModelField, kernel: Boolean, formulaKind: Boolean = false): List<BulmaElement> = buildList {
        if (field.formula.isNotBlank()) {
            add(warning(page.i18n(
                when {
                    kernel -> "Field '%0' has a formula; the kernel system replaces its evolution"
                    formulaKind -> "Field '%0' has a legacy formula; the Champ equation system replaces its evolution"
                    else -> "Field '%0' has a formula; the equation system replaces its evolution (clear the formula or use another field)"
                },
                field.name
            )))
        }
        if (!formulaKind && (field.speed != 0f || field.halfLife != 0)) {
            add(warning(page.i18n(
                if (kernel) "Field '%0' has built-in diffusion or decay; they are ignored while the field is driven by a kernel system"
                else "Field '%0' has built-in diffusion or decay; they are ignored while the field is driven by an equation system",
                field.name
            )))
        }
    }

    // ------------------------------------------------------------------ aide

    private fun helpLine(name: String, description: String) = TableRow(
        TableCell(name).apply { root.classList.add("has-text-weight-bold") },
        TableCell(description),
    )

    /** Table d'aide : deux colonnes signature / description. */
    private fun functionTable(rows: List<Pair<String, String>>) = Table(
        body = rows.map { (name, description) -> helpLine(name, description) },
        fullWidth = true, striped = true,
    )

    private val commonFunctions: List<Pair<String, String>> = listOf(
        "+ - * / % ^" to "Opérateurs arithmétiques ; ^ est l'exposant.",
        "abs, sin, cos, tan, asin, acos, atan, floor, ceil, round, min, max, ln, log" to "Fonctions mathématiques (pi et e sont des constantes).",
        "rand(), rand(a, b), rand(type, loi, …)" to "Tirage aléatoire ; dans une EDP/Champ/Noyau, le flux est propre à la case ; en EDO sur variables globales, il est global.",
        "get(P, nom)" to "Valeur courante d'une variable globale déclarée dans l'onglet Variables ; le nom nu reste accepté.",
        "measure(id, \"propriété\")" to "Dernière valeur échantillonnée d'une propriété de mesure.",
        "agent(x, y), ageAt(x, y)" to "Agent et âge à la case absolue (x, y) ; agent vaut -1 si la case est vide.",
    )

    private val cellCountFunctions: List<Pair<String, String>> = listOf(
        "count(id)" to "Nombre de voisins du type id autour de la case (8 voisins) ; count(-1) tous les agents voisins, count(-2) les voisins vides.",
        "count({ids})" to "Somme des voisins dont le type figure dans la liste, par exemple count({0,1}) ; sans case courante (export, EDO sur variables globales), somme dans toute la grille.",
        "countEmpty()" to "Nombre de voisins vides ; équivalent à count(-2).",
        "count(id, x, y), count({ids}, x, y)" to "Nombre de voisins des types donnés autour de la case absolue (x, y).",
        "onAgent(id), onAgent({ids})" to "Vrai si au moins un des huit voisins porte l'un des types donnés.",
        "onAgent(id, dx, dy), onAgent({ids}, dx, dy)" to "Vrai si la case à l'offset dx, dy porte l'un des types donnés.",
        "hasAnyOf({ids}), hasAllOf({ids}), hasOnly({ids}), hasExactly({ids})" to "Prédicats d'ensemble sur les types présents dans les huit voisins.",
        "field(id), field(id, dx, dy)" to "Valeur d'un champ sur la case ou au décalage (dx, dy).",
    )

    private fun helpFor(system: EquationSystem): Section {
        val kindText = when (system.kind) {
            SYSTEM_KIND_ODE -> "EDO"
            SYSTEM_KIND_FIELD -> "EDP"
            SYSTEM_KIND_FORMULA -> "Champ"
            SYSTEM_KIND_KERNEL -> "Noyau"
            else -> system.kind
        }
        val kindRows: List<Pair<String, String>> = when (system.kind) {
            SYSTEM_KIND_ODE -> if (system.target.kind == SYSTEM_TARGET_VARIABLES) listOf(
                "step, current" to "Numéro du pas et valeur courante de la variable intégrée avant ce pas.",
                "variables globales" to "Lues par leur nom nu ou get(P, nom).",
                "count(id)" to "Nombre d'agents du type id dans toute la grille ; count({ids}) somme plusieurs types ; count(-1) tous les agents, count(-2) les cases vides.",
                "count(id, x, y)" to "Nombre de voisins du type id autour de la case absolue (x, y).",
                "field(id, x, y)" to "Valeur du champ id à la case absolue (x, y) ; field(id) sans coordonnées n'est pas disponible ici.",
                "agent(x, y), ageAt(x, y), measure(...), rand(...)" to "Accès global avec coordonnées absolues ; rand() tire sur le flux global.",
                "Non disponibles" to "x, y, z (aucune case courante), get(\"propriété\"), countEmpty(), onAgent(), has*, laplacian/gradx/grady/chemotaxis, age(n), tests d'état Is*/GetBoundary*.",
            ) else listOf(
                "x, y, z, step" to "Coordonnées de la case de l'agent et numéro du pas.",
                "current" to "Valeur courante de l'état (propriété) avant ce pas ; tout état coché est aussi lisible par son nom nu.",
                "propriétés de l'agent" to "Lues par leur nom nu (ou get(\"propriété\")).",
                "variables globales" to "Lues par leur nom nu ou get(P, nom).",
            ) + cellCountFunctions + listOf(
                "Non disponibles" to "laplacian/gradx/grady/chemotaxis (EDP seulement), age(n) (réactifs de comportement, utiliser ageAt(x, y)), tests d'état Is*/GetBoundary*.",
            )
            SYSTEM_KIND_FIELD -> listOf(
                "x, y, z, step" to "Coordonnées de la case et numéro du pas.",
                "current" to "Valeur du champ avant ce pas et avant le taux.",
                "champs" to "Tous les champs nommés se lisent par leur nom nu (ou field(id)) ; les variables globales par leur nom nu ou get(P, nom).",
                "laplacian(champ)" to "Laplacien discret à cinq points du champ nommé, parois respectées (EDP seulement).",
                "gradx(champ), grady(champ)" to "Dérivées centrales du champ nommé ; composante normale nulle sur paroi fermée (EDP seulement).",
                "chemotaxis(n, c, chi, g0)" to "Flux de chimiotactisme -div(n * chi * grad(c) / sqrt(1 + (|grad c|/g0)^2)), volumes finis décentrés amont (EDP seulement).",
            ) + cellCountFunctions + listOf(
                "Non disponibles" to "age(n) (utiliser ageAt(x, y)), tests d'état Is*/GetBoundary*, population/totalAgents (remplacés par count).",
            )
            SYSTEM_KIND_FORMULA -> listOf(
                "x, y, z, step" to "Coordonnées de la case et numéro du pas.",
                "current" to "Valeur du champ avant ce pas et avant le taux ajouté.",
                "champs" to "Tous les champs nommés se lisent par leur nom nu (ou field(id)) ; les variables globales par leur nom nu ou get(P, nom).",
            ) + cellCountFunctions + listOf(
                "Non disponibles" to "laplacian, gradx, grady, chemotaxis (réservés à l'EDP), age(n), tests d'état Is*/GetBoundary*, population/totalAgents (remplacés par count).",
            )
            SYSTEM_KIND_KERNEL -> listOf(
                "x, y, z, step" to "Coordonnées de la case et numéro du pas (condition initiale seulement).",
                "current" to "Valeur du champ avant l'initialisation.",
                "champ cible" to "Lisible par field(id) ou field(id, dx, dy) ; les variables globales par leur nom nu ou get(P, nom).",
            ) + cellCountFunctions + listOf(
                "Non disponibles" to "Équations de taux (un noyau n'a pas de taux), laplacian/gradx/grady/chemotaxis, age(n), tests d'état Is*/GetBoundary*.",
            )
            else -> emptyList()
        }
        val parts = mutableListOf<BulmaElement>()
        parts += p("Un système d'équations fait évoluer un ou plusieurs états par des équations d(state)/dt = taux, intégrées par la méthode d'Euler explicite en fin de pas de simulation. Chaque pas est découpé en substeps sous-pas de durée dt.")
        parts += Table(
            body = listOf(
                helpLine(page.i18n("Kind"), "EDO : propriétés numériques d'un type d'agent ou variables globales ; EDP : un ou plusieurs champs, avec laplacian(nom) ; Champ : un ou plusieurs champs, taux ajouté à leur diffusion, production et demi-vie (formule historique déplacée ici) ; Noyau : automate continu Lenia ou SmoothLife sur un champ. Nature affichée : $kindText."),
                helpLine(page.i18n("Step (dt)"), "Durée d'un sous-pas, strictement positive : le taux est multiplié par dt à chaque sous-pas."),
                helpLine(page.i18n("Substeps"), "Nombre de sous-pas par pas de simulation, entre 1 et 100."),
                helpLine(page.i18n("Target"), "États ciblés : chaque état coché donne exactement une ligne d(state)/dt = taux."),
            ),
            fullWidth = true, striped = true
        )
        parts += p("Les taux et les conditions initiales utilisent la syntaxe des formules. Le comptage homogène passe par count(...) : autour d'une case, count(id) compte les huit voisins ; sans case courante (export, EDO sur variables globales), count(id) compte tous les agents du type id dans la grille, count(-1) tous les agents et count(-2) les cases vides. Les tests d'état Is*/GetBoundary* restent réservés aux modificateurs et age(n) aux comportements (utiliser ageAt(x, y) ici).")
        parts += SubTitle("Fonctions communes ($kindText)")
        parts += functionTable(commonFunctions)
        if (kindRows.isNotEmpty()) {
            parts += SubTitle("Fonctions et variables — $kindText")
            parts += functionTable(kindRows)
        }
        parts += p("Une EDP pilote toute l'évolution du champ : sa formule, sa diffusion et sa demi-vie sont ignorées. Un système Champ ajoute son taux à la diffusion, à la production et à la demi-vie du champ, qui restent actives ; la formule historique d'un champ y est déplacée en taux (formule - current, dt 1) pour conserver la valeur calculée. Un système désactivé n'est pas exécuté. Chaque système lit l'état du pas courant et écrit le nouvel état en fin de pas, avant le pas suivant.")
        parts += SubTitle(page.i18n("Initial conditions")).apply {
            // la CSS des modales annule la marge haute des sous-titres : rétablir la séparation
            root.style.marginTop = "1.5rem"
            root.style.paddingTop = "0.75rem"
            root.style.borderTop = "1px solid #dbdbdb"
        }
        parts += p("Un système EDP, Champ ou Noyau peut donner une condition initiale par champ cible : une expression évaluée case par case au premier pas, où x et y désignent la position et step le numéro de pas (par exemple x == 20 && y == 20 ? 1 : 0) ; les variables globales y sont lisibles par leur nom nu ou get(P, nom) et les fonctions de voisinage count/onAgent/has* y fonctionnent aussi. Le pas 1 initialise seulement le champ, sans appliquer la dynamique ; un champ laissé vide garde sa valeur courante. Pour un noyau Lenia ou SmoothLife, la condition initiale est indispensable : sans elle le champ part à sa valeur minimale et reste mort. Une EDO ne prend pas de condition initiale de champ.")
        return Section(*parts.toTypedArray())
    }

    private fun helpButton() = Button(page.i18n("Help"), Icon("question-circle"), size = Size.Small, color = ElementColor.Info) {
        page.modalDialog(page.i18n("Equation system"), listOf(helpFor(data)), Button(page.i18n("Close"), color = ElementColor.Primary) {})
    }

    // ------------------------------------------------------------------ diagnostic

    private val problemsLabel = Label("").apply {
        root.style.color = "#f14668"
        root.style.whiteSpace = "pre-line"
    }

    private fun problems(): String = buildList {
        data.diagnose(context, page.appContext.locale, this)
    }.joinToString("\n") { it.message }

    // ------------------------------------------------------------------ montage

    init {
        renderKind()
    }

    override val container = editorBox(
        page.i18n("Equation system"), "calculator",
        blockTitle(page.i18n("Informations")),
        HorizontalField(
            Label(page.i18n("Name")),
            nameController.container,
            BField(Control(Label("ID = ${data.id}"))),
            BField(Control(helpButton()))
        ),
        HorizontalField(Label(page.i18n("Description")), descriptionController.container),
        HorizontalField(Label(page.i18n("Active")), BField(enabledSwitch)),
        HorizontalField(Label(page.i18n("Kind")), BField(Control(kindSelect))),
        HorizontalField(Label(page.i18n("Method")), BField(Label("$SYSTEM_METHOD_EULER — " + page.i18n("explicit Euler at the end of each step")).apply {
            root.classList.add("has-text-grey")
        })),
        HorizontalField(Label(page.i18n("Step (dt)")), dtController.container, BField(Label(page.i18n("Substeps"))), substepsController.container),
        blockSeparator(),
        kindBody,
        problemsLabel
    )

    override fun refresh() {
        nameController.refresh()
        descriptionController.refresh()
        dtController.refresh()
        substepsController.refresh()
        rateErrors.forEach { (state, label) ->
            val equation = data.equations.firstOrNull { it.state == state }
            val message = equation?.let { rateProblem(it) } ?: ""
            label.text = message
            label.root.style.display = if (message.isEmpty()) "none" else ""
        }
        initialErrors.forEach { (name, label) ->
            val message = initialProblem(name) ?: ""
            label.text = message
            label.root.style.display = if (message.isEmpty()) "none" else ""
        }
        val text = problems()
        problemsLabel.text = text
        problemsLabel.root.style.display = if (text.isEmpty()) "none" else ""
    }
}
