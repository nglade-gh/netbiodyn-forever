package com.centyllion.client.controller.model

import bulma.*
import kotlinx.browser.document
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLLabelElement
import com.centyllion.client.ExpertiseMode
import com.centyllion.client.capture.loadRecordingSettings
import com.centyllion.client.capture.saveRecordingSettings
import com.centyllion.client.controller.utils.SearchController
import com.centyllion.client.controller.utils.filtered
import com.centyllion.client.download
import com.centyllion.client.page.BulmaPage
import com.centyllion.client.plotter.Plot
import com.centyllion.client.plotter.PlotterController
import com.centyllion.client.plotter.toRGB
import com.centyllion.client.stringHref
import com.centyllion.expression.NumericEncoding
import com.centyllion.expression.applyTo
import com.centyllion.model.PropertyType
import com.centyllion.model.PropertyValue
import com.centyllion.model.*
import com.benasher44.uuid.uuid4
import bulma.Field as BField
import com.centyllion.model.Field
import io.data2viz.geom.size
import kotlinx.browser.window
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.Event
import kotlin.properties.Delegates.observable

/** True when [element] (by uuid) is part of this model. */
private fun EntityModel.holds(element: ModelElement): Boolean = when (element) {
    // the modifiers were forgotten here: any edit closed their editor
    is SimulationModifier -> modifiers.any { it.uuid == element.uuid }
    is Entity -> entities.any { it.uuid == element.uuid }
    is Behaviour -> behaviours.any { it.uuid == element.uuid }
    is Field -> fields.any { it.uuid == element.uuid }
    is Measure -> measures.any { it.uuid == element.uuid }
    is Geometry -> geometries.any { it.uuid == element.uuid }
    is Export -> exports.any { it.uuid == element.uuid }
    is EquationSystem -> equationSystems.any { it.uuid == element.uuid }
    else -> false
}

