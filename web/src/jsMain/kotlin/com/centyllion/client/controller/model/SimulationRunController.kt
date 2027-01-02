package com.centyllion.client.controller.model

import bulma.*
import kotlinx.browser.document
import org.w3c.dom.HTMLInputElement
import bulma.extension.Slider
import bulma.extension.Switch
import com.centyllion.client.capture.CaptureDestination
import com.centyllion.client.capture.CaptureFallback
import com.centyllion.client.capture.CaptureResult
import com.centyllion.client.capture.DataExportResult
import com.centyllion.client.capture.WorkFolder
import com.centyllion.client.journal.JournalPanel
import com.centyllion.client.controller.utils.withTooltip
import com.centyllion.client.page.BulmaPage
import com.centyllion.client.toggleElementToFullScreen
import com.centyllion.expression.NumericEncoding
import com.centyllion.model.FieldPalette
import com.centyllion.model.Geometry
import com.centyllion.model.Measure
import com.centyllion.model.PropertyType
import com.centyllion.model.EntityModel
import com.centyllion.model.JournalLevel
import com.centyllion.model.PARALLEL_UPDATE_PLAN
import com.centyllion.model.SEQUENTIAL_UPDATE_PLAN
import com.centyllion.model.Simulation
import com.centyllion.model.SimulationLoop
import com.centyllion.model.SimulationSettings
import com.centyllion.model.Simulator
import com.centyllion.model.exportCsv
import com.centyllion.model.formatPauseSeconds
import kotlinx.browser.window
import kotlin.js.Date
import org.w3c.dom.MutationObserver
import org.w3c.dom.events.Event
import kotlin.math.round
import org.w3c.dom.MutationObserverInit
import kotlin.properties.Delegates.observable
import bulma.Field as BField

class SimulationRunController(
    simulation: Simulation, model: EntityModel,
    val page: BulmaPage, readOnly: Boolean = false,
    val onStep: (simulator: Simulator) -> Unit = {},
    val onReset: (simulator: Simulator) -> Unit = {},
    val onUpdate: (old: Simulation, new: Simulation, controller: SimulationRunController) -> Unit = { _, _, _ -> }
) : Controller<Simulation, EntityModel, BulmaElement> {

    override var data: Simulation by observable(simulation) { _, old, new ->
        if (old != new) {
            if (!old.changesTheRunTo(new)) {
                // un réglage d'affichage (grille, fond, saturation) ne relance pas la simulation :
                // reconstruire le simulateur remettrait le pas à zéro
                currentSimulator.displaySettings = new.settings
                currentSimulator.fieldEpsilon = new.settings.fieldEpsilon.toFloat().let {
                    if (it.isFinite() && it > 0f) it else com.centyllion.model.minField
                }
                if (old.fieldInitial != new.fieldInitial) {
                    currentSimulator.updateInitialFieldCells(new.fieldInitial)
                    onUpdate(old, new, this@SimulationRunController)
                }
                if (old.settings.displayProperty != new.settings.displayProperty ||
                    old.settings.displayOthers != new.settings.displayOthers ||
                    old.settings.renderMode != new.settings.renderMode ||
                    old.settings.renderPalette != new.settings.renderPalette ||
                    old.settings.renderAgents != new.settings.renderAgents) {
                    applyDisplayDefaults(new.settings)
                }
                syncRenderEnvironmentControls()
                simulationViewController.render()
                refresh()
                return@observable
            }
            currentSimulator = Simulator(context, new, page.appContext.locale)
            loop = SimulationLoop(currentSimulator)
            simulationViewController.data = currentSimulator
            applyDisplayDefaults(new.settings)
            running = false
            onUpdate(old, new, this@SimulationRunController)
            refresh()
        }
    }

    override var context: EntityModel by observable(model) { _, old, new ->
        if (old != new) {
            data = data.cleaned(new)
            currentSimulator = Simulator(new, data, page.appContext.locale)
            loop = SimulationLoop(currentSimulator)
            simulationViewController.data = currentSimulator
            applyDisplayDefaults(data.settings)
            running = false
            refresh()
        }
    }

    override var readOnly: Boolean by observable(readOnly) { _, old, new ->
        if (old != new) {
            simulationViewController.readOnly = new
            updateLockedModeMessages()
        }
    }

    private var currentSimulator = Simulator(context, data, page.appContext.locale)

    /**
     * Run/pause state of the loop: the control meta-actions (Pause, Pause(t), RunOneStep,
     * RunNStep, Rewind, Restart) change it at the end of the step that emitted them. An
     * indefinite pause is lifted only from the interface; a timed pause resumes by itself.
     */
    private var loop = SimulationLoop(currentSimulator)

    val simulator get() = currentSimulator

    private var running: Boolean by observable(false) { _, old, new ->
        if (old != new) {
            if (new) {
                resetActualFps()
                lastRenderTimestamp = 0.0
                // the loop is started only when it does not already run: mirroring the state of
                // the loop (a timed pause keeps `running` true) must not lift its own pause
                if (!loop.running) loop.start()
            } else {
                loop.stop()
                lastStepTimestamp = 0.0
                lastRenderTimestamp = 0.0
                resetActualFps()
                simulationViewController.render()
                refresh()
            }
            simulationViewController.running = new
            if (new) {
                refreshButtons()
            }
        }
    }

    val isRunning get() = running

    private var disposed = false

    private var fps = 50.0
    private var lastStepTimestamp = 0.0
    private var lastRequestSkipped = true
    private var lastFpsColorRefresh = 0
    private var lastRenderTimestamp = 0.0

    /** Cadence maximale de repeinte pendant la course : 20 Hz, indépendante du pas de simulation. */
    private val renderIntervalMs = 50.0

    // simulation execution controls
    val rewindButton = iconButton(Icon("fast-backward"), ElementColor.Danger, rounded = true) { reset() }
    val runButton = iconButton(Icon("play"), ElementColor.Primary, rounded = true) { run() }
    val stepButton = iconButton(Icon("step-forward"), ElementColor.Primary, rounded = true) { step() }
    val stopButton = iconButton(Icon("stop"), ElementColor.Warning, rounded = true) { stop() }
    /**
     * Plan de mise à jour. L'icône reste la même dans les deux modes ; en séquentiel elle est
     * barrée d'un trait rouge (`.centy-slash`), et l'infobulle dit le mode courant.
     */
    val parallelIcon = Icon("layer-group")

    val parallelButton = iconButton(parallelIcon, ElementColor.Primary, rounded = true) {
        val newPlan = if (context.isSequentialUpdate) PARALLEL_UPDATE_PLAN else SEQUENTIAL_UPDATE_PLAN
        context = context.copy(updatePlan = newPlan)
        updateParallelLook()
    }

    /** Met à jour l'icône et l'infobulle du plan de mise à jour. */
    fun updateParallelLook() {
        val sequential = context.isSequentialUpdate
        parallelIcon.root.classList.toggle("centy-slash", sequential)
        parallelIcon.root.style.color = if (sequential) "#d63031" else ""
        parallelButton.withTooltip(
            if (sequential) page.i18n("Update plan: sequential (cells one after the other) — click for parallel")
            else page.i18n("Update plan: parallel (all cells read the state of the step) — click for sequential")
        )
    }

    val fpsSlider = Slider(
        fps.toString(), "1", "200", "1", color = ElementColor.Info, circle = true
    ) { _, value ->
        fps = value.toDouble()
        setFpsColor(false)
        fpsLabel.text = if (fps >= 200) "max" else "$value fps"
    }.apply {
        root.style.width = "100px"
        root.title = page.i18n("Simulation speed")
    }

    /** Itération courante, dans une pastille verte comme celle des fps. */
    val stepLabel = Button("0", rounded = true, color = ElementColor.Success)

    val fpsLabel = Button("$fps fps", rounded = true, color = ElementColor.Info)

    // ------------------------------------------------ measured (actual) fps

    private var actualFpsVisible = true
    private val actualFpsSamples = ArrayDeque<Double>()
    private var actualFpsStarted = false
    private var lastActualFpsUpdate = 0.0
    private var actualFpsValue: Double? = null

    /** Measured simulation steps per second, next to the target fps setting. */
    private val actualFpsLabel = Button("fps : —", rounded = true, color = ElementColor.Light)
    private val actualFpsControl = Control(actualFpsLabel)

    private fun actualFpsText(): String {
        val value = actualFpsValue
        return if (value == null) "fps : —"
        else "fps : ${(round(value * 10.0) / 10.0)} fps"
    }

    private fun refreshActualFpsLabel() {
        actualFpsLabel.text = actualFpsText()
    }

    private fun resetActualFps() {
        actualFpsSamples.clear()
        actualFpsStarted = false
        lastActualFpsUpdate = 0.0
        actualFpsValue = null
        refreshActualFpsLabel()
    }

    /** Enables or hides the measured fps indicator (checkbox of the Settings tab). */
    fun setActualFpsVisible(enabled: Boolean) {
        if (actualFpsVisible == enabled) return
        actualFpsVisible = enabled
        actualFpsControl.hidden = !enabled
        if (enabled) updateActualFps(force = true)
    }

    private fun recordActualStep() {
        val now = Date.now().toDouble()
        actualFpsSamples.addLast(now)
        actualFpsStarted = true
        while (actualFpsSamples.size > 2048) actualFpsSamples.removeFirst()
        updateActualFps()
    }

    private fun updateActualFps(force: Boolean = false) {
        if (!actualFpsVisible || !running) return
        val now = Date.now().toDouble()
        if (!force && lastActualFpsUpdate != 0.0 && now - lastActualFpsUpdate < 250.0) return
        lastActualFpsUpdate = now
        while (actualFpsSamples.isNotEmpty() && now - actualFpsSamples.first() > 1200.0) {
            actualFpsSamples.removeFirst()
        }
        actualFpsValue = when {
            actualFpsSamples.size >= 2 -> {
                val span = actualFpsSamples.last() - actualFpsSamples.first()
                if (span > 0.0) (actualFpsSamples.size - 1) * 1000.0 / span else 0.0
            }
            actualFpsSamples.isEmpty() && actualFpsStarted -> 0.0
            else -> null
        }
        refreshActualFpsLabel()
    }

    val resetOrbitButton = iconButton(Icon("compress-arrows-alt"), rounded = true) {
        simulationViewController.resetCamera()
    }

    /** Loupe - : réduit la fenêtre de la grille (les cases affichées restent les mêmes). */
    val reduceGridWindowButton = iconButton(Icon("search-minus"), rounded = true) {
        simulationViewController.shrinkGridWindow()
    }

    /** Loupe + : agrandit la fenêtre de la grille jusqu'à sa taille maximale. */
    val enlargeGridWindowButton = iconButton(Icon("search-plus"), rounded = true) {
        simulationViewController.enlargeGridWindow()
    }

    val fullscreenButton = iconButton(Icon("expand-arrows-alt"), rounded = true) {
        val fullscreen = toggleElementToFullScreen(container.root)
        if (fullscreen) {
            simulationViewController.resizeToFullscreen()
        } else {
            // uses a timer to wait for the canvas to be connected to it's parent
            window.setTimeout( { simulationViewController.resize() }, 1000)
        }
    }

    val simulationViewController = SimulatorViewController(
        currentSimulator, page, readOnly,
        onPointerMove = ::pickValuesAt,
        onUpdate = { ended, new, _ -> updatedSimulatorFromView(ended, new) }
    )

    /**
     * The journal of the simulation, under the drawing and edition bars.
     *
     * It replaces the notices that used to float over the grid: a capture written or downloaded,
     * a pause asked by a modifier, a working folder whose permission must be renewed, a failed
     * write and the messages of the gallery now leave a line here instead of a banner. The panel
     * follows the [currentSimulator] (the journal lives in the core) and repaints itself when
     * its revision changes.
     */
    val journalPanel = JournalPanel(page) { currentSimulator }

    /**
     * The run bar above the grid: Rewind, Run, Step, Stop, the speed and the step counter. A
     * property so that the tour of the first connection can frame the bar itself.
     */
    // --------------------------------------------------------------- render mode

    private val renderSwitch = Switch(
        page.i18n("Render"), rounded = true, outlined = true
    ) { _, checked ->
        simulationViewController.renderMode = checked
        renderPaletteSelect.disabled = !checked
    }

    private val renderPaletteSelect = Select(
        options = FieldPalette.entries.map { Option(it.label) },
        rounded = true,
        selectedIndex = FieldPalette.entries.indexOf(FieldPalette.VIRIDIS)
    ) { _: Event, value: List<Option> ->
        val chosen = value.firstOrNull()?.value
        FieldPalette.entries.firstOrNull { it.label == chosen }?.let {
            simulationViewController.renderPalette = it
        }
    }.apply {
        root.style.width = "130px"
        root.style.fontSize = "0.85rem"
        root.title = page.i18n("Field colour palette")
        disabled = true
    }

    /** Normalized field rendering and its palette, inside the Rendering mode row. */
    val renderField = BField(
        renderSwitch, Control(renderPaletteSelect), grouped = true
    ).apply {
        root.style.setProperty("display", "flex")
        root.style.setProperty("align-items", "center")
        root.style.setProperty("gap", "0.4rem")
        root.style.marginLeft = "0"
        root.style.marginBottom = "0"
        root.title = page.i18n("Field colour palette")
    }

    /** Overlay the agents on top of the normalized fields in Render mode. */
    private val displayAgentsSwitch = Switch(
        page.i18n("Display agents"), rounded = true, outlined = true
    ) { _, checked ->
        simulationViewController.renderAgents = checked
    }

    private val displayAgentsField = BField(displayAgentsSwitch).apply {
        root.style.marginLeft = "0"
        root.style.marginBottom = "0"
        (root.querySelector("label") as? org.w3c.dom.HTMLElement)?.style?.setProperty("white-space", "nowrap")
    }

    /** Affiche ou masque les traits de la grille, sans relancer la simulation. */
    private val showGridSwitch = Switch(
        page.i18n("Grid"), checked = currentSimulator.displaySettings.showGrid,
        rounded = true, outlined = true
    ) { _, checked -> updateDisplaySettings { it.copy(showGrid = checked) } }

    private val gridField = BField(showGridSwitch).apply {
        root.style.marginLeft = "0"
        root.style.marginBottom = "0"
        (root.querySelector("label") as? org.w3c.dom.HTMLElement)?.style?.setProperty("white-space", "nowrap")
    }

    /** Saturation minimale de l'encodage des propriétés (0 à 0,9), comme dans les Paramètres. */
    private val renderSaturationSlider = Slider(
        saturationText(currentSimulator.displaySettings.saturationMin), "0", "0.9", "0.05",
        color = ElementColor.Info, circle = true
    ) { _, value ->
        value.toDoubleOrNull()?.let { chosen -> updateDisplaySettings { it.copy(saturationMin = chosen) } }
    }.apply { root.style.width = "85px" }

    private val renderSaturationField = BField(
        Control(Value(page.i18n("Saturation min"))), Control(renderSaturationSlider), grouped = true
    ).apply {
        root.style.setProperty("display", "flex")
        root.style.setProperty("align-items", "center")
        root.style.setProperty("gap", "0.4rem")
        (root.querySelector(".label") as? org.w3c.dom.HTMLElement)?.style?.setProperty("margin-bottom", "0")
        root.style.marginLeft = "0"
        root.style.marginBottom = "0"
        root.title = page.i18n("Minimum saturation for fields")
    }

    /** Vrai dès qu'un type d'agent déclare une propriété de type chaîne. */
    val hasTextProperty: Boolean
        get() = context.entities.any { entity -> entity.properties.any { it.type == PropertyType.STRING } }

    /** Propriétés déclarées par au moins un type d'agent, pour l'encodage d'affichage. */
    private fun displayProperties(): List<String> =
        context.entities.flatMap { entity -> entity.properties.map { it.name } }.distinct().sorted()

    /** Type déclaré de [property], null si aucun type d'agent ne la déclare. */
    private fun displayPropertyType(property: String?): PropertyType? {
        if (property == null) return null
        return context.entities.firstNotNullOfOrNull { entity ->
            entity.properties.firstOrNull { it.name == property }?.type
        }
    }

    private fun chooseDisplayProperty(property: String?) {
        simulationViewController.displayProperty = property
        displayPropertyDropdown.text = property ?: page.i18n("None")
        // la case « Display others » n'a de sens qu'avec une propriété encodée
        displayOthersField.hidden = property == null
        // une propriété de texte demande un encodage : la saturation n'encode qu'un nombre
        val textual = displayPropertyType(property) == PropertyType.STRING
        encodingControl.hidden = !textual
        if (textual) chooseDisplayEncoding(NumericEncoding.Length)
    }

    /**
     * Applies the display defaults carried by [settings] (model opening, new simulation, or a
     * change of those settings). A missing property — typically from the previous model — is
     * dropped: the dropdown falls back to None instead of keeping a stale property name.
     */
    private fun applyDisplayDefaults(settings: SimulationSettings) {
        val property = settings.displayProperty?.takeIf { it in displayProperties() }
        chooseDisplayProperty(property)
        val others = property != null && settings.displayOthers
        displayOthersSwitch.checked = others
        simulationViewController.displayOthers = others
        val palette = FieldPalette.fromLabel(settings.renderPalette)
        simulationViewController.renderPalette = palette
        simulationViewController.renderMode = settings.renderMode
        renderSwitch.checked = settings.renderMode
        renderPaletteSelect.selectedIndex = FieldPalette.entries.indexOf(palette)
        renderPaletteSelect.disabled = !settings.renderMode
        simulationViewController.renderAgents = settings.renderAgents
        displayAgentsSwitch.checked = settings.renderAgents
        showGridSwitch.checked = settings.showGrid
        renderSaturationSlider.value = saturationText(settings.saturationMin)
        simulationViewController.render()
    }

    /** Valeur de saturation affichée par le curseur (deux décimales au plus). */
    private fun saturationText(value: Double): String = ((value * 100).toInt() / 100.0).toString()

    /** Met à jour un réglage d'affichage sans reconstruire le simulateur (pas courant conservé). */
    private fun updateDisplaySettings(transform: (SimulationSettings) -> SimulationSettings) {
        val old = data
        val newSettings = transform(old.settings)
        if (newSettings == old.settings) return
        val next = old.updateSettings(newSettings)
        currentSimulator.displaySettings = next.settings
        data = next
        simulationViewController.render()
        onUpdate(old, next, this)
    }

    /** Reflète les réglages grille/saturation du simulateur dans la fenêtre Rendering. */
    private fun syncRenderEnvironmentControls() {
        showGridSwitch.checked = currentSimulator.displaySettings.showGrid
        renderSaturationSlider.value = saturationText(currentSimulator.displaySettings.saturationMin)
    }

    /** Re-reads the view state after a display meta-action and updates the bar controls. */
    private fun syncDisplayControls() {
        val property = simulationViewController.displayProperty?.takeIf { it in displayProperties() }
        displayPropertyDropdown.text = property ?: page.i18n("None")
        displayOthersField.hidden = property == null
        encodingControl.hidden = displayPropertyType(property) != PropertyType.STRING

        displayedMaskDropdown.text = when {
            simulationViewController.displayAllMeasureMasks -> page.i18n("All")
            simulationViewController.displayedMeasure != null ->
                simulationViewController.displayedMeasure!!.label
            else -> page.i18n("None")
        }
        displayedGeometryDropdown.text = when {
            simulationViewController.displayAllGeometries -> page.i18n("All")
            simulationViewController.displayedGeometry != null ->
                simulationViewController.displayedGeometry!!.label
            else -> page.i18n("None")
        }

        renderSwitch.checked = simulationViewController.renderMode
        renderPaletteSelect.selectedIndex = FieldPalette.entries.indexOf(simulationViewController.renderPalette)
        renderPaletteSelect.disabled = !simulationViewController.renderMode
        displayAgentsSwitch.checked = simulationViewController.renderAgents
    }

    /** Libellé de l'encodage courant : c'est le texte affiché dans la liste. */
    private fun encodingLabel(encoding: NumericEncoding): String = page.i18n(
        when (encoding) {
            NumericEncoding.Length -> "Text length"
            NumericEncoding.Prefix -> "Leading number"
            NumericEncoding.Hash -> "Hash, 0 to 1"
            NumericEncoding.Whole -> "Whole text, as an integer"
            NumericEncoding.Parse -> "Whole text (a number)"
        }
    )

    /** Encodages offerts dans l'interface : les quatre qui marchent sur n'importe quel texte. */
    private val displayEncodings = listOf(
        NumericEncoding.Length, NumericEncoding.Prefix, NumericEncoding.Hash, NumericEncoding.Whole
    )

    private fun chooseDisplayEncoding(encoding: NumericEncoding) {
        simulationViewController.displayEncoding = encoding
        displayEncodingController.text = encodingLabel(encoding)
    }

    /**
     * Encodage d'une propriété de texte, à côté de la liste des propriétés : il n'apparaît que
     * si la propriété choisie est de type chaîne, et vaut par défaut la longueur du texte.
     */
    val displayEncodingController: Dropdown = Dropdown(
        text = page.i18n("Text length"), icon = Icon("font"), rounded = true
    ) {
        displayEncodingController.items = displayEncodings.map { encoding ->
            DropdownSimpleItem(encodingLabel(encoding), Icon("font")) { chooseDisplayEncoding(encoding) }
        }
    }

    /** Conteneur de la seconde liste : masqué tant que la propriété n'est pas un texte. */
    val encodingControl: Control = Control(displayEncodingController).apply { hidden = true }

    val displayPropertyDropdown: Dropdown = Dropdown(
        text = page.i18n("None"), icon = Icon("palette"), rounded = true
    ) {
        // la liste est reconstruite à chaque ouverture : le modèle a pu changer
        this@SimulationRunController.displayPropertyDropdown.items = listOf(
            DropdownSimpleItem(page.i18n("None"), Icon("times-circle")) { chooseDisplayProperty(null) }
        ) + displayProperties().map { name ->
            DropdownSimpleItem(name, Icon("tag")) { chooseDisplayProperty(name) }
        }
    }

    val displayOthersSwitch = Switch(
        page.i18n("Display others"), rounded = true, outlined = true
    ) { _, checked -> simulationViewController.displayOthers = checked }

    val displayOthersField = BField(displayOthersSwitch).apply {
        hidden = true
        root.style.marginLeft = "0"
        root.style.marginBottom = "0"
        // sépare l'interrupteur du libellé « Mesure » qui suit : sans cet espace, les deux
        // textes se lisaient « Afficher les autres Mesure » dans la barre Caractéristiques
        root.style.marginRight = "0.65rem"
    }

    /**
     * Encodage d'affichage, dans un cadre gris : le libellé et sa liste forment un réglage, et
     * le cadre le dit. Le libellé est centré verticalement sur la liste (il était collé en haut
     * du champ, donc visiblement décalé vers le haut).
     */
    val saturationField = BField(
        Control(Value(page.i18n("Property"))), Control(displayPropertyDropdown), encodingControl,
        grouped = true
    ).apply {
        // styles en ligne : les règles de .field.is-grouped de Bulma passent au-dessus des
        // classes utilitaires, et le libellé restait collé en haut de la liste
        root.style.setProperty("display", "flex")
        root.style.setProperty("align-items", "center")
        root.style.setProperty("gap", "0.4rem")
        (root.querySelector(".label") as? org.w3c.dom.HTMLElement)?.style?.setProperty("margin-bottom", "0")
        root.style.marginLeft = "0"
        root.style.marginBottom = "0"
    }

    /** Le masque d'une mesure superposé à la grille, ou null. */
    private fun chooseDisplayedMeasure(measure: Measure?) {
        simulationViewController.displayedMeasure = measure
        simulationViewController.displayAllMeasureMasks = false
        displayedMaskDropdown.text = measure?.label ?: page.i18n("None")
    }

    /** Les masques de toutes les mesures superposés à la grille, en même temps. */
    private fun chooseAllMeasureMasks() {
        simulationViewController.displayedMeasure = null
        simulationViewController.displayAllMeasureMasks = true
        displayedMaskDropdown.text = page.i18n("All")
    }

    /** Liste des mesures dont on peut superposer le masque courant (MESURES.md §20). */
    val displayedMaskDropdown: Dropdown = Dropdown(
        text = page.i18n("None"), icon = Icon("crosshairs"), rounded = true
    ) {
        // la liste est reconstruite à chaque ouverture : les mesures ont pu changer
        this@SimulationRunController.displayedMaskDropdown.items = listOf(
            DropdownSimpleItem(page.i18n("None"), Icon("times-circle")) { chooseDisplayedMeasure(null) }
        ) + (if (context.measures.isEmpty()) emptyList() else listOf(
            DropdownSimpleItem(page.i18n("All"), Icon("layer-group")) { chooseAllMeasureMasks() }
        )) + context.measures.map { measure ->
            DropdownSimpleItem(measure.label, Icon("crosshairs")) { chooseDisplayedMeasure(measure) }
        }
    }

    val maskField = BField(
        Control(Value(page.i18n("Measure"))), Control(displayedMaskDropdown), grouped = true
    ).apply {
        root.style.setProperty("display", "flex")
        root.style.setProperty("align-items", "center")
        root.style.setProperty("gap", "0.4rem")
        (root.querySelector(".label") as? org.w3c.dom.HTMLElement)?.style?.setProperty("margin-bottom", "0")
        root.style.marginLeft = "0"
        root.style.marginBottom = "0"
    }

    /** La géométrie dont les cases-frontières sont superposées, ou null. */
    private fun chooseDisplayedGeometry(geometry: Geometry?) {
        simulationViewController.displayedGeometry = geometry
        simulationViewController.displayAllGeometries = false
        displayedGeometryDropdown.text = geometry?.label ?: page.i18n("None")
    }

    /** Les cases-frontières de toutes les géométries superposées, en même temps. */
    private fun chooseAllGeometries() {
        simulationViewController.displayedGeometry = null
        simulationViewController.displayAllGeometries = true
        displayedGeometryDropdown.text = page.i18n("All")
    }

    val displayedGeometryDropdown: Dropdown = Dropdown(
        text = page.i18n("None"), icon = Icon("vector-square"), rounded = true
    ) {
        this@SimulationRunController.displayedGeometryDropdown.items = listOf(
            DropdownSimpleItem(page.i18n("None"), Icon("times-circle")) { chooseDisplayedGeometry(null) }
        ) + (if (context.geometries.isEmpty()) emptyList() else listOf(
            DropdownSimpleItem(page.i18n("All"), Icon("layer-group")) { chooseAllGeometries() }
        )) + context.geometries.map { geometry ->
            DropdownSimpleItem(geometry.label, Icon("vector-square")) { chooseDisplayedGeometry(geometry) }
        }
    }

    val geometryField = BField(
        Control(Value(page.i18n("Geometry"))), Control(displayedGeometryDropdown), grouped = true
    ).apply {
        root.style.setProperty("display", "flex")
        root.style.setProperty("align-items", "center")
        root.style.setProperty("gap", "0.4rem")
        (root.querySelector(".label") as? org.w3c.dom.HTMLElement)?.style?.setProperty("margin-bottom", "0")
        root.style.marginLeft = "0"
        root.style.marginBottom = "0"
    }

    // ---------------------------------------------------------- simulation bar modes

    private enum class SimulationBarMode { FEATURES, RENDERING, DRAWING, EDITING }

    private var simulationBarMode = SimulationBarMode.FEATURES

    /** The compact windows share the same single-line layout and border. */
    private fun styleModeRow(row: Div) {
        row.root.classList.add("centy-mode-row")
        row.root.style.setProperty("display", "flex")
        row.root.style.setProperty("align-items", "center")
        row.root.style.setProperty("gap", "0.3rem")
        row.root.style.setProperty("flex", "1 1 0")
        row.root.style.setProperty("min-width", "0")
        row.root.style.setProperty("flex-wrap", "nowrap")
        row.root.style.setProperty("overflow-x", "auto")
        row.root.style.setProperty("padding", "0.1rem 0.35rem")
        row.root.style.setProperty("border", "1px solid #d0d0d0")
        row.root.style.setProperty("border-radius", "4px")
        row.root.style.setProperty("background-color", "#fafafa")
    }

    private val executionRow: Div = Div(
        BField(
            Control(rewindButton), Control(runButton), Control(stepButton), Control(stopButton),
            Control(parallelButton), addons = true
        ).apply {
            root.style.marginBottom = "0"
        },
        Control(stepLabel).apply { root.style.marginLeft = "0.35rem" },
        BField(Control(fpsSlider), Control(fpsLabel), actualFpsControl, grouped = true).apply {
            root.style.marginLeft = "0.6rem"
            root.style.marginBottom = "0"
        },
        BField(
            Control(reduceGridWindowButton), Control(enlargeGridWindowButton),
            Control(resetOrbitButton), Control(fullscreenButton), grouped = true
        ).apply {
            root.style.marginLeft = "auto"
            root.style.marginBottom = "0"
        }
    ).apply {
        styleModeRow(this)
        root.classList.add("centy-execution-row")
        root.style.marginBottom = "0.5rem"
    }

    private val featuresRow: Div = Div(
        saturationField, displayOthersField, maskField, geometryField
    ).apply { styleModeRow(this) }

    private val renderingRow: Div = Div(
        renderField,
        displayAgentsField,
        gridField,
        renderSaturationField
    ).apply {
        styleModeRow(this)
        root.classList.add("centy-render-row")
    }

    /** Message affiché à la place des barres masquées quand le modèle vient d'une session NISMA liée. */
    private fun lockedModeMessage(): Label = Label(
        page.i18n("Linked NISMA session: drawing and editing are disabled. To edit, use \"Edit in NetBioDyn\" in the banner above.")
    ).apply {
        root.classList.add("is-size-7", "centy-mode-locked")
        root.style.setProperty("display", "block")
        root.style.setProperty("flex", "1 1 auto")
        root.style.setProperty("white-space", "normal")
        root.style.setProperty("color", "#7a4b00")
        root.style.setProperty("background-color", "#fff8e1")
        root.style.setProperty("border-radius", "3px")
        root.style.setProperty("padding", "0.15rem 0.4rem")
        hidden = true
    }

    private val drawingLockedMessage = lockedModeMessage()
    private val editingLockedMessage = lockedModeMessage()

    /** En mode Dessin et Édition, remplace les barres désactivées par l'explication du déverrouillage. */
    private fun updateLockedModeMessages() {
        drawingLockedMessage.hidden = !readOnly
        editingLockedMessage.hidden = !readOnly
    }

    private val drawingRow: Div = Div(simulationViewController.toolbar, drawingLockedMessage).apply { styleModeRow(this) }
    private val editingRow: Div = Div(simulationViewController.editToolbar, editingLockedMessage).apply { styleModeRow(this) }

    /** The mode list under the Simulation title; magenta to stand out from the bar. */
    private val simulationModeSelect = Select(
        options = listOf(
            Option(page.i18n("Features")),
            Option(page.i18n("Rendering")),
            Option(page.i18n("Drawing")),
            Option(page.i18n("Editing"))
        ),
        rounded = true,
        selectedIndex = 0
    ) { _: Event, value: List<Option> ->
        val chosen = value.firstOrNull()?.value
        simulationBarMode = when (chosen) {
            page.i18n("Rendering") -> SimulationBarMode.RENDERING
            page.i18n("Drawing") -> SimulationBarMode.DRAWING
            page.i18n("Editing") -> SimulationBarMode.EDITING
            else -> SimulationBarMode.FEATURES
        }
        applySimulationBarMode()
    }.apply {
        root.classList.add("centy-mode-select")
        root.title = page.i18n("Simulation bar mode")
        root.style.width = "155px"
        root.style.fontSize = "0.85rem"
        root.style.flex = "0 0 auto"
        root.style.border = "none"
        root.style.borderRadius = "4px"
        root.style.backgroundColor = "#fff0f7"
        val select = root.querySelector("select") as? org.w3c.dom.HTMLSelectElement
        select?.style?.color = "#d24193"
        select?.style?.fontWeight = "700"
        select?.style?.backgroundColor = "#fff0f7"
        select?.style?.cursor = "pointer"
    }

    private val modeSelectControl = Control(simulationModeSelect).apply {
        root.style.flex = "0 0 auto"
    }

    /** Single-line bar: mode list at left, the active mode's one-row window to its right. */
    private val simulationControlsBar: Div = Div(
        modeSelectControl, featuresRow, renderingRow, drawingRow, editingRow
    ).apply {
        root.style.setProperty("display", "flex")
        root.style.setProperty("align-items", "center")
        root.style.setProperty("gap", "0.5rem")
        root.style.setProperty("width", "100%")
        root.style.setProperty("min-width", "0")
        root.style.setProperty("margin-bottom", "0")
        root.style.setProperty("flex-wrap", "nowrap")
    }

    /** Pink frame around the mode list and the active controls window. */
    private val simulationControlsFrame: Div = Div(simulationControlsBar).apply {
        root.classList.add("centy-mode-frame")
        root.style.setProperty("border", "2px solid #d24193")
        root.style.setProperty("border-radius", "6px")
        root.style.setProperty("padding", "0.25rem 0.35rem")
        root.style.setProperty("background-color", "#fff7fb")
        root.style.setProperty("width", "100%")
        root.style.setProperty("box-sizing", "border-box")
        root.style.setProperty("margin-bottom", "0.65rem")
    }

    /** Compatibility for the first-connection tour, which frames the permanent run line. */
    val runBar: Div get() = executionRow

    private fun applySimulationBarMode() {
        featuresRow.root.style.display = if (simulationBarMode == SimulationBarMode.FEATURES) "flex" else "none"
        renderingRow.root.style.display = if (simulationBarMode == SimulationBarMode.RENDERING) "flex" else "none"
        drawingRow.root.style.display = if (simulationBarMode == SimulationBarMode.DRAWING) "flex" else "none"
        editingRow.root.style.display = if (simulationBarMode == SimulationBarMode.EDITING) "flex" else "none"
    }

    private fun setSimulationBarMode(mode: SimulationBarMode) {
        simulationBarMode = mode
        val select = simulationModeSelect.root.querySelector("select") as? org.w3c.dom.HTMLSelectElement
        select?.selectedIndex = when (mode) {
            SimulationBarMode.FEATURES -> 0
            SimulationBarMode.RENDERING -> 1
            SimulationBarMode.DRAWING -> 2
            SimulationBarMode.EDITING -> 3
        }
        applySimulationBarMode()
    }

    /** Switches the simulation bar to the drawing controls (used by the tutorials). */
    fun showDrawingMode() = setSimulationBarMode(SimulationBarMode.DRAWING)

    /** Switches the simulation bar to the two editing rows (used by the tutorials). */
    fun showEditingMode() = setSimulationBarMode(SimulationBarMode.EDITING)

    /**
     * A dropdown menu is absolutely positioned below its button. The mode rows scroll
     * horizontally (overflow-x: auto), which also clips vertically; while a dropdown is open the
     * row lets its menu overflow so it can overlay the grid instead of disappearing under the
     * pink frame.
     */
    private fun syncOpenDropdownOverflow() {
        listOf(featuresRow, renderingRow, drawingRow, editingRow).forEach { row ->
            val open = row.root.querySelector(".dropdown.is-active") != null
            row.root.classList.toggle("centy-mode-row-dropdown-open", open)
        }
    }

    /**
     * Cadre **vert** autour de la simulation seule : la barre de lecture, la barre d'affichage et
     * la grille. Il s'arrête sous la grille — le cadre rouge de l'édition et le journal restent
     * dehors, ce ne sont pas la simulation.
     */
    private val simulationFrameTitle = Label(page.i18n("Simulation")).apply {
        root.classList.add("is-size-7")
        root.style.setProperty("color", "#2f9e44")
        root.style.setProperty("text-transform", "uppercase")
        root.style.setProperty("letter-spacing", "0.04em")
        root.style.setProperty("margin-bottom", "0.5rem")
    }

    val simulationFrame = Div(
        simulationFrameTitle, executionRow, simulationControlsFrame, simulationViewController.gridView
    ).apply {
        root.style.setProperty("border", "2px solid #2f9e44")
        root.style.setProperty("border-radius", "6px")
        root.style.setProperty("padding", "0.35rem 0.5rem 0.5rem")
        root.style.setProperty("width", "100%")
    }

    // la grille, puis le cadre rouge de l'édition, puis le journal
    val simulationView = Column(
        simulationFrame,
        journalPanel.container,
        size = ColumnSize.Full
    )

    override val container = simulationView

    /** This observable is here to compute the correct size for canvas */
    private val sizeObservable = MutationObserver { _, o ->
        resize()
        o.disconnect()
    }

    init {
        sizeObservable.observe(
            container.root,
            MutationObserverInit(childList = true, subtree = true, attributes = true)
        )
        window.setTimeout({ animationCallback(0.0) }, 250)
        // infobulles de la barre de lecture (affichées après deux secondes de survol)
        rewindButton.withTooltip(page.i18n("Rewind: back to the starting state"))
        runButton.withTooltip(page.i18n("Run the simulation"))
        stepButton.withTooltip(page.i18n("One step forward"))
        stopButton.withTooltip(page.i18n("Pause the simulation"))
        resetOrbitButton.withTooltip(page.i18n("Reset the view (camera and zoom)"))
        reduceGridWindowButton.withTooltip(page.i18n("Reduce the grid window (right click: dezoom)"))
        enlargeGridWindowButton.withTooltip(page.i18n("Enlarge the grid window (right click: dezoom)"))
        fullscreenButton.withTooltip(page.i18n("Full screen: give the grid the whole window"))
        // un clic droit sur l'une des deux loupes dézoome la fenêtre de grille
        listOf(reduceGridWindowButton, enlargeGridWindowButton).forEach { button ->
            button.root.addEventListener("contextmenu", { event ->
                event.preventDefault()
                simulationViewController.shrinkGridWindow()
            })
        }
        fpsLabel.withTooltip(page.i18n("Number of simulation steps per second"))
        actualFpsLabel.withTooltip(page.i18n("Measured simulation steps per second over the last second"))
        renderSwitch.withTooltip(page.i18n("Normalized field rendering using the selected palette"))
        displayAgentsSwitch.withTooltip(page.i18n("Show agents over the rendered fields"))
        showGridSwitch.withTooltip(page.i18n("Show or hide the grid lines"))
        displayPropertyDropdown.root.title = page.i18n("Property to display by colour")
        displayedMaskDropdown.root.title = page.i18n("Measure overlaid on the grid")
        displayedGeometryDropdown.root.title = page.i18n("Geometry boundary overlaid on the grid")
        displayEncodingController.root.title = page.i18n("Text encoding for display")
        stepLabel.withTooltip(page.i18n("Current iteration"))
        updateParallelLook()
        updateLockedModeMessages()
        applySimulationBarMode()
        val dropdownOverflowObserver = MutationObserver { _, _ -> syncOpenDropdownOverflow() }
        dropdownOverflowObserver.observe(
            container.root,
            MutationObserverInit(attributes = true, attributeFilter = arrayOf("class"), subtree = true)
        )
        syncOpenDropdownOverflow()
        simulationViewController.onDisplayChanged = { syncDisplayControls() }
        applyDisplayDefaults(data.settings)
    }

    fun setFpsColor(slowed: Boolean) {
        val color = when {
            fps >= 200.0 -> ElementColor.Success
            slowed -> ElementColor.Warning
            else -> ElementColor.Info
        }
        fpsLabel.color = color
        fpsSlider.color = color
    }

    fun run() {
        running = true
    }

    fun animationCallback(timestamp: Double) {
        if (running) {
            // a timed pause (Pause(t)) keeps the loop alive without executing any step: the
            // deadline is polled on every frame and the loop lifts the pause by itself (see
            // SimulationLoop.resumeIfDue), which is why the frames must keep coming
            if (loop.isTimedPaused) {
                if (loop.resumeIfDue()) {
                    // the run starts again by itself: the step counter restarts its cadence
                    lastStepTimestamp = 0.0
                }
            }
            if (loop.canStep) {
                val time = 1000 / fps
                val delta = timestamp - lastStepTimestamp

                lastFpsColorRefresh += 1
                if (lastFpsColorRefresh > fps) {
                    setFpsColor(delta > time && lastRequestSkipped)
                }

                val refresh = fps >= 200 || lastStepTimestamp == 0.0 || delta >= time ||
                    // the steps asked by RunOneStep/RunNStep run without waiting for the fps limit
                    loop.remainingSteps > 0

                if (refresh) {
                    lastStepTimestamp = timestamp
                    executeStep(timestamp)
                }

                lastRequestSkipped = refresh
            }
        }

        // measured fps: also runs when the loop is timed-paused, so the indicator drops to 0
        if (running) updateActualFps()

        // the journal also changes outside a step (a capture written, a gallery message): one
        // integer comparison per frame repaints it only when something was added
        journalPanel.refresh()

        if (!disposed) window.requestAnimationFrame(this::animationCallback)
    }

    fun step() {
        if (!running) {
            executeStep(forceRender = true)
            refreshButtons()
        }
    }

    fun stop() {
        // creates thumbnail with last stop click for better thumbnails.
        running = false
    }

    /** Copies the run time activation of each behaviour into its On/Off radio. */
    private fun syncActivationRadios(simulator: Simulator) {
        val inputs = document.querySelectorAll("input[data-behaviour-id]")
        for (index in 0 until inputs.length) {
            val input = inputs.item(index) as? HTMLInputElement ?: continue
            val id = input.getAttribute("data-behaviour-id")?.toIntOrNull() ?: continue
            input.checked = simulator.isRuntimeEnabled(id)
        }
        val measures = document.querySelectorAll("input[data-measure-id]")
        for (index in 0 until measures.length) {
            val input = measures.item(index) as? HTMLInputElement ?: continue
            val id = input.getAttribute("data-measure-id")?.toIntOrNull() ?: continue
            input.checked = simulator.isMeasureActive(id)
        }
        val geometries = document.querySelectorAll("input[data-geometry-id]")
        for (index in 0 until geometries.length) {
            val input = geometries.item(index) as? HTMLInputElement ?: continue
            val id = input.getAttribute("data-geometry-id")?.toIntOrNull() ?: continue
            input.checked = simulator.isGeometryActive(id)
        }
        val exports = document.querySelectorAll("input[data-export-id]")
        for (index in 0 until exports.length) {
            val input = exports.item(index) as? HTMLInputElement ?: continue
            val id = input.getAttribute("data-export-id")?.toIntOrNull() ?: continue
            input.checked = simulator.isExportActive(id)
        }
        val modifiers = document.querySelectorAll("input[data-modifier-id]")
        for (index in 0 until modifiers.length) {
            val input = modifiers.item(index) as? HTMLInputElement ?: continue
            val id = input.getAttribute("data-modifier-id")?.toIntOrNull() ?: continue
            input.checked = simulator.isModifierUsed(id)
        }
    }

    fun reset() {
        if (!running) {
            loop.stop()
            resetActualFps()
            currentSimulator.reset()
            // a rewind restores the activation state of the beginning of the run
            syncActivationRadios(currentSimulator)
            refresh()
            onReset(currentSimulator)
            stepLabel.text = "${currentSimulator.step}"
        }
    }

    /**
     * Applies the control requests emitted by the meta-actions during the step that has just
     * run: Pause, Pause(t), RunOneStep, RunNStep, Rewind, Restart. They drive the loop, never
     * the grid.
     */
    private fun applyControlRequests() {
        val update = loop.afterStep()
        // a modifier can pause the run: the journal says who did it and for how long. Nothing is
        // removed when the run starts again: the journal is the history of the session, not a
        // banner that has to disappear.
        if (simulator.consumeModifierPauseRequest() > 0) {
            logModifierPause(update.pauseSeconds ?: 0.0)
        }
        if (update.rewound) {
            // the simulation is back to its initial state: the radios follow the restored state
            syncActivationRadios(currentSimulator)
            refresh()
            onReset(currentSimulator)
            stepLabel.text = "${currentSimulator.step}"
        }
        if (running != update.running) running = update.running
    }

    /**
     * Adds the WARNING line that says the run was paused by a simulation modifier.
     *
     * [seconds] is the duration of a timed pause (`Pause(t)`), 0 for the indefinite `Pause()`:
     * the message then says how long the run stays frozen, and that it starts again by itself.
     */
    private fun logModifierPause(seconds: Double = 0.0) {
        val text = if (seconds > 0.0) {
            page.i18n(
                "The model paused the simulation for %0 s (modifier). The run resumes by itself at the end of the pause.",
                formatPauseSeconds(seconds)
            )
        } else {
            page.i18n("The model paused the simulation (modifier). Resume it with the Run button or step by step.")
        }
        journalPanel.append(JournalLevel.WARNING, text)
    }

    /**
     * Appends a line to the journal of the run: the page routes here the messages of the gallery
     * and of the import, which used to be floating notices.
     */
    fun appendJournal(level: JournalLevel, message: String) = journalPanel.append(level, message)

    private fun executeStep(timestamp: Double = 0.0, forceRender: Boolean = false) {
        val wasRunning = running
        val (applied, dead) = simulator.oneStep()
        // Set(B, id, ON|OFF) change the run time state: the radios must follow
        if (simulator.activationChanged) {
            simulator.clearActivationChanged()
            syncActivationRadios(simulator)
        }
        // a control meta-action stops, resumes or rewinds the loop at the end of the step
        applyControlRequests()
        // without fields, nothing can change if no behaviour was applied and nothing died
        // a modifier can change the state even when no behaviour was applied
        // un système d'équations peut modifier des propriétés d'agents (spins XY, amibes)
        // sans aucun comportement appliqué ni champ : il faut aussi repeindre la grille
        val equationSystem = simulator.model.equationSystems.any { it.enabled }
        val painted = applied.isNotEmpty() || dead.isNotEmpty() ||
            simulator.modifiersChanged || simulator.model.fields.isNotEmpty() || equationSystem
        val now = if (timestamp > 0.0) timestamp else Date.now()
        val shouldRender = painted && (
            forceRender || !running || !wasRunning || now - lastRenderTimestamp >= renderIntervalMs
            )
        simulationViewController.oneStep(applied, dead, render = shouldRender)
        if (shouldRender) {
            lastRenderTimestamp = now
        } else {
            // la grille est repeinte à la prochaine échéance ; l'infobulle peut suivre tout de suite
            simulationViewController.refreshTooltip()
        }
        // the image of the step is complete when it was rendered (oneStep ends with a render);
        // a Capture() asked by this step is taken now, before the next step erases it
        takeCaptures(painted, shouldRender)
        // WriteExport(id) writes the CSV of the export with the history collected up to this step
        takeExportWrites()
        stepLabel.text = "${currentSimulator.step}"
        onStep(simulator)
        if (running) recordActualStep()
    }

    /**
     * Takes the captures the step has just asked for (the `Capture()` meta-action).
     *
     * The core only counts the requests: the picture is encoded here, from the simulation canvas
     * as it stands at the end of the step, then written in the working folder when one is defined —
     * or downloaded. [reportCapture] says which of the two happened: a capture never falls back to
     * a download silently.
     *
     * [painted] is false when the step changed nothing that is drawn: the canvas already shows the
     * state of the step, since the grid is only repainted when it changes.
     */
    private fun takeCaptures(painted: Boolean, rendered: Boolean) {
        val count = simulator.consumeCaptureRequest()
        if (count <= 0) return
        if (!painted || !rendered) simulationViewController.render()
        val modelName = simulator.model.name
        // the name carries the step of the picture: the counter shown once the step is done
        val step = simulator.step
        repeat(count) {
            val settings = simulationViewController.recordingSettings
            val picture = simulationViewController.capture(settings)
            if (picture == null) {
                journalPanel.append(
                    JournalLevel.ERROR, page.i18n("The simulation view could not be captured.")
                )
            } else {
                WorkFolder.saveCapture(modelName, step, picture, settings) { result -> reportCapture(result) }
            }
        }
    }

    /** Tells the reader where the capture went, as a journal line: the folder, or a download. */
    private fun reportCapture(result: CaptureResult) {
        when (result.destination) {
            CaptureDestination.FOLDER -> journalPanel.append(
                JournalLevel.INFO, page.i18n("Capture saved in %0.", result.path ?: result.fileName)
            )
            CaptureDestination.DOWNLOAD -> journalPanel.append(
                fallbackLevel(result.fallback),
                page.i18n(captureFallbackMessage(result.fallback), result.fileName)
            )
        }
    }

    /**
     * Écrit le CSV de l'export [id] avec l'historique collecté jusqu'ici (bouton de l'item ou
     * `WriteExport(id)`). Le fichier va dans `exports/` du dossier de travail (écrasé s'il
     * existe) ou est téléchargé ; le journal dit toujours où il est allé.
     */
    fun writeExport(id: Int) {
        val export = currentSimulator.model.exports.firstOrNull { it.id == id } ?: return
        val csv = exportCsv(export, currentSimulator.exportHistory(export))
        val fileName = export.csvFileName
        WorkFolder.saveExport(fileName, csv) { result -> reportExport(result) }
    }

    private fun takeExportWrites() {
        val requests = simulator.consumeExportWriteRequests()
        for (id in requests) writeExport(id)
    }

    private fun reportExport(result: DataExportResult) {
        when (result.destination) {
            CaptureDestination.FOLDER -> journalPanel.append(
                JournalLevel.INFO, page.i18n("Export saved in %0.", result.path ?: result.fileName)
            )
            CaptureDestination.DOWNLOAD -> journalPanel.append(
                fallbackLevel(result.fallback),
                page.i18n(exportFallbackMessage(result.fallback), result.fileName)
            )
        }
    }

    private fun exportFallbackMessage(fallback: CaptureFallback): String = when (fallback) {
        CaptureFallback.UNSUPPORTED -> "Export downloaded: %0 (this browser has no access to a folder)."
        CaptureFallback.PERMISSION -> "Export downloaded: %0 (the permission of the working folder must be renewed)."
        CaptureFallback.WRITE_ERROR -> "Export downloaded: %0 (the working folder could not be written)."
        else -> "Export downloaded: %0 (no working folder)."
    }

    /** A download is a normal event without a folder, a warning when it replaces a refused folder. */
    private fun fallbackLevel(fallback: CaptureFallback): JournalLevel = when (fallback) {
        CaptureFallback.PERMISSION -> JournalLevel.WARNING
        CaptureFallback.WRITE_ERROR -> JournalLevel.ERROR
        else -> JournalLevel.INFO
    }

    /** Message of a downloaded capture: the reason is part of the sentence, never silent. */
    private fun captureFallbackMessage(fallback: CaptureFallback): String = when (fallback) {
        CaptureFallback.UNSUPPORTED -> "Capture downloaded: %0 (this browser has no access to a folder)."
        CaptureFallback.PERMISSION -> "Capture downloaded: %0 (the permission of the working folder must be renewed)."
        CaptureFallback.WRITE_ERROR -> "Capture downloaded: %0 (the working folder could not be written)."
        else -> "Capture downloaded: %0 (no working folder)."
    }


    private fun updatedSimulatorFromView(ended: Boolean, new: Simulator) {
        if (!ended) return
        var next = data
        // only update the initial simulation if it was modified at step 0
        if (currentSimulator.step == 0) {
            currentSimulator.resetCount()
            next = next.copy(agents = new.initialAgents.toList())
        }
        val fieldInitial = new.fieldInitialSnapshot()
        if (fieldInitial != next.fieldInitial) next = next.copy(fieldInitial = fieldInitial)
        if (next != data) data = next
    }

    fun refreshButtons() {
        rewindButton.disabled = running
        rewindButton.color = if (currentSimulator.step == 0) ElementColor.Primary else ElementColor.Danger
        runButton.loading = running
        runButton.disabled = running
        stepButton.disabled = running
        stopButton.disabled = !running
    }

    fun pickValuesAt(x: Int, y: Int) {
        // TODO
    }

    override fun refresh() {
        refreshButtons()
        simulationViewController.refresh()
        // a new project gets a new Simulator, hence a new (empty) journal: the panel follows it
        journalPanel.refresh(force = true)
    }

    fun resize() {
        simulationViewController.resize()
    }

    fun dispose() {
        disposed = true
        stop()
        simulationViewController.dispose()
    }
}