class ModelController(
    val page: BulmaPage, model: ModelAndSimulation,
    val onUpdate: (old: ModelAndSimulation, new: ModelAndSimulation, controller: ModelController) -> Unit = { _, _, _ -> }
) : NoContextController<ModelAndSimulation, Columns>() {

    /** Champs sélectionnés dans l'explorateur (sélection multiple, champs seulement). */
    var selectedFieldIds: Set<Int> = emptySet()
        private set

    override var data: ModelAndSimulation by observable(model) { _, old, new ->
        if (old != new) {
            if (old.model != new.model) {
                fieldsController.data = data.model.fields.filtered(searchController.data)
                modifiersController.context = data.model
                modifiersController.data = data.model.modifiers
                entitiesController.context = data.model
                entitiesController.data = data.model.entities.filtered(searchController.data)
                behavioursController.context = data.model
                behavioursController.data = data.model.behaviours.filtered(searchController.data)
                measuresController.context = data.model
                measuresController.data = data.model.measures
                geometriesController.context = data.model
                geometriesController.data = data.model.geometries
                exportsController.context = data.model
                exportsController.data = data.model.exports
                equationSystemsController.context = data.model
                equationSystemsController.data = data.model.equationSystems
                simulationController.context = data.model
                variablesController.update(data.model.variables, rerender = true)

                updateTextEncodingVisibility()
                entityChart.data = createEntityPlots()
                fieldChart.data = createFieldPlots()
                refreshPropertyPlots()
                syncMeasureSeries()
                refreshFieldPanels()

                // handles problems display
                refreshProblems(new.model, new.simulation)

                // the selection can belong to a previous model (New Model, load,
                // import): drop it so the edition panel does not keep showing it
                selected?.let { selection ->
                    if (!new.model.holds(selection)) selected = null
                }
                val validFields = new.model.fields.map { it.id }.toSet()
                val keptFields = selectedFieldIds.intersect(validFields)
                if (keptFields != selectedFieldIds) selectedFieldIds = keptFields
                updateFieldSelectionUI()
                notifyDrawingFieldSelection()
            }

            if (old.simulation != new.simulation) {
                simulationController.data = data.simulation
                settingsController.data = data.simulation.settings
                settingsController.refreshSeed(data.simulation.seed)
            }

            onUpdate(old, new, this@ModelController)
            refresh()
        }
    }

    /** Non-blocking warnings of the model can be hidden (Settings > Model). */
    private var showWarnings = true

    /** Fills the problems table, warnings included only when asked. */
    private fun refreshProblems(model: EntityModel, simulation: Simulation) {
        // la taille de la grille : le diagnostic y voit les recouvrements de boundaries (GEOMETRY.md §7)
        val problems = model
            .diagnose(page.appContext.locale, simulation.width, simulation.height)
            .filter { showWarnings || !it.warning }
        // problems box is visible is there are problems and was already open
        problemsMessage.hidden = problems.isEmpty()
        problemsTable.body = problems.map { it.toBulma() }
    }

    /** Set while reverting the mode list, to avoid re-entering this observable body. */
    private var revertingMode = false

    /** Called when a mode request is cancelled, so the page puts its list back. */
    var onModeRefused: (ExpertiseMode) -> Unit = {}

    /** Expertise level of the interface; it changes UI access, never the model content. */
    var mode: ExpertiseMode by observable(ExpertiseMode.Beginner) { _, old, new ->
        if (revertingMode) {
            revertingMode = false
            return@observable
        }
        if (old == new) return@observable

        // graphical predicates stay active when the expert syntax appears: ask what to do
        val behaviourEditor = editorController as? BehaviourEditController
        if (new == ExpertiseMode.Expert && old != ExpertiseMode.Expert &&
            behaviourEditor != null && behaviourEditor.hasGraphicalPredicates()
        ) {
            askAboutPredicates(behaviourEditor, old, new)
            return@observable
        }
        applyMode(new)
    }

    /** Applies the expertise level to the current editor (graphical predicates already handled). */
    private fun applyMode(value: ExpertiseMode) {
        refreshFieldPanels()
        showModifiers(value.showsModifiers)
        setVariablesTabVisible(value.showsVariables)
        showMeasures(true)
        showFields(value.showsFields)
        showGeometries(value.showsGeometries)
        showExports(value.showsExports)
        showEquationSystems(value.showsEquationSystems)
        when (val c = editorController) {
            is BehaviourEditController -> c.mode = value
            is EntityEditController -> c.mode = value
            is GeometryEditController -> c.expertMode = value == ExpertiseMode.Expert
            is ExportEditController -> c.mode = value
            else -> {}
        }
        // an element of a hidden section must not stay open in the edition pane
        val hidden = when (selected) {
            is Field -> !value.showsFields
            is Geometry -> !value.showsGeometries
            is Export -> !value.showsExports
            is SimulationModifier -> !value.showsModifiers
            is EquationSystem -> !value.showsEquationSystems
            else -> false
        }
        if (hidden) selected = null
    }

    /**
     * Graphical/Advanced -> Expert with configured graphical predicates: they would keep acting
     * silently, so the user clears them, converts them into the formula, or cancels the change.
     */
    private fun askAboutPredicates(editor: BehaviourEditController, previous: ExpertiseMode, target: ExpertiseMode) {
        val clear = Button(page.i18n("Clear"), color = ElementColor.Warning) {
            editor.clearGraphicalPredicates()
            applyMode(target)
        }
        val convert = Button(page.i18n("Convert"), color = ElementColor.Primary) {
            editor.convertPredicatesToFormula()
            applyMode(target)
        }
        val cancel = Button(page.i18n("Cancel")) {
            // stay in the previous mode: drop the request and let the page reset its list
            revertingMode = true
            mode = previous
            onModeRefused(previous)
        }.apply { root.style.marginLeft = "1.5rem" }

        val body = listOf(
            p(page.i18n("Are you sure you want to switch to expert mode? What should be done with the predicates you entered?"))
        )

        page.modalDialog(page.i18n("Expert mode"), body, clear, convert, cancel)
    }

    /**
     * Field chart and field CSV export are available in both modes: they only
     * depend on the model having fields. The entity chart keeps the remaining
     * height when the field chart is shown.
     */
    private fun refreshFieldPanels() {
        // la page « Champs » montre la courbe, ou une explication quand le modèle n'a aucun champ
        val visible = data.model.fields.isNotEmpty()
        fieldChart.hidden = !visible
        noFieldMessage.hidden = visible
        // différé : ce panneau est aussi rafraîchi avant que le cadre des courbes existe
        window.setTimeout({ alignChartsFrame() }, 0)
    }

    private var locked: Boolean = false

    /** Verrou de l'aperçu lié à NISMA : posé et levé par la page seulement. */
    override var readOnly: Boolean
        get() = locked
        set(value) {
            if (locked == value) return
            locked = value
            applyLock()
        }

    private fun applyLock() {
        val readOnly = locked
        listOf(
            addFieldButton, addEntityButton, addBehaviourButton, addModifierButton,
            addMeasureButton, addGeometryButton, addExportButton, addEquationSystemButton
        ).forEach { it.disabled = readOnly }
        variablesController.readOnly = readOnly
        simulationController.readOnly = readOnly
        editorController?.readOnly = readOnly
    }

    private fun MultipleController<*, *, *, *, *>.updateSelection(value: Any?) {
        val found =
            this.dataControllers.find { it.data === value } ?:
            this.dataControllers.find { it.data == value }

        this.dataControllers.forEach {
            it.root.classList.toggle("is-selected", found == it)
        }
    }

    /** Surligne dans l'explorateur tous les champs de la sélection de dessin. */
    private fun updateFieldSelectionUI() {
        fieldsController.dataControllers.forEach { controller ->
            controller.root.classList.toggle("is-selected", controller.data.id in selectedFieldIds)
        }
    }

    /** Met à jour la barre de dessin quand la sélection de champs change. */
    private fun notifyDrawingFieldSelection() {
        runCatching { simulationController.simulationViewController.refreshDrawingFieldSelection() }
    }

    /**
     * Clic simple : sélection simple du champ. Ctrl/Cmd/Maj + clic : ajoute ou retire le champ
     * de la sélection multiple ; tous les champs retenus reçoivent les opérations de dessin.
     */
    private fun onFieldExplorerClick(field: Field, event: Any?) {
        // Toujours reprendre l'instance présente dans le modèle : une copie capturée lors de
        // la construction de la ligne devient périmée après une édition (diffusion, demi-vie…)
        // et rouvrait le champ avec ses anciennes valeurs.
        val current = data.model.fields.firstOrNull { it.uuid == field.uuid } ?: field
        val mouse = event as? org.w3c.dom.events.MouseEvent
        val multi = mouse != null && (mouse.ctrlKey || mouse.metaKey || mouse.shiftKey)
        if (!multi) {
            selectedFieldIds = setOf(current.id)
            selected = current
        } else {
            val added = current.id !in selectedFieldIds
            selectedFieldIds = if (added) selectedFieldIds + current.id else selectedFieldIds - current.id
            if (added) {
                if (selected?.uuid != current.uuid) selected = current
            } else if (selected?.uuid == current.uuid) {
                selected = data.model.fields.firstOrNull { it.id in selectedFieldIds }
            }
        }
        updateFieldSelectionUI()
        notifyDrawingFieldSelection()
    }

    /** Vrai pendant qu'une confirmation de rupture de lien est ouverte (évite les doublons). */
    private var proxyBreakPending = false

    /**
     * Applique une édition de comportement. Si elle touche un comportement engendré hors des
     * paramètres du proxy de l'agent, demande confirmation avant de couper le lien et de remettre
     * le proxy à zéro ; Annuler rétablit l'éditeur sans toucher au modèle.
     */
    private fun applyBehaviourEdit(
        controller: BehaviourEditController, current: Behaviour, proposed: Behaviour
    ) {
        if (proposed == current) return
        val proxy = current.entityProxy
        if (proxy != null && current.editsOutsideEntityProxy(proposed)) {
            if (proxyBreakPending) return
            proxyBreakPending = true
            val entityName = data.model.entityForId(proxy.entityId)?.label() ?: proxy.entityId.toString()
            val proxyLabel = page.i18n(if (proxy.kind == EntityProxyKind.MOVEMENT) "Movement" else "Half-life")
            val keep = if (proxy.kind == EntityProxyKind.MOVEMENT)
                "Only the name, description, activation, probability, directions and field influences stay linked to the agent."
            else
                "Only the name, description, activation and probability stay linked to the agent."
            val body = listOf(
                p(page.i18n("This behaviour is generated by the %0 proxy of agent %1.", proxyLabel, entityName)),
                p(page.i18n(keep)),
                p(page.i18n(
                    "Changing anything else breaks the link: the behaviour becomes an ordinary behaviour and the %0 proxy of agent %1 is set to 0. Continue?",
                    proxyLabel, entityName
                ))
            )
            page.modalDialog(
                page.i18n("Generated behaviour"), body,
                Button(page.i18n("Cancel"), color = ElementColor.Light) {
                    proxyBreakPending = false
                    controller.data = current
                },
                Button(page.i18n("Continue"), color = ElementColor.Warning) {
                    proxyBreakPending = false
                    val detachedModel = data.model.detachEntityProxy(current, proposed)
                    data = data.updateModel(detachedModel)
                    controller.data = detachedModel.behaviours.firstOrNull { it.uuid == current.uuid }
                        ?: proposed.copy(entityProxy = null, name = proposed.name.withoutEntityProxyMarker())
                }
            )
            return
        }
        data = data.updateBehaviour(current, proposed)
    }

    var selected: ModelElement? by observable(null) { _, oldSelection, newSelection ->
        if (oldSelection != newSelection) {
            if (newSelection is Field) {
                // une sélection programmatique (ajout, chargement) devient la sélection simple
                if (newSelection.id !in selectedFieldIds) selectedFieldIds = setOf(newSelection.id)
            } else if (selectedFieldIds.isNotEmpty()) {
                selectedFieldIds = emptySet()
            }
            // quitter l'édition d'un comportement engendré à probabilité nulle le supprime
            if (oldSelection is Behaviour && oldSelection.entityProxy != null) {
                val finished = data.model.finalizeGeneratedBehaviours()
                if (finished != data.model) data = data.updateModel(finished)
            }
            // Un éditeur qui échoue à se construire laissait la page Modèle vide et l'élément
            // impossible à sélectionner. L'erreur est maintenant visible et un éditeur de
            // remplacement s'affiche à la place, avec le message.
            editorController = try {
              when (newSelection) {
                is Field -> FieldEditController(
                    data.model.fields.firstOrNull { it.uuid == newSelection.uuid } ?: newSelection,
                    data.model, page
                ) { _, new, _ ->
                    // the editor owns its fields, not the identifier: start again from the
                    // instance really present in the model instead of overwriting it
                    val current = data.model.fields.firstOrNull { it.uuid == new.uuid }
                    if (current != null) data = data.updateField(current, new.copy(id = current.id), page.appContext.locale)
                }

                is Entity -> EntityEditController(newSelection, data.model, page, mode) { _, new, _ ->
                    val current = data.model.entities.firstOrNull { it.uuid == new.uuid }
                    if (current != null) data = data.updateEntity(current, new.copy(id = current.id), page.appContext.locale)
                }

                is Behaviour -> BehaviourEditController(newSelection, data.model, page, mode) { _, new, controller ->
                    // enabled and id belong to the model: the explorer radio, Activate and
                    // Inactivate may change them while the editor is open
                    val current = data.model.behaviours.firstOrNull { it.uuid == new.uuid }
                    if (current != null) {
                        val proposed = new.copy(
                            id = current.id, enabled = current.enabled, entityProxy = current.entityProxy
                        )
                        applyBehaviourEdit(controller, current, proposed)
                    }
                }

                is SimulationModifier -> ModifierEditController(newSelection, data.model, page) { _, new, _ ->
                    // same rule: the editor never writes enabled nor id back
                    val current = data.model.modifiers.firstOrNull { it.uuid == new.uuid }
                    val merged = if (current != null) new.copy(id = current.id, enabled = current.enabled) else new
                    data = data.copy(model = data.model.updateModifier(current ?: new, merged))
                    // validating a condition or an action must not close the editor: if the
                    // model change dropped the selection, put the modifier back
                    val kept = data.model.modifiers.firstOrNull { it.uuid == new.uuid }
                    if (kept != null && selected?.uuid != kept.uuid) selected = kept
                }

                is Geometry -> GeometryEditController(
                    newSelection, data.model, page, mode == ExpertiseMode.Expert,
                    gridSize = { data.simulation.width to data.simulation.height }
                ) { _, new, _ ->
                    val current = data.model.geometries.firstOrNull { it.uuid == new.uuid }
                    val merged = if (current != null) new.copy(id = current.id) else new
                    data = data.copy(model = data.model.updateGeometry(current ?: new, merged))
                }

                is Measure -> MeasureEditController(
                    newSelection, data.model, page,
                    // the preview shows the real grid: its size follows the simulation settings
                    gridSize = { data.simulation.width to data.simulation.height }
                ) { _, new, _ ->
                    // the identifier belongs to the model: the editor never writes it back
                    val current = data.model.measures.firstOrNull { it.uuid == new.uuid }
                    val merged = if (current != null) new.copy(id = current.id) else new
                    data = data.copy(model = data.model.updateMeasure(current ?: new, merged))
                }

                is Export -> ExportEditController(
                    newSelection, data.model, page, mode,
                    previewHistory = {
                        val current = data.model.exports.firstOrNull { it.uuid == newSelection.uuid }
                        if (current != null) simulationController.simulator.exportHistory(current) else emptyList()
                    }
                ) { _, new, _ ->
                    // the identifier belongs to the model: the editor never writes it back
                    val current = data.model.exports.firstOrNull { it.uuid == new.uuid }
                    val merged = if (current != null) new.copy(id = current.id) else new
                    data = data.copy(model = data.model.updateExport(current ?: new, merged))
                }

                is EquationSystem -> EquationSystemEditController(newSelection, data.model, page) { _, new, _ ->
                    // the identifier belongs to the model: the editor never writes it back
                    val current = data.model.equationSystems.firstOrNull { it.uuid == new.uuid }
                    val merged = if (current != null) new.copy(id = current.id) else new
                    data = data.updateEquationSystem(current ?: new, merged)
                }

                else -> null
              }
            } catch (e: Throwable) {
                val message = e.message ?: e.toString()
                console.error("éditeur " + (newSelection?.name ?: "?") + " : " + message + " || " + ((e.asDynamic().stack as? String) ?: "sans pile"))
                editorColumn.body = listOf(
                    SubTitle(page.i18n("Editor unavailable: %0", message)).apply {
                        root.classList.add("has-text-centered", "has-text-danger")
                    }
                )
                return@observable
            }
            editorController?.root?.classList?.add("animated", "fadeIn", "faster")
            editorController?.readOnly = this.readOnly
            editorColumn.body = listOf(editorController ?: emptyEditor)
            updateFieldSelectionUI()
            notifyDrawingFieldSelection()
            entitiesController.updateSelection(newSelection)
            behavioursController.updateSelection(newSelection)
            modifiersController.updateSelection(newSelection)
            measuresController.updateSelection(newSelection)
            geometriesController.updateSelection(newSelection)
            exportsController.updateSelection(newSelection)
            equationSystemsController.updateSelection(newSelection)

            // update simulation selected entity
            if (newSelection is Entity) {
                simulationController.simulationViewController.selectedEntity = newSelection
            } else {
                simulationController.simulationViewController.selectedEntity = null
            }

        }
    }

    fun scrollToSelected() {
        // TODO
    }

    init {
        window.setTimeout({ setVariablesTabVisible(mode.showsVariables) }, 0)
    }

    val problemsTable = Table(
        head = listOf(TableHeaderRow(
            TableHeaderCell(page.i18n("Source")), TableHeaderCell(page.i18n("Message"))
        )),
        fullWidth = true, hoverable = true
    ).apply {
        root.style.backgroundColor = "transparent"
    }

    val problemsMessage = Message(body = listOf(problemsTable), color = ElementColor.Danger)
        .apply {
            // Problems column is always hidden when starting
            hidden = true
        }

    private val ModelElement.icon get() = when (this) {
        is Field -> fieldIcon
        is Entity -> entityIcon
        is Behaviour -> behaviourIcon
        is SimulationModifier -> "sliders-h"
        is Measure -> "crosshairs"
        is Export -> "file-csv"
        is EquationSystem -> "calculator"
        else -> ""
    }

    private fun Problem.toBulma() = TableRow(
        TableCell(body = arrayOf(Icon(source.icon), span(source.name))), TableCell(message)
    ).also {
        it.root.onclick = {
            selected = this.source
            scrollToSelected()
        }
    }

    val searchController: SearchController = SearchController(page) { _, filter ->
        fieldsController.data = data.model.fields.filtered(filter)
        entitiesController.data = data.model.entities.filtered(filter)
        behavioursController.data = data.model.behaviours.filtered(filter)
        measuresController.data = data.model.measures.filtered(filter)
        exportsController.data = data.model.exports.filtered(filter)
        equationSystemsController.data = data.model.equationSystems.filtered(filter)
    }

    val addFieldButton = iconButton(Icon("plus"), ElementColor.Primary, true, size = Size.Small) {
        val field = data.model.newField(page.i18n("Field"))
        this.data = data.addField(field)
        selected = field
        editionTabPages.selectedPage = editionItem
    }

    val addEntityButton = iconButton(Icon("plus"), ElementColor.Primary, true, size = Size.Small) {
        val entity = data.model.newEntity(page.i18n("Agent"))
        this.data = data.addEntity(entity)
        selected = entity
        editionTabPages.selectedPage = editionItem
    }

    val addBehaviourButton = iconButton(Icon("plus"), ElementColor.Primary, true, size = Size.Small) {
        val behaviour = data.model.newBehaviour(page.i18n("Behaviour"))
        this.data = data.addBehaviour(behaviour)
        selected = behaviour
        editionTabPages.selectedPage = editionItem
    }

    val entitiesController: MultipleController<Entity, EntityModel, Columns, Column, Controller<Entity, EntityModel, Column>> =
        columnsController(
            initialList = data.model.entities,
            initialContext = data.model,
            onClick = { entity, _ -> selected = entity }
        ) { entity, previous ->
            previous ?: EntityDisplayController(page, entity, data.model).wrap { controller ->
                controller.onDelete = {
                    data = data.dropEntity(controller.data)
                    selected = null
                }
                controller.onVisibilityChange = { visible ->
                    val hidden = page.appContext.hiddenEntityIds
                    if (visible) hidden.remove(controller.data.id) else hidden.add(controller.data.id)
                    simulationController.simulationViewController.refreshVisibility()
                }
                Column(controller, size = ColumnSize.Full)
            }
        }

    val behavioursController: MultipleController<Behaviour, EntityModel, Columns, Column, Controller<Behaviour, EntityModel, Column>> =
        columnsController(data.model.behaviours, data.model, onClick = { behaviour, _ -> selected = behaviour })
        { behaviour, previous ->
            previous ?: BehaviourDisplayController(page, behaviour, data.model).wrap { controller ->
                controller.onToggleEnabled = { enabled ->
                    // the radio only changes the activation flag of the behaviour
                    data = data.copy(
                        model = data.model.updateBehaviour(controller.data, controller.data.copy(enabled = enabled))
                    )
                }
                controller.onDelete = {
                    data = data.dropBehaviour(controller.data)
                    selected = null
                }
                controller.onDuplicate = {
                    val copy = data.model.duplicateBehaviour(controller.data)
                    data = data.updateModel(
                        data.model.copy(behaviours = data.model.behaviours.withCopyAfter(controller.data, copy))
                    )
                    selected = copy
                    editionTabPages.selectedPage = editionItem
                }
                Column(controller.container, size = ColumnSize.Full)
            }
        }

    val fieldsController: MultipleController<Field, Unit, Columns, Column, Controller<Field, Unit, Column>> =
        noContextColumnsController(
            initialList = data.model.fields,
            onClick = { field, _ -> onFieldExplorerClick(field, null) },
            controllerBuilder = { field, previous ->
                previous ?: FieldDisplayController(field, page).wrap { controller ->
                    // sélection multiple des champs : le clic est traité ici pour lire les modificateurs
                    controller.container.root.addEventListener("click", { event ->
                        val mouse = event as? org.w3c.dom.events.MouseEvent ?: return@addEventListener
                        val target = event.target as? HTMLElement
                        if (target?.tagName == "INPUT") return@addEventListener
                        if (target?.tagName == "LABEL" && target.hasAttribute("for")) return@addEventListener
                        event.stopPropagation()
                        onFieldExplorerClick(controller.data, mouse)
                    })
                    controller.onDelete = {
                        data = data.dropField(controller.data)
                        selected = null
                    }
                    controller.onVisibilityChange = { visible ->
                        val hidden = page.appContext.hiddenFieldIds
                        if (visible) hidden.remove(controller.data.id) else hidden.add(controller.data.id)
                        simulationController.simulationViewController.refreshVisibility()
                    }
                    Column(controller.container, size = ColumnSize.Full)
                }
            }
        )

    /**
     * Section header of the editor (agents, behaviours, fields) with a fold
     * chevron. The three sections fold independently, so dozens of behaviours
     * don't force long scrolls to reach the agents or the fields. Adding an
     * element unfolds the section so the new row stays visible.
     */
    private fun sectionHeader(icon: String, title: String, content: BulmaElement, add: Button): Level {
        val chevron = Icon("chevron-up", Size.Small)

        fun apply(collapsed: Boolean) {
            content.hidden = collapsed
            // only swap the direction class: keep Bulma's size classes (fa-sm…)
            chevron.root.querySelector("i")?.classList?.let { classes ->
                classes.remove(if (collapsed) "fa-chevron-up" else "fa-chevron-down")
                classes.add(if (collapsed) "fa-chevron-down" else "fa-chevron-up")
            }
        }

        val toggle = iconButton(chevron, ElementColor.None, rounded = true, size = Size.Small) {
            apply(!content.hidden)
        }

        // the section is unfolded when a new element is added
        val addAction = add.onClick
        add.onClick = { button ->
            addAction?.invoke(button)
            apply(false)
        }

        return Level(
            left = listOf(Icon(icon), Title(page.i18n(title), TextSize.S4)),
            right = listOf(toggle, add),
            mobile = true
        )
    }

    /** Inserts [copy] right after [source] in [list], or at the end when the source is gone. */
    private fun <T> List<T>.withCopyAfter(source: T, copy: T): List<T> {
        val index = identityFirstIndexOf(source)
        val result = toMutableList()
        result.add(if (index in indices) index + 1 else result.size, copy)
        return result
    }

    val addModifierButton = iconButton(Icon("plus"), ElementColor.Primary, true, size = Size.Small) {
        val modifier = data.model.newModifier(page.i18n("Modifier"))
        this.data = data.copy(model = data.model.copy(modifiers = data.model.modifiers + modifier))
        selected = modifier
        editionTabPages.selectedPage = editionItem
    }

    val modifiersController:
        MultipleController<SimulationModifier, EntityModel, Columns, Column, Controller<SimulationModifier, EntityModel, Column>> =
        columnsController(
            initialList = data.model.modifiers,
            initialContext = data.model,
            onClick = { modifier, _ -> selected = modifier }
        ) { modifier, previous ->
            previous ?: ModifierDisplayController(page, modifier, data.model).wrap { controller ->
                controller.onDelete = {
                    data = data.copy(model = data.model.dropModifier(controller.data))
                    selected = null
                }
                controller.onEnabledChange = { enabled ->
                    data = data.copy(
                        model = data.model.updateModifier(controller.data, controller.data.copy(enabled = enabled))
                    )
                }
                controller.onDuplicate = {
                    val copy = data.model.duplicateModifier(controller.data)
                    data = data.updateModel(
                        data.model.copy(modifiers = data.model.modifiers.withCopyAfter(controller.data, copy))
                    )
                    selected = copy
                    editionTabPages.selectedPage = editionItem
                }
                Column(controller.container, size = ColumnSize.Full)
            }
        }

    // same section header as the entities, the fields and the behaviours (collapsible chevron)
    val modifiersHeader = sectionHeader("sliders-h", "Simulation modifiers", modifiersController, addModifierButton)

    val addMeasureButton = iconButton(Icon("plus"), ElementColor.Primary, true, size = Size.Small) {
        val measure = data.model.newMeasure(page.i18n("Sensor"))
        this.data = data.addMeasure(measure)
        selected = measure
        editionTabPages.selectedPage = editionItem
    }

    /**
     * Mesures : un capteur et des propriétés de mesure. Même rangement que les modificateurs —
     * section pliable, ligne sélectionnable, éditeur à droite.
     */
    val measuresController:
        MultipleController<Measure, EntityModel, Columns, Column, Controller<Measure, EntityModel, Column>> =
        columnsController(
            initialList = data.model.measures,
            initialContext = data.model,
            onClick = { measure, _ -> selected = measure }
        ) { measure, previous ->
            previous ?: MeasureDisplayController(page, measure, data.model).wrap { controller ->
                controller.onDelete = {
                    data = data.dropMeasure(controller.data)
                    selected = null
                }
                controller.onEnabledChange = { enabled ->
                    val current = data.model.measures.firstOrNull { it.uuid == controller.data.uuid }
                    if (current != null && current.enabled != enabled) {
                        data = data.copy(model = data.model.updateMeasure(current, current.copy(enabled = enabled)))
                        val editor = editorController as? MeasureEditController
                        if (editor != null && editor.data.uuid == current.uuid) {
                            editor.data = editor.data.copy(enabled = enabled)
                        }
                    }
                }
                controller.onDuplicate = {
                    val copy = data.model.duplicateMeasure(controller.data)
                    data = data.updateModel(
                        data.model.copy(measures = data.model.measures.withCopyAfter(controller.data, copy))
                    )
                    selected = copy
                    editionTabPages.selectedPage = editionItem
                }
                Column(controller.container, size = ColumnSize.Full)
            }
        }

    val measuresHeader = sectionHeader("crosshairs", "Sensors", measuresController, addMeasureButton)

    val addGeometryButton = iconButton(Icon("plus"), ElementColor.Primary, true, size = Size.Small) {
        val geometry = data.model.newGeometry(page.i18n("Geometry"))
        this.data = data.addGeometry(geometry)
        selected = geometry
        editionTabPages.selectedPage = editionItem
    }

    /** Géométries : visibles en mode normal comme en mode expert (GEOMETRY.md §6). */
    val geometriesController:
        MultipleController<Geometry, EntityModel, Columns, Column, Controller<Geometry, EntityModel, Column>> =
        columnsController(
            initialList = data.model.geometries,
            initialContext = data.model,
            onClick = { geometry, _ -> selected = geometry }
        ) { geometry, previous ->
            previous ?: GeometryDisplayController(page, geometry, data.model).wrap { controller ->
                controller.onDelete = {
                    data = data.dropGeometry(controller.data)
                    selected = null
                }
                controller.onEnabledChange = { enabled ->
                    val current = data.model.geometries.firstOrNull { it.uuid == controller.data.uuid }
                    if (current != null && current.enabled != enabled) {
                        data = data.copy(model = data.model.updateGeometry(current, current.copy(enabled = enabled)))
                        val editor = editorController as? GeometryEditController
                        if (editor != null && editor.data.uuid == current.uuid) {
                            editor.data = editor.data.copy(enabled = enabled)
                        }
                    }
                }
                controller.onDuplicate = {
                    val copy = data.model.duplicateGeometry(controller.data)
                    data = data.updateModel(
                        data.model.copy(geometries = data.model.geometries.withCopyAfter(controller.data, copy))
                    )
                    selected = copy
                    editionTabPages.selectedPage = editionItem
                }
                Column(controller.container, size = ColumnSize.Full)
            }
        }

    val geometriesHeader = sectionHeader("vector-square", "Geometries", geometriesController, addGeometryButton)

    /** The modifiers only make sense in expert mode. */
    private fun showModifiers(visible: Boolean) {
        modifiersHeader.hidden = !visible
        modifiersController.hidden = !visible
    }

    /** The measures are accessible in all three modes. */
    private fun showMeasures(visible: Boolean) {
        measuresHeader.hidden = !visible
        measuresController.hidden = !visible
    }

    /** The fields (and their thresholds/influences) are accessible from Advanced on. */
    private fun showFields(visible: Boolean) {
        fieldsHeader.hidden = !visible
        fieldsController.hidden = !visible
    }

    /** The geometries are accessible from Advanced on. */
    private fun showGeometries(visible: Boolean) {
        geometriesHeader.hidden = !visible
        geometriesController.hidden = !visible
    }

    /** Les exports de données sont accessibles à partir du mode Avancé (masqués en Débutant). */
    private fun showExports(visible: Boolean) {
        exportsHeader.hidden = !visible
        exportsController.hidden = !visible
    }

    val addExportButton = iconButton(Icon("plus"), ElementColor.Primary, true, size = Size.Small) {
        val export = data.model.newExport(page.i18n("Data export"))
        this.data = data.addExport(export)
        selected = export
        editionTabPages.selectedPage = editionItem
    }

    val exportsController:
        MultipleController<Export, EntityModel, Columns, Column, Controller<Export, EntityModel, Column>> =
        columnsController(
            initialList = data.model.exports,
            initialContext = data.model,
            onClick = { export, _ ->
                selected = export
                editionTabPages.selectedPage = editionItem
            }
        ) { export, previous ->
            previous ?: ExportDisplayController(page, export, data.model).wrap { controller ->
                controller.onDelete = {
                    data = data.dropExport(controller.data)
                    selected = null
                }
                controller.onEnabledChange = { enabled ->
                    val current = data.model.exports.firstOrNull { it.uuid == controller.data.uuid }
                    if (current != null && current.enabled != enabled) {
                        data = data.copy(model = data.model.updateExport(current, current.copy(enabled = enabled)))
                        val editor = editorController as? ExportEditController
                        if (editor != null && editor.data.uuid == current.uuid) {
                            editor.data = editor.data.copy(enabled = enabled)
                        }
                    }
                }
                controller.onDuplicate = {
                    val copy = data.model.duplicateExport(controller.data)
                    data = data.updateModel(
                        data.model.copy(exports = data.model.exports.withCopyAfter(controller.data, copy))
                    )
                    selected = copy
                    editionTabPages.selectedPage = editionItem
                }
                controller.onWriteCsv = { simulationController.writeExport(controller.data.id) }
                Column(controller.container, size = ColumnSize.Full)
            }
        }

    val exportsHeader = sectionHeader("file-csv", "Exports", exportsController, addExportButton).apply {
        // détacher la fabrique d'exports du cadre bleu des courbes, juste au-dessus
        root.style.setProperty("margin-top", "1.25rem")
    }

    val addEquationSystemButton = iconButton(Icon("plus"), ElementColor.Primary, true, size = Size.Small) {
        val system = data.model.newEquationSystem(page.i18n("Equation system"))
        this.data = data.addEquationSystem(system)
        selected = system
        editionTabPages.selectedPage = editionItem
    }

    /**
     * Systèmes d'équations : même rangement que les mesures et les exports — section pliable,
     * ligne sélectionnable, éditeur à droite. Masqués en mode Débutant.
     */
    val equationSystemsController:
        MultipleController<EquationSystem, EntityModel, Columns, Column, Controller<EquationSystem, EntityModel, Column>> =
        columnsController(
            initialList = data.model.equationSystems,
            initialContext = data.model,
            onClick = { system, _ -> selected = system }
        ) { system, previous ->
            previous ?: EquationSystemDisplayController(page, system, data.model).wrap { controller ->
                controller.onDelete = {
                    data = data.dropEquationSystem(controller.data)
                    selected = null
                }
                controller.onEnabledChange = { enabled ->
                    val current = data.model.equationSystems.firstOrNull { it.uuid == controller.data.uuid }
                    if (current != null && current.enabled != enabled) {
                        data = data.updateEquationSystem(current, current.copy(enabled = enabled))
                        val editor = editorController as? EquationSystemEditController
                        if (editor != null && editor.data.uuid == current.uuid) {
                            editor.data = editor.data.copy(enabled = enabled)
                        }
                    }
                }
                controller.onDuplicate = {
                    val copy = controller.data.copy(
                        name = copyName(controller.data.name, data.model.equationSystems.map { it.name }),
                        id = (data.model.equationSystems.maxOfOrNull { it.id } ?: -1) + 1,
                        uuid = uuid4()
                    )
                    data = data.updateModel(
                        data.model.copy(
                            equationSystems = data.model.equationSystems.withCopyAfter(controller.data, copy)
                        )
                    )
                    selected = copy
                    editionTabPages.selectedPage = editionItem
                }
                Column(controller.container, size = ColumnSize.Full)
            }
        }

    val equationSystemsHeader = sectionHeader("calculator", "Equation systems", equationSystemsController, addEquationSystemButton)

    /** Les systèmes d'équations sont accessibles à partir du mode Avancé. */
    private fun showEquationSystems(visible: Boolean) {
        equationSystemsHeader.hidden = !visible
        equationSystemsController.hidden = !visible
    }

    val entitiesHeader = sectionHeader(entityIcon, "Agents", entitiesController, addEntityButton)
    val behavioursHeader = sectionHeader(behaviourIcon, "Behaviours", behavioursController, addBehaviourButton)
    val fieldsHeader = sectionHeader(fieldIcon, "Fields", fieldsController, addFieldButton)

    init {
        showModifiers(mode.showsModifiers)
        showMeasures(true)
        showFields(mode.showsFields)
        showGeometries(mode.showsGeometries)
        showExports(mode.showsExports)
        showEquationSystems(mode.showsEquationSystems)
    }

    val leftColumn = Column(
        searchController,
        entitiesHeader,
        entitiesController,
        fieldsHeader,
        fieldsController,
        behavioursHeader,
        behavioursController,
        measuresHeader,
        measuresController,
        geometriesHeader,
        geometriesController,
        equationSystemsHeader,
        equationSystemsController,
        modifiersHeader,
        modifiersController,
        problemsMessage,
        size = ColumnSize.S3
    ).apply {
        root.style.height = "80vh"
        root.style.overflowY = "auto"
    }

    val simulationController = SimulationRunController(
        model.simulation, model.model, page, false,
        onStep = { simulator: Simulator ->
            val entityCounts = simulator.lastEntitiesCount()
            entityChart.push(
                simulator.step,
                entityCounts.values.map { it.toDouble() },
            )
            entityChart.renderRequest()

            fieldChart.push(
                simulator.step,
                simulator.lastFieldAmount().values.map { it.toDouble() },
            )
            fieldChart.renderRequest()

            pushPropertySums(simulator.step)
            pushMeasureValues(simulator.step)

            refreshCounts()
        },
        onReset = {  simulator: Simulator ->
            // resets entity chart
            entityChart.reset()
            val entityCounts = simulator.lastEntitiesCount()
            entityChart.push(0, entityCounts.values.map { it.toDouble() })
            entityChart.renderRequest()

            // resets field chart
            fieldChart.reset()
            fieldChart.push(0, simulator.lastFieldAmount().values.map { it.toDouble() })
            fieldChart.renderRequest()

            // la courbe des propriétés repart du pas 0 avec les sommes du modèle initial
            propertySumsHistory.clear()
            propertyChart.reset()
            pushPropertySums(0)

            // la courbe des mesures repart aussi du pas 0 ; les séries suivent le modèle courant
            measureHistory.clear()
            measureChart.reset()
            syncMeasureSeries()
            pushMeasureValues(0)
        },
        onUpdate = { old, new, _ -> if (old != new) data = data.copy(simulation = new) }
    )

    /**
     * A Show(id) / Hide(id) meta-action changes page.appContext.hiddenEntityIds (or
     * hiddenFieldIds) from the simulation loop: the explorer switches did not see the event
     * that changed them, so they are told to re-read the sets, otherwise they keep a stale state.
     */
    init {
        simulationController.simulationViewController.onVisibilityChanged = {
            entitiesController.dataControllers.forEach { it.refresh() }
            fieldsController.dataControllers.forEach { it.refresh() }
        }
    }


    val emptyEditor = SubTitle(page.i18n("Select a element to edit it"))
        .also { it.root.classList.add("has-text-centered") }

    val editorColumn = Column(emptyEditor, size = ColumnSize.Full)

    var editorController: Controller<*, dynamic, dynamic>? = null

    // shared display mode for both charts: full history (step 0 -> current) or sliding window
    private val windowValues = (10..500 step 10).toList()
    private var plotWindowMode = false
    private var plotWindowSize = 100

    /**
     * Settings of the Records tab, kept by this browser (localStorage, never in the project file):
     * the format, the quality and the size of the pictures taken by `Capture()`, and the separator
     * of the CSV files. A capture or an export always reads the current value.
     */
    private var recordingSettings: RecordingSettings = loadRecordingSettings()

    /** Onglet Variables : variables globales typées du modèle. */
    val variablesController = VariablesController(model.model.variables, page) { variables ->
        if (data.model.variables != variables) {
            data = data.updateModel(data.model.copy(variables = variables))
        }
    }

    val settingsController = SimulationSettingsController(
        model.simulation.settings, page,
        initialUpdatePlan = model.model.updatePlan,
        onUpdatePlan = { newPlan ->
            data = data.copy(model = data.model.copy(updatePlan = newPlan))
        },
        initialSeed = model.simulation.seed,
        onUpdateSeed = { newSeed ->
            data = data.copy(simulation = data.simulation.copy(seed = newSeed))
        },
        initialValueInfo = true,
        onValueInfo = { enabled -> simulationController.simulationViewController.setValueInfo(enabled) },
        initialActualFps = true,
        onActualFps = { enabled -> simulationController.setActualFpsVisible(enabled) },
        initialWarnings = showWarnings,
        onWarnings = { enabled ->
            showWarnings = enabled
            refreshProblems(data.model, data.simulation)
        },
        initialSlidingWindow = plotWindowMode,
        initialWindowSize = plotWindowSize,
        onSlidingWindow = { checked, size -> applyPlotWindow(checked, size) },
        initialRecording = recordingSettings,
        onRecording = { settings ->
            recordingSettings = settings
            // remembered for the next visit, and handed to the view that encodes the captures
            saveRecordingSettings(settings)
            simulationController.simulationViewController.recordingSettings = settings
        }
    ) { _, new, _ ->
        data = data.copy(simulation = data.simulation.updateSettings(new))
    }

    val modelSearchController: ModelSearchController = ModelSearchController(page) {
        loaded -> data = loaded
        editionTabPages.selectedPage = simulationItem
    }

    val editionItem: TabPage = TabPage(TabItem(page.i18n("Model"), "boxes"), editorColumn)
    val simulationItem: TabPage = TabPage(TabItem(page.i18n("Simulation"), "play"), simulationController)
    val variablesItem: TabPage = TabPage(TabItem(page.i18n("Variables"), "calculator"), Box(variablesController.container))
    val environmentItem: TabPage = TabPage(TabItem(page.i18n("Settings"), "cogs"), settingsController)

    /** Masque l'onglet Variables en mode débutant (l'ordre est Simulation, Modèle, Variables, Réglages). */
    private fun setVariablesTabVisible(visible: Boolean) {
        val items = editionTabs.root.querySelectorAll("li")
        if (items.length > 2) {
            (items.item(2) as? HTMLElement)?.style?.display = if (visible) "" else "none"
        }
        if (!visible && editionTabPages.selectedPage == variablesItem) {
            editionTabPages.selectedPage = simulationItem
        }
    }

    val editionTabs = Tabs(fullWidth = true, boxed = true)
    /**
     * Le changement d'onglet passe par ce rappel : il est appelé **avant** que la page choisie
     * soit affichée, donc la moindre exception ici laissait l'onglet marqué actif mais la page
     * précédente à l'écran — symptôme : impossible d'ouvrir l'onglet Modèle, donc impossible de
     * sélectionner un comportement. Chaque étape est isolée.
     */
    val editionTabPages = TabPages(simulationItem, editionItem, variablesItem, environmentItem, tabs = editionTabs) { selected ->
        try {
            // sortir de l'onglet Modèle ferme aussi l'édition d'un comportement engendré
            if (selected != editionItem) {
                val current = this@ModelController.selected
                if (current is Behaviour && current.entityProxy != null) {
                    val finished = data.model.finalizeGeneratedBehaviours()
                    if (finished != data.model) data = data.updateModel(finished)
                }
            }
        } catch (e: Throwable) {
            console.error("onglet : fermeture du comportement engendré — " + (e.message ?: e.toString()))
        }
        try {
            if (selected == simulationItem) simulationController.resize()
        } catch (e: Throwable) {
            console.error("onglet : redimensionnement de la simulation — " + (e.message ?: e.toString()))
        }
        try {
            updateChartsVisibility(selected == simulationItem)
        } catch (e: Throwable) {
            console.error("onglet : cadre des courbes — " + (e.message ?: e.toString()))
        }
        try {
            refresh()
        } catch (e: Throwable) {
            console.error("onglet : rafraîchissement — " + (e.message ?: e.toString()))
        }
    }

    val centerColumn = Column(
        editionTabPages,
        size = ColumnSize.S6
    )

    /**
     * Les quatre courbes suivies, choisies dans une seule liste déroulante.
     *
     * Un onglet par courbe obligeait à afficher quatre titres, quatre boutons d'export et autant de
     * groupes dans l'en-tête : dans la colonne des courbes, cela débordait et poussait la légende
     * hors du cadre. Une seule liste remplace la barre d'onglets, et un seul bouton exporte les
     * valeurs de la courbe affichée.
     */
    private enum class ChartKind(val title: String, val icon: String) {
        AGENTS("Agents", "users"),
        FIELDS("Fields", "seedling"),
        PROPERTIES("Properties", "chart-area"),
        MEASURES("Sensors", "crosshairs"),
    }

    /** Courbe affichée. La sélection passe par [selectChart], jamais par affectation directe. */
    private var currentChart: ChartKind = ChartKind.AGENTS

    private fun pageOf(kind: ChartKind): TabPage = when (kind) {
        ChartKind.AGENTS -> entityChartItem
        ChartKind.FIELDS -> fieldChartItem
        ChartKind.PROPERTIES -> propertyChartItem
        ChartKind.MEASURES -> measureChartItem
    }

    private fun plotterOf(kind: ChartKind): PlotterController = when (kind) {
        ChartKind.AGENTS -> entityChart
        ChartKind.FIELDS -> fieldChart
        ChartKind.PROPERTIES -> propertyChart
        ChartKind.MEASURES -> measureChart
    }

    /** Bascule d'une courbe à l'autre : la page, le texte de la liste, puis la mise en page. */
    private fun selectChart(kind: ChartKind) {
        currentChart = kind
        chartsSelectorDropdown.text = page.i18n(kind.title)
        chartsTabs.selectedPage = pageOf(kind)
        updateTextEncodingVisibility()
        // la page vient d'être affichée : sa légende n'est mesurable qu'au tour suivant
        window.setTimeout({ alignChartsFrame() }, 80)
    }

    private val chartKinds = ChartKind.entries

    val chartsSelectorDropdown: Dropdown = Dropdown(
        text = page.i18n(ChartKind.AGENTS.title), icon = Icon(ChartKind.AGENTS.icon), rounded = true
    ) {
        chartsSelectorDropdown.items = chartKinds.map { kind ->
            DropdownSimpleItem(page.i18n(kind.title), Icon(kind.icon)) { selectChart(kind) }
        }
    }

    /** Le choix de la courbe affichée, à la place de la barre d'onglets. */
    val chartsSelectorControl: Control = Control(chartsSelectorDropdown)

    /**
     * Un seul export : celui de la courbe affichée. Chaque famille garde son fichier et ses
     * colonnes (`agents.csv`, `fields.csv`, `properties.csv`, `measures.csv`) ; c'est le bouton qui
     * change de cible, pas le format.
     */
    var exportChartsCsvButton = iconButton(Icon("file-csv"), ElementColor.Info, true) {
        exportCurrentChart(recordingSettings.csvSeparator)
    }.apply {
        root.setAttribute("title", page.i18n("Export the values of the displayed curves (CSV)"))
    }

    private fun exportCurrentChart(separator: CsvSeparator) {
        when (currentChart) {
            ChartKind.AGENTS -> exportAgentsCsv(separator)
            ChartKind.FIELDS -> exportFieldsCsv(separator)
            ChartKind.PROPERTIES -> exportPropertiesCsv(separator)
            ChartKind.MEASURES -> exportMeasuresCsv(separator)
        }
    }

    private fun exportAgentsCsv(separator: CsvSeparator) {
        // the separator chosen in the Records tab is written between the columns, and a name that
        // holds it is quoted, so the header always has one column per agent type
        val header = csvLine(
            listOf("step") + data.model.entities.map { it.name.ifBlank { "${it.id}" } }, separator
        )
        val content = (0 until simulationController.simulator.step).joinToString("\n") { step ->
            val counts = data.model.entities.map { simulationController.simulator.entityCountHistory[it]?.get(step) ?: 0 }
            csvLine(listOf("$step") + counts.map { "$it" }, separator)
        }
        download("agents.csv", stringHref("$header\n$content"))
    }

    private fun exportFieldsCsv(separator: CsvSeparator) {
        // same rule as the agents: the separator of the Records tab, and quoted names
        val header = csvLine(
            listOf("step") + data.model.fields.map { it.name.ifBlank { "${it.id}" } }, separator
        )
        val content = (0 until simulationController.simulator.step).joinToString("\n") { step ->
            val amounts = data.model.fields.map { simulationController.simulator.fieldAmountHistory[it]?.get(step) ?: 0f }
            csvLine(listOf("$step") + amounts.map { "$it" }, separator)
        }
        download("fields.csv", stringHref("$header\n$content"))
    }

    /**
     * Export de la somme des propriétés par pas : une colonne par propriété de la courbe, même règle
     * de séparateur que les autres exports.
     */
    private fun exportPropertiesCsv(separator: CsvSeparator) {
        val header = csvLine(listOf("step") + propertyNames, separator)
        val content = propertySumsHistory.joinToString("\n") { (step, values) ->
            csvLine(listOf("$step") + values.map { "$it" }, separator)
        }
        download("properties.csv", stringHref("$header\n$content"))
    }

    /**
     * Export des propriétés de mesure : une colonne par propriété, nommée `Mesure.propriété` — la
     * même étiquette que la légende de la courbe, pour qu'un CSV se relise sans se demander quelle
     * série il contient.
     */
    private fun exportMeasuresCsv(separator: CsvSeparator) {
        val header = csvLine(listOf("step") + measureSeries.map { it.label() }, separator)
        val content = measureHistory.joinToString("\n") { (step, values) ->
            csvLine(listOf("$step") + values.map { "$it" }, separator)
        }
        download("measures.csv", stringHref("$header\n$content"))
    }

    /**
     * Conversion appliquée aux propriétés de **texte** dans la courbe des propriétés : la courbe
     * n'a que des nombres, il faut donc convertir. Valeurs **brutes** (pas de normalisation) :
     * la longueur du texte, le nombre qui le commence, son empreinte dans [0, 1) ou sa valeur
     * numérique quand le texte en est une.
     */
    var textEncoding: NumericEncoding = NumericEncoding.Length

    /**
     * Vrai dès qu'un type d'agent déclare une propriété de type chaîne. Le modèle interrogé est
     * celui que la vue de simulation utilise : c'est le seul dont on sait qu'il est à jour au
     * moment où l'en-tête des courbes est rafraîchi.
     */
    private fun hasTextProperties(): Boolean {
        return simulationController.hasTextProperty
    }

    private fun encodingLabel(encoding: NumericEncoding): String = page.i18n(
        when (encoding) {
            NumericEncoding.Length -> "Text length"
            NumericEncoding.Prefix -> "Leading number"
            NumericEncoding.Hash -> "Hash, 0 to 1"
            NumericEncoding.Whole -> "Whole text, as an integer"
            NumericEncoding.Parse -> "Whole text (a number)"
        }
    )

    private fun chooseTextEncoding(encoding: NumericEncoding) {
        textEncoding = encoding
        textEncodingDropdown.text = encodingLabel(encoding)
        // l'historique mêlerait deux conversions : on le vide, la courbe repart au pas courant
        propertySumsHistory.clear()
        propertyChart.reset()
        propertyChart.push(0, propertyNames.map { 0.0 })
        propertyChart.renderRequest()
    }

    /**
     * Choix de conversion des textes, à côté des séries de propriétés : il n'apparaît que si au
     * moins un type d'agent déclare une propriété de type chaîne.
     */
    /** Encodages offerts dans l'interface : les quatre qui marchent sur n'importe quel texte. */
    private val displayEncodings = listOf(
        NumericEncoding.Length, NumericEncoding.Prefix, NumericEncoding.Hash, NumericEncoding.Whole
    )

    val textEncodingDropdown: Dropdown = Dropdown(
        text = page.i18n("Text length"), icon = Icon("font"), rounded = true
    ) {
        textEncodingDropdown.items = displayEncodings.map { encoding ->
            DropdownSimpleItem(encodingLabel(encoding), Icon("font")) { chooseTextEncoding(encoding) }
        }
    }

    /** Conteneur de la liste : masqué par son attribut `hidden`, comme la barre d'affichage. */
    val textEncodingControl: Control = Control(textEncodingDropdown).apply { hidden = true }

    /** La liste n'apparaît que pour la courbe des propriétés et si un texte y est suivi. */
    private fun updateTextEncodingVisibility() {
        textEncodingControl.hidden =
            currentChart != ChartKind.PROPERTIES || !simulationController.hasTextProperty
    }

    /**
     * Hauteur du tracé lui-même (le canevas de la courbe), en pixels, légende non comprise.
     *
     * Le cadre bleu ne suit plus le bas du cadre de simulation : il s'arrête sous la courbe et sa
     * légende, et seule cette hauteur de tracé décide de sa taille. Elle est réglable dans la
     * liste déroulante de l'en-tête et conservée dans le navigateur, pas dans le modèle : c'est
     * une préférence de lecture, elle ne doit pas voyager avec un `.nbd2`.
     */
    private var chartsPlotHeight: Int = readChartsPlotHeight()

    /** Hauteurs offertes dans la liste déroulante. */
    private val chartsPlotHeights = listOf(250, 300, 400, 500, 600, 800)

    private companion object {
        /** Clé de la hauteur de tracé dans le stockage local du navigateur. */
        const val CHARTS_PLOT_HEIGHT_KEY = "centyllion.charts.plotHeight"
        const val CHARTS_PLOT_HEIGHT_DEFAULT = 400

        /** Hauteur de la zone des courbes quand la page affichée n'a qu'un message. */
        const val EMPTY_CHART_HEIGHT = 120.0

        fun readChartsPlotHeight(): Int =
            window.localStorage.getItem(CHARTS_PLOT_HEIGHT_KEY)?.toIntOrNull()
                ?.coerceIn(200, 900) ?: CHARTS_PLOT_HEIGHT_DEFAULT
    }

    private fun chooseChartsPlotHeight(height: Int) {
        chartsPlotHeight = height.coerceIn(200, 900)
        chartsPlotHeightDropdown.text = "$chartsPlotHeight px"
        window.localStorage.setItem(CHARTS_PLOT_HEIGHT_KEY, chartsPlotHeight.toString())
        resizeCharts()
    }

    /** Hauteur du tracé, à côté des séries de propriétés. */
    val chartsPlotHeightDropdown: Dropdown = Dropdown(
        text = "$chartsPlotHeight px", icon = Icon("arrows-alt-v"), rounded = true
    ) {
        chartsPlotHeightDropdown.items = chartsPlotHeights.map { height ->
            DropdownSimpleItem("$height px", Icon("arrows-alt-v")) { chooseChartsPlotHeight(height) }
        }
    }

    /** Conteneur de la liste, comme les autres commandes de l'en-tête. */
    val chartsPlotHeightControl: Control = Control(chartsPlotHeightDropdown)

    /**
     * En-tête des courbes : le choix de la courbe, l'export de la courbe affichée, la conversion
     * des textes et la hauteur du tracé.
     *
     * Une rangée `flex` qui **passe à la ligne** plutôt qu'un `Level` : dans la colonne des courbes
     * (un quart de la largeur), un `Level` centré rognait le dernier contrôle — la hauteur
     * n'affichait plus que « 4 » au lieu de « 400 px ».
     */
    val chartsHeader = Div(
        chartsSelectorControl,
        exportChartsCsvButton,
        textEncodingControl,
        chartsPlotHeightControl
    ).apply {
        root.style.setProperty("display", "flex")
        root.style.setProperty("flex-wrap", "wrap")
        root.style.setProperty("align-items", "center")
        root.style.setProperty("gap", "0.4rem")
        root.style.setProperty("margin-bottom", "0.35rem")
    }

    private fun createEntityPlots(): List<Plot> = data.model.entities.map {
        Plot(
            label = it.label(true),
            stroke = it.color.toRGB(),
            startHidden = !data.model.doesEntityCountCanChange(it)
        )
    }

    private fun createFieldPlots(): List<Plot> = data.model.fields.map { field ->
        Plot(label = field.label(true), stroke = field.color.toRGB() )
    }

    /**
     * Séries de l'onglet « Propriétés » : une par propriété déclarée, plus l'âge. `age` est
     * décochée au départ — elle écrase les autres séries par sa croissance linéaire — mais la
     * légende permet de l'afficher comme les autres.
     */
    private var propertyNames: List<String> =
        data.model.entities.flatMap { entity -> entity.properties.map { it.name } }.distinct() + "age"

    private val propertyPalette = listOf(
        "#3273dc", "#c92a2a", "#2f9e44", "#b8860b", "#7957d5",
        "#00b89c", "#e05d1c", "#0a7ea4", "#a03ab0", "#5c6b73"
    )

    private fun createPropertyPlots(): List<Plot> = propertyNames.mapIndexed { index, name ->
        Plot(
            label = name,
            stroke = (if (name == "age") "#8a8a8a" else propertyPalette[index % propertyPalette.size]).toRGB(),
            startHidden = name == "age"
        )
    }

    /**
     * La liste des propriétés suit le modèle : elle est recalculée à chaque ouverture, sinon
     * l'onglet resterait sur les propriétés du modèle précédent (ou sur le seul `age` quand la
     * page est construite avant le chargement).
     */
    private fun refreshPropertyPlots() {
        // la liste des séries vient d'être relue : c'est le bon moment pour décider si le choix
        // de conversion des textes a lieu d'être affiché
        updateTextEncodingVisibility()
        propertyNames = data.model.entities.flatMap { entity -> entity.properties.map { it.name } }.distinct() + "age"
        propertySumsHistory.clear()
        propertyChart.data = createPropertyPlots()
        propertyChart.hidden = propertyNames.isEmpty()
        propertyChart.push(0, propertyNames.map { 0.0 })
        propertyChart.renderRequest()
    }

    /**
     * Somme, sur tous les agents visibles, de chaque propriété déclarée, plus l'âge sous le nom
     * `age`. La lecture passe par les mêmes accesseurs que l'infobulle — `currentAgents`,
     * `propertyValue`, `ageAt` —, donc la courbe et la case survolée ne peuvent pas diverger.
     */
    /**
     * Valeur numérique d'une propriété pour la courbe : un texte est converti par [textEncoding],
     * un texte qui n'est pas un nombre comptant pour zéro. Aucune normalisation : la courbe
     * montre la valeur telle que la conversion la donne.
     */
    private fun propertyNumber(value: PropertyValue?): Double? = when (value) {
        null -> null
        is PropertyValue.Text -> try {
            textEncoding.applyTo(value.value)
        } catch (e: Throwable) {
            0.0
        }

        else -> value.numberOrNull()
    }

    private fun currentPropertySums(): Map<String, Double> {
        val sums = mutableMapOf<String, Double>()
        val names = propertyNames.filter { it != "age" }
        names.forEach { sums[it] = 0.0 }
        sums["age"] = 0.0
        val simulator = simulationController.simulator
        val agents = simulator.currentAgents
        for (index in agents.indices) {
            if (agents[index] < 0) continue
            for (name in names) {
                val value = propertyNumber(simulator.propertyValue(index, name)) ?: continue
                sums[name] = (sums[name] ?: 0.0) + value
            }
            sums["age"] = (sums["age"] ?: 0.0) + simulator.ageAt(index).coerceAtLeast(0)
        }
        return sums
    }

    /** Historique des sommes, dans l'ordre de [propertyNames] : sert la courbe et l'export. */
    private val propertySumsHistory = mutableListOf<Pair<Int, List<Double>>>()

    private fun pushPropertySums(step: Int) {
        // la liste suit le modèle réellement chargé : un chargement remplit le modèle sur place,
        // l'observateur ne voit donc pas toujours de nouveau modèle
        val names = data.model.entities.flatMap { entity -> entity.properties.map { it.name } }.distinct() + "age"
        if (names != propertyNames) {
            propertyNames = names
            propertyChart.data = createPropertyPlots()
            propertySumsHistory.clear()
        }
        val sums = currentPropertySums()
        val values = propertyNames.map { sums[it] ?: 0.0 }
        if (propertySumsHistory.lastOrNull()?.first == step) propertySumsHistory.removeAt(propertySumsHistory.lastIndex)
        propertySumsHistory.add(step to values)
        propertyChart.push(step, values)
        propertyChart.renderRequest()
    }

    /**
     * Une série de l'onglet « Mesures » : la propriété [property] de la mesure [measure].
     *
     * L'étiquette `Mesure.propriété` est la même dans la légende, l'infobulle et l'export
     * `measures.csv` : un fichier se relit sans se demander de quelle mesure vient la colonne.
     */
    private data class MeasureSeries(val measure: Measure, val property: MeasureProperty) {
        fun label(): String = "${measure.label}.${property.name}"
    }

    /** Séries courantes de la courbe des mesures, dans l'ordre du modèle. */
    private var measureSeries: List<MeasureSeries> = emptyList()

    /** Historique des valeurs échantillonnées, dans l'ordre de [measureSeries] : courbe et export. */
    private val measureHistory = mutableListOf<Pair<Int, List<Double>>>()

    private fun createMeasurePlots(): List<Plot> = measureSeries.mapIndexed { index, series ->
        Plot(
            label = series.label(),
            stroke = propertyPalette[index % propertyPalette.size].toRGB(),
        )
    }

    /**
     * Relit les séries du modèle. Un chargement remplit le modèle sur place, l'observateur ne voit
     * donc pas toujours un nouveau modèle : la liste est comparée à chaque pas, et refaite si les
     * mesures ou leurs propriétés ont changé (sinon la courbe garderait des séries disparues).
     *
     * Les séries changent → l'historique est jeté (les anciens points n'ont pas le bon nombre de
     * valeurs) ; la visibilité de l'onglet suit, elle, l'état réel des séries à chaque appel.
     */
    private fun syncMeasureSeries() {
        val series = data.model.measures.flatMap { measure ->
            measure.properties.map { property -> MeasureSeries(measure, property) }
        }
        if (series.map { it.label() } != measureSeries.map { it.label() }) {
            measureSeries = series
            measureHistory.clear()
            measureChart.data = createMeasurePlots()
        }
        refreshMeasureVisibility()
    }

    /** L'onglet, son titre et son export n'ont de sens que si le modèle déclare une mesure. */
    private fun refreshMeasureVisibility() {
        val empty = measureSeries.isEmpty()
        measureChart.hidden = empty
        noMeasureMessage.hidden = !empty
    }

    /**
     * Valeurs échantillonnées des propriétés de mesure au pas [step].
     *
     * La courbe lit `measureSample`, c'est-à-dire **exactement ce qu'une formule lit** : une
     * propriété sans échantillon (avant le premier pas, ou un agrégat sans agent) vaut 0 comme dans
     * une formule, et une cadence de `k` pas donne un escalier — la valeur est conservée entre deux
     * observations.
     */
    private fun pushMeasureValues(step: Int) {
        syncMeasureSeries()
        if (measureSeries.isEmpty()) return
        val values = measureSeries.map { series ->
            simulationController.simulator.measureSample(series.measure.id, series.property.name) ?: 0.0
        }
        if (measureHistory.lastOrNull()?.first == step) measureHistory.removeAt(measureHistory.lastIndex)
        measureHistory.add(step to values)
        measureChart.push(step, values)
        measureChart.renderRequest()
    }

    val entityChart: PlotterController = PlotterController(
        page.i18n("Agents"), page.i18n("Step"),
        createEntityPlots(), size(window.innerWidth/4.0, window.innerHeight * if (data.model.fields.isEmpty()) 0.8 else 0.4),
        roundPoints = true,
    ).apply {
        push(0, simulationController.simulator.entitiesCounts().values.map { it.toDouble() })
    }

    val fieldChart: PlotterController = PlotterController(
        page.i18n("Fields"), page.i18n("Step"),
        createFieldPlots(), size(window.innerWidth/4.0, window.innerHeight/3.0)
    ).apply { hidden = this@ModelController.data.model.fields.isEmpty() }

    val propertyChart: PlotterController = PlotterController(
        page.i18n("Properties"), page.i18n("Step"),
        createPropertyPlots(), size(window.innerWidth/4.0, window.innerHeight/3.0)
    ).apply {
        hidden = propertyNames.isEmpty()
        push(0, propertyNames.map { 0.0 })
    }

    /**
     * Courbe des mesures : une série par propriété de mesure, alimentée par le **dernier
     * échantillon**, donc par ce que les formules lisent. Sans mesure, l'onglet affiche une
     * explication plutôt qu'un cadre vide qui ressemblerait à une panne.
     */
    val measureChart: PlotterController = PlotterController(
        page.i18n("Sensors"), page.i18n("Step"),
        createMeasurePlots(), size(window.innerWidth/4.0, window.innerHeight/3.0)
    )

    private val noMeasureMessage = SubTitle(
        page.i18n("No sensor: create one in the Sensors section of the model")
    ).apply {
        root.classList.add("has-text-centered", "has-text-grey")
        hidden = data.model.measures.isNotEmpty()
    }

    init {
        // état initial de l'onglet : la courbe s'il y a des mesures, l'explication sinon
        measureChart.hidden = data.model.measures.isEmpty()
    }

    private fun applyPlotWindow(checked: Boolean, sizeValue: Int) {
        plotWindowMode = checked
        plotWindowSize = sizeValue
        val w = if (checked) sizeValue else 0
        entityChart.window = w
        fieldChart.window = w
        propertyChart.window = w
        measureChart.window = w
        entityChart.renderRequest()
        fieldChart.renderRequest()
        propertyChart.renderRequest()
        measureChart.renderRequest()
    }

    /** Barre d'onglets de la zone de droite : masquée, le choix se fait dans la liste déroulante. */
    private val chartsTabBar = Tabs(boxed = true).apply { hidden = true }

    /** Message de la page « Champs » quand le modèle n'en déclare aucun. */
    private val noFieldMessage = SubTitle(
        page.i18n("No field in the model: create one in the Fields section")
    ).apply {
        root.classList.add("has-text-centered", "has-text-grey")
        hidden = data.model.fields.isNotEmpty()
    }

    /**
     * Zone de droite : une page par courbe, avec sa légende (les séries que l'on coche). Une seule
     * page est affichée, choisie dans la liste déroulante de l'en-tête ; la barre d'onglets existe
     * encore pour porter les pages, mais elle est masquée — à quatre onglets elle débordait de la
     * colonne et poussait la légende hors du cadre.
     */
    val entityChartItem = TabPage(TabItem(page.i18n("Agents"), "users"), entityChart.container)
    val fieldChartItem = TabPage(TabItem(page.i18n("Fields"), "seedling"), Div(fieldChart.container, noFieldMessage))
    val propertyChartItem = TabPage(TabItem(page.i18n("Properties"), "chart-area"), propertyChart.container)
    val measureChartItem = TabPage(TabItem(page.i18n("Sensors"), "crosshairs"), Div(measureChart.container, noMeasureMessage))
    val chartsTabs = TabPages(
        entityChartItem, fieldChartItem, propertyChartItem, measureChartItem,
        tabs = chartsTabBar
    )

    /**
     * Cadre **bleu** autour de toute la zone des courbes : les exports, les onglets, les courbes
     * et la légende qui choisit les séries affichées. Il répond au cadre vert de la simulation et
     * au cadre rouge de l'édition.
     */
    private val chartsFrameTitle = Label(page.i18n("Curves")).apply {
        root.classList.add("is-size-7")
        root.style.setProperty("color", "#3273dc")
        root.style.setProperty("text-transform", "uppercase")
        root.style.setProperty("letter-spacing", "0.04em")
        root.style.setProperty("margin-bottom", "0.2rem")
    }

    /**
     * Barre d'outils de la zone des courbes, posée juste au-dessus du cadre : annuler, rétablir
     * et le mode expert. Elle occupe exactement la hauteur de la barre d'onglets de la page, si
     * bien que les deux zones commencent à la même hauteur.
     */
    val chartsToolsRow: Div = Div().apply {
        root.style.setProperty("display", "flex")
        root.style.setProperty("align-items", "center")
        root.style.setProperty("justify-content", "flex-start")
        root.style.setProperty("gap", "0.75rem")
        root.style.setProperty("padding-left", "0.25rem")
        // les boutons sont ajoutés après la construction de la page : le mode expert n'existe
        // pas encore quand ce contrôleur est créé (voir l'init plus bas)
    }

    val chartsFrame = Div(chartsFrameTitle, chartsHeader, chartsTabBar, chartsTabs).apply {
        root.style.setProperty("border", "2px solid #3273dc")
        root.style.setProperty("border-radius", "6px")
        root.style.setProperty("padding", "0.35rem 0.5rem 0.5rem")
    }

    val rightColumn = Column(
        chartsToolsRow, chartsFrame,
        exportsHeader, exportsController,
        size = ColumnSize.S3
    )

    init {
        // après le premier rendu : le premier onglet devient actif (sinon les deux pages
        // s'empilent) et les courbes prennent la hauteur de la grille
        window.setTimeout({
            try {
            selectChart(ChartKind.AGENTS)
            // annuler, rétablir et le mode expert, au-dessus du cadre des courbes
            (page as? com.centyllion.client.page.ShowPage)?.let { show ->
                chartsToolsRow.root.appendChild(show.undoButton.root)
                chartsToolsRow.root.appendChild(show.redoButton.root)
                chartsToolsRow.root.appendChild(show.modeSelect.root)
            }
            } catch (e: Throwable) {
                console.error("init courbes: " + (e.message ?: e.toString()))
            }
            alignChartsFrame()
        }, 250)
        // la grille change de hauteur avec la fenêtre : les courbes suivent
        window.addEventListener("resize", { window.setTimeout({ alignChartsFrame() }, 120) })
    }

    /**
     * Les courbes ne servent qu'à la simulation : hors de cet onglet elles disparaissent, et la
     * zone du modèle prend la largeur libérée (75 % au lieu de 50 %).
     */
    /**
     * Seul le cadre des courbes disparaît hors de l'onglet Simulation : la rangée d'outils
     * (annuler, rétablir, mode expert) reste visible sur les onglets Modèle et Paramètres.
     *
     * Cette méthode est appelée **pendant** le changement d'onglet : la moindre exception ici
     * laissait la page précédente en place, donc plus aucun comportement ne s'ouvrait. Elle est
     * donc entièrement protégée, et une erreur de mise en page n'est plus qu'un message console.
     */
    private fun updateChartsVisibility(simulationVisible: Boolean) {
        try {
            // Les colonnes gardent leur largeur Bulma (6/3) : les forcer en flex laissait les
            // pages de l'éditeur à largeur nulle, donc plus rien de sélectionnable.
            chartsFrame.hidden = !simulationVisible
            rightColumn.hidden = false
            if (simulationVisible) alignChartsFrame()
        } catch (e: Throwable) {
            console.error("updateChartsVisibility: " + (e.message ?: e.toString()))
        }
    }

    override val container = Columns(
        leftColumn, centerColumn, rightColumn,
        multiline = true,
    ).apply {
        // l'onglet Simulation est celui qui s'ouvre par défaut
        updateChartsVisibility(true)
    }

    fun refreshCounts() {
        // refreshes entity counts
        /* TODO
        val counts = simulationController.simulator.lastEntitiesCount().values
        entitiesController.dataControllers.zip(counts) { controller, count ->
            val source = controller.source
            if (source is EntityRunController) source.count = count
        }

        // refreshes field amounts
        val amounts = simulationController.simulator.lastFieldAmount().values
        fieldsController.dataControllers.zip(amounts) { controller, amount ->
            val source = controller.source
            if (source is FieldRunController) source.amount = amount
        }
         */
    }

    override fun refresh() {
        updateTextEncodingVisibility()
        // TODO refresh
        resizeCharts()
    }

    fun dispose() {
        // stop simulation
        simulationController.dispose()
    }

    /**
     * Chaque courbe prend la largeur de sa colonne et la hauteur de la grille, moins la barre
     * d'onglets, le titre et la légende : la zone de droite a donc la hauteur de la grille.
     */
    /** Haut de la colonne des courbes quand aucune marge d'alignement n'est appliquée. */
    private var chartsBaseTop: Double? = null

    /**
     * Aligne le cadre des courbes sur celui de la simulation : même haut, même bas. La colonne
     * des courbes commence au haut de la page, alors que la simulation commence sous la barre
     * d'onglets : sans ce calage, les deux cadres sont décalés de la hauteur des onglets.
     */
    fun alignChartsFrame() {
        val row = chartsToolsRow.root.getBoundingClientRect()
        if (chartsBaseTop == null) chartsBaseTop = row.top
        val greenTop = simulationController.simulationFrame.root.getBoundingClientRect().top
        // la rangée d'outils occupe la hauteur qui sépare le haut de la page du haut de la
        // simulation : elle se cale donc sur la barre d'onglets
        chartsToolsRow.root.style.setProperty(
            "height", "${kotlin.math.max(34.0, greenTop - chartsBaseTop!!).toInt()}px"
        )
        // Le bas du cadre bleu n'est plus asservi à celui du cadre vert : il se termine sous la
        // courbe et ses sélecteurs. On efface donc toute hauteur imposée par une version
        // précédente, pour que le cadre reprenne la hauteur de son contenu.
        if (chartsFrame.root.style.height.isNotEmpty()) chartsFrame.root.style.removeProperty("height")
        resizeCharts()
    }

    fun resizeCharts() {
        if (simulationController.simulationViewController.gridPixelHeight < 40) return
        chartsTabs.root.style.setProperty("overflow", "hidden")
        val plot = chartsPlotHeight.toDouble()
        val chart = plotterOf(currentChart)

        // la largeur vient de la colonne qui contient la page, la hauteur du tracé est choisie
        val parent = chart.root.parentElement
        if (parent is HTMLElement) {
            val w = parent.offsetWidth - 30.0
            if (w > 0) chart.size = size(w, plot)
        }

        // La hauteur du cadre suit la légende de la courbe **affichée** : une courbe à douze séries
        // demande deux ou trois rangées de sélecteurs. Mesurer les quatre courbes donnait la plus
        // grande légende à toutes, et mesurer aucune rognait le bas de celle qui est à l'écran.
        val canvas = chart.root.querySelector("canvas") as? HTMLElement
        val shown = canvas != null && canvas.offsetHeight > 0
        val legend = if (shown) kotlin.math.max(80.0, (chart.root.offsetHeight - canvas!!.offsetHeight).toDouble()) else 0.0
        // une page sans courbe n'affiche qu'un message : inutile de réserver la place d'un tracé
        val height = if (shown) plot + legend + 6 else EMPTY_CHART_HEIGHT
        chartsTabs.root.style.setProperty("height", "${height.toInt()}px")
    }

}
