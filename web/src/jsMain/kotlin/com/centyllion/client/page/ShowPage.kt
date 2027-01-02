package com.centyllion.client.page

import bulma.*
import bulma.Field
import kotlinx.browser.document
import bulma.extension.Switch
import com.centyllion.client.*
import com.centyllion.client.controller.model.ModelController
import com.centyllion.client.controller.utils.EditableStringController
import com.centyllion.client.controller.utils.UndoRedoSupport
import com.centyllion.client.tutorial.ActionsTutorial
import com.centyllion.client.tutorial.BacteriasTutorial
import com.centyllion.client.tutorial.DisplayTutorial
import com.centyllion.client.tutorial.DrawingFieldsTutorial
import com.centyllion.client.tutorial.EditSelectionTutorial
import com.centyllion.client.tutorial.GettingStartedTour
import com.centyllion.client.tutorial.MeasuresGeometriesTutorial
import com.centyllion.client.tutorial.MetaActionsTutorial
import com.centyllion.client.tutorial.OdeTutorial
import com.centyllion.client.tutorial.PdeTutorial
import com.centyllion.client.tutorial.PropertiesTutorial
import com.centyllion.client.tutorial.FieldFormulaTutorial
import com.centyllion.client.tutorial.FieldTutorial
import com.centyllion.client.tutorial.GameOfLifeTutorial
import com.centyllion.client.tutorial.StencilTutorial
import com.centyllion.client.tutorial.Tutorial
import com.centyllion.client.tutorial.TutorialLayer
import com.centyllion.client.capture.WorkFolderController
import com.centyllion.client.capture.WorkFolder
import com.centyllion.client.project.ProjectFolder
import com.centyllion.client.gallery.GalleryController
import com.centyllion.model.JournalLevel
import com.centyllion.model.diagnose
import com.centyllion.nisma.NismaConfig
import com.centyllion.nisma.NismaHandoff
import com.centyllion.nisma.NismaProtocol
import com.centyllion.model.ModelAndSimulation
import kotlinx.browser.window
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLAnchorElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.events.Event
import org.w3c.dom.url.URLSearchParams
import org.w3c.files.FileList
import org.w3c.files.FileReader
import org.w3c.files.get
import kotlin.js.Promise
import kotlin.properties.Delegates.observable
import bulma.Field as BField

/** Local storage key holding the file name used as the default for saves. */
private const val FILE_NAME_KEY = "saveFileName"

/** ShowPage is used to present and edit (if not read-only) a model and a simulation. */
/** Violet of the gallery button, deeper than the blue of the model buttons. */
private const val GALLERY_VIOLET = "#5b4bd6"

class ShowPage(override val appContext: AppContext) : BulmaPage {

    init {
        /**
         * Une liste de choix se referme dès qu'un de ses éléments est cliqué.
         *
         * Le clic sur un élément ne fermait pas la liste : elle restait ouverte devant la case
         * suivante, et il fallait cliquer ailleurs pour la refermer. Un seul écouteur sur le
         * document couvre les vingt-quatre listes de l'application, y compris celles des
         * contrôleurs qui ne fermaient pas la leur.
         */
        document.addEventListener("click", { event ->
            val target = event.target as? org.w3c.dom.Element
            val item = target?.closest(".dropdown-item")
            if (item != null) {
                val menu = item.closest(".dropdown")
                if (menu != null && menu.classList.contains("is-active")) {
                    (menu.querySelector(".dropdown-trigger") as? org.w3c.dom.HTMLElement)?.click()
                }
            }
        })
    }


    private var tutorialLayer: TutorialLayer<ShowPage>? = null

    /** Commit of the running bundle (`version.json`), shown in the About dialog: the only
     *  version that cannot drift from what is deployed. */
    private var versionSha: String = ""

    /** Build date and time of the running bundle (`version.json`), shown in the About dialog. */
    private var versionDate: String = ""

    /** Public repository of the project, shown in the About dialog. */
    private val repositoryUrl = "https://github.com/nglade-gh/centyllion-app-EH"

    /** Code name of this distribution, shown in the About dialog. */
    private val distributionName = "NetBioDyn Forever"

    private val authors = "Pascal Ballet, Jean-Charles Roger, Nicolas Glade"

    /** File name (with extension) proposed as the default for the next file save.
     *  Set by the latest file import or file save, and persisted so the same
     *  project keeps its file name across page reloads. */
    var currentFileName: String?
        get() = window.localStorage.getItem(FILE_NAME_KEY)
        set(value) {
            if (value == null) window.localStorage.removeItem(FILE_NAME_KEY)
            else window.localStorage.setItem(FILE_NAME_KEY, value)
        }

    /** File handle of the last saved file, used by the quick save. Restored
     *  from IndexedDB on start (same browser profile, even after a restart). */
    private var saveHandle: dynamic = null

    /** Dossier du projet courant (handle File System Access) : `.nbd2`, `.paul`, captures, exports. */
    private var projectHandle: dynamic = null

    /** Session liée à l'éditeur NISMA (config `nisma.json`, nonce, messages, jeton). */
    private val nismaSession = NismaSession()

    /** Empêche deux sondes simultanées du backend de signalement. */
    private var bugReportChecking: Boolean = false

    /** Aperçu verrouillé : modèle reçu de NISMA, éditable seulement après confirmation. */
    private var nismaLocked: Boolean = false

    var model: ModelAndSimulation by observable(ModelAndSimulation.empty) { _, old, new ->
        if (new != old) {
            // une édition graphique après un retour de NISMA périme la source .ni
            val previousSource = old.model.nismaSource
            if (!nismaLocked && previousSource != null &&
                new.model.nismaSource == previousSource && !new.model.nismaOutdated &&
                (new.model != old.model || new.simulation != old.simulation)
            ) {
                model = new.copy(model = new.model.copy(nismaOutdated = true))
                return@observable
            }
            // tout proxy d'agent non nul a son comportement explicite, même pour un modèle
            // construit par un tutoriel ou chargé par un chemin qui n'appelle pas migrated()
            val withProxies = new.model.withGeneratedBehaviours(appContext.locale)
            if (withProxies != new.model) {
                model = new.copy(model = withProxies)
                return@observable
            }
            undoRedo.update(old, new)
            modelController.data = new
            modelName.data = new.model.name
            modelDescription.data = new.model.description

            if (model.expert && mode != ExpertiseMode.Expert) mode = ExpertiseMode.Expert
            modeSelect.disabled = model.expert || nismaLocked

            refreshButtons()
            saveToStorage(model)
        }
    }

    /** Interface expertise level; only the UI access changes, never the model. */
    var mode: ExpertiseMode by observable(ExpertiseMode.Beginner) { _, old, new ->
        if (old != new) {
            modeSelect.selectedIndex = new.ordinal
            modelController.mode = new
            updateNismaVisibility()
        }
        modeSelect.disabled = model.expert || nismaLocked
    }

    private val undoRedo = UndoRedoSupport(model) { model = it }

    /** Undo button, framed on its own by the tour of the first connection. */
    val undoButton get() = undoRedo.undoButton

    /** Redo button, framed on its own by the tour of the first connection. */
    val redoButton get() = undoRedo.redoButton

    val modelController = ModelController(this, model) { _, new, _ ->
        if (!nismaLocked) model = new
    }

    init {
        // the model may refuse a mode change (graphical predicates, execution blocks): then
        // the list must come back to its previous value, and the page owns its state
        modelController.onModeRefused = { previous ->
            if (mode != previous) mode = previous
        }
    }

    val simulationController get() = modelController.simulationController

    val modelName = EditableStringController(
        initialData = model.model.name,
        placeHolder = i18n("Model Name"),
    ) { old: String, new: String, controller: EditableStringController ->
        model = model.updateModel(model.model.copy(name = new ) )
    }

    /** Name and description of the model, edited in a dialog (fuchsia, above the Agents). */
    private var galleryController: GalleryController? = null

    /** Deeper violet than the creation, load and save buttons: the gallery is a place, not an action. */
    val galleryControl = Control(Button(
        i18n("Gallery"), Icon("images"), color = ElementColor.Primary
    ) { showGallery() }.apply { root.style.backgroundColor = GALLERY_VIOLET })

    fun showGallery() {
        val controller = galleryController ?: GalleryController(this).also { galleryController = it }
        controller.open()
    }

    /**
     * Routes a message to the journal of the simulation view, under the grid: the gallery, the
     * import and the working folder no longer cover the simulation with a floating notice.
     */
    override fun journal(level: JournalLevel, content: String, vararg parameters: Any) {
        simulationController.appendJournal(level, appContext.locale.i18n(content, *parameters))
    }

    val modelInfoButton = Button(i18n("Model information"), Icon("info-circle"), color = ElementColor.Success) {
        val nameInput = Input(model.model.name, placeholder = i18n("Model Name"), rounded = true)
        val descriptionInput = TextArea(
            model.model.description, placeholder = i18n("Model Description"), rows = "6"
        )
        descriptionInput.root.style.width = "320px"
        descriptionInput.root.style.minHeight = "200px"
        modalDialog(
            i18n("Model information"),
            listOf(BField(Control(nameInput)), BField(Control(descriptionInput))),
            Button(i18n("OK"), color = ElementColor.Primary) {
                model = model.updateModel(model.model.copy(
                    name = nameInput.value,
                    description = descriptionInput.value
                ))
            },
            Button(i18n("Cancel"), color = ElementColor.Light) { }
        )
    }

    /** Description of the model: saved in the file, empty by default. */
    val modelDescription = EditableStringController(
        initialData = model.model.description,
        placeHolder = i18n("Model Description"),
    ) { old: String, new: String, controller: EditableStringController ->
        model = model.updateModel(model.model.copy(description = new))
    }


    val newControl = Control(Button(
        i18n("New"), Icon("plus"), color = ElementColor.Primary
    ) { new() })

    // Le chargement d'un fichier modèle reste un vrai input[type=file], caché : il est déclenché
    // depuis le menu unique « Charger » avec l'ouverture d'un dossier de projet.
    val fileInput = FileInput(label = i18n("Import"), color = ElementColor.Primary, onChange = ::import)
    val fileInputElement = fileInput.root.querySelector("input[type=file]") as? HTMLInputElement
    init {
        if (fileInputElement != null) fileInputElement.accept = ".nbd2,.netbiodyn,application/json"
        fileInput.root.style.display = "none"
    }

    // no quick-save button: "Save As" covers it, and the file is now nbd2.

    val saveAsControl = Control(Button(
        i18n("Save As"), Icon("download"), color = ElementColor.Primary
    ) { saveAs() })

    /**
     * Where the pictures of the `Capture()` meta-action go: a working folder chosen by the
     * visitor, or the downloads. Its control is the home button placed beside the model
     * information button; the tooltip of the button says in which state the folder is, and its
     * colour (magenta when not set, blue when set) makes it readable at a glance. The control
     * keeps its own state (IndexedDB handle + two strings of localStorage), so the run loop can
     * save a capture without going through this page.
     *
     * Public because the tour of the first connection points at its button and opens its
     * dialog from the step that presents the working folder.
     */
    val workFolderController = WorkFolderController(this)

    /** Title of the page: the anchor the tour of the first connection points at, as the identity
     *  of the application. */
    val titleLabel = Label("NetBioDyn", size = Size.Large)

    val tutorialControl = Control(Button(
        i18n("Tutorial"), Icon("question-circle"), color = ElementColor.Success
    ) { startTutorial() })

    val helpControl = Control(Button(
        i18n("Help"), Icon("info-circle"), color = ElementColor.Success
    ) { window.open("help.html", "_blank") })

    val aboutControl = Control(Button(
        i18n("About"), Icon("info"), color = ElementColor.Success
    ) { showAbout() })

    val bugReportControl = Control(Button(
        i18n("Report a bug"), Icon("bug"), color = ElementColor.Warning
    ) { showBugReport() })

    /** Opens the administration of bug reports (password + e-mailed code on the server). */
    val adminControl = Control(Button(
        i18n("Admin"), Icon("lock"), color = ElementColor.Primary
    ) { showBugReportAdmin() })

    /** Réglages d'inclusion linguistique (niveaux de traduction et alphabet). */
    private fun showLanguageSettings() {
        val current = loadLanguageSettings()
        var alphabet = current.alphabet
        val coreBox = Checkbox(i18n("Interface and pedagogy (levels 1–2)"), current.interfacePedagogy) { _, _ -> }
        val terminologyBox = Checkbox(i18n("Scientific terminology (level 3)"), current.terminology) { _, _ -> }
        val commandsBox = Checkbox(i18n("NetBioDyn commands and NISMA language (level 4)"), current.commands) { _, _ -> }
        val alphabetSelect = Select(
            options = listOf(
                Option(i18n("Latin alphabet (default)"), "latin"),
                Option(i18n("Locale alphabet"), "locale"),
            ),
            rounded = true,
            selectedIndex = if (current.alphabet == "locale") 1 else 0,
        ) { _, value: List<Option> ->
            alphabet = value.firstOrNull()?.value ?: "latin"
        }
        var settingsDialog: ModalCard? = null
        settingsDialog = modalDialog(
            i18n("Language settings"),
            listOf(
                p(i18n("Choose which optional translation levels are active. Levels 1 and 2 are grouped.")),
                Field(Control(coreBox)),
                Field(Control(terminologyBox)),
                Field(Control(commandsBox)),
                Field(Label(i18n("Alphabet for names and editor")), Control(alphabetSelect)),
            ),
            Button(i18n("Save"), color = ElementColor.Primary) {
                saveLanguageSettings(
                    LanguageInclusionSettings(
                        interfacePedagogy = coreBox.checked,
                        terminology = terminologyBox.checked,
                        commands = commandsBox.checked,
                        alphabet = alphabet,
                    )
                )
                settingsDialog?.active = false
                window.location.reload()
            },
            Button(i18n("Cancel"), color = ElementColor.Light) { settingsDialog?.active = false },
        )
    }

    /** Drapeau de langue : une liste de drapeaux recharge l'interface. */
    private fun languageFlag(locale: com.centyllion.i18n.Locale): String = locale.flag

    private fun downloadLanguageTemplate() {
        languageDropdown.toggleDropdown()
        val link = document.createElement("a") as HTMLAnchorElement
        link.href = "langues/_template.json"
        link.download = "netbiodyn-language-template.json"
        link.click()
    }

    private fun switchLanguage(locale: com.centyllion.i18n.Locale) {
        languageDropdown.toggleDropdown()
        if (locale.name != appContext.locale.name) {
            window.localStorage.setItem(LANGUAGE_KEY, locale.name)
            // Le rechargement repart du modèle stocké et recalculerait le niveau d'expertise :
            // mémoriser le niveau courant pour le conserver après le changement de langue.
            runCatching { window.sessionStorage.setItem(LANGUAGE_MODE_KEY, mode.name) }
            window.location.reload()
        }
    }

    val languageDropdown = Dropdown(
        text = "${languageFlag(appContext.locale)} ${appContext.locale.label}",
        rounded = true,
        color = ElementColor.None,
    ).apply {
        items = com.centyllion.i18n.Locales.locales.map { locale ->
            DropdownSimpleItem("${languageFlag(locale)} ${locale.label}") { switchLanguage(locale) }
        } + listOf(
            DropdownSimpleItem("📄 " + i18n("Download language template")) { downloadLanguageTemplate() }
        )
    }

    val languageControl = Control(languageDropdown).apply { root.title = i18n("Language") }

    val languageSettingsControl = Control(Button(
        i18n("Settings"), Icon("cog"), color = ElementColor.Primary
    ) { showLanguageSettings() })

    /** Expertise level list (Beginner, Advanced, Expert), default Beginner. */
    val modeSelect = Select(
        options = ExpertiseMode.entries.map { Option(i18n(it.labelKey), it.name) },
        rounded = true,
        selectedIndex = mode.ordinal
    ) { _: Event, value: List<Option> ->
        val selected = value.firstOrNull()?.value?.let { name ->
            ExpertiseMode.entries.find { it.name == name }
        }
        if (selected != null) mode = selected
    }

    val nismaControl = Control(Button(
        i18n("NISMA editor"), Icon("code"), color = ElementColor.Primary
    ) { openNisma() }).apply { hidden = true }

    val backToNismaButton = Button(
        i18n("Back to the NISMA editor"), Icon("code"), color = ElementColor.Primary
    ) { openNisma() }

    /** Bandeau de l'aperçu verrouillé, au-dessus des colonnes. */
    val nismaBanner: Div = Div(
        Label(i18n("Linked session: the compiled model can be sent back to NetBioDyn.")),
        BField(
            Control(backToNismaButton),
            Control(Button(i18n("Edit in NetBioDyn"), Icon("edit"), color = ElementColor.Warning) { askUnlockFromNisma() }),
            grouped = true
        )
    ).apply {
        root.classList.add("notification", "is-info")
        root.style.marginBottom = "0.75rem"
        root.style.padding = "0.6rem 0.9rem"
        hidden = true
    }

    val importControl = Control(fileInput)

    /** Un seul bouton « Charger » : fichier modèle (.nbd2) ou dossier de projet PAUL. */
    val loadDropdown = Dropdown(
        text = i18n("Load"), icon = Icon("folder-open"), color = ElementColor.Primary
    ).apply {
        val menu = this
        items = listOf(
            DropdownSimpleItem(i18n("Model file…"), Icon("file")) {
                menu.toggleDropdown()
                fileInputElement?.click()
            },
            DropdownSimpleItem(i18n("Project folder…"), Icon("folder-open")) {
                menu.toggleDropdown()
                openProject()
            }
        )
    }
    val loadControl = Control(loadDropdown)

    val tools = BField(
        languageControl,
        languageSettingsControl,
        galleryControl,
        newControl,
        loadControl,
        saveAsControl,
        importControl,
        nismaControl,
        tutorialControl,
        helpControl,
        aboutControl,
        // Signalement des bugs et console d'administration désactivés (La Forge Edu les accueillera).
        // Annuler, rétablir et le mode expert ont quitté cette barre : ils vivent au-dessus de la
        // zone des courbes, au niveau des onglets (voir ModelController.chartsToolsRow).
        grouped = true, groupedMultiline = true
    )

    val container: BulmaElement = Div(
        nismaBanner,
        Columns(
            Column(
                Level(
                    left = listOf(
                        titleLabel
                    ),
                    // plus rien à droite : la barre des boutons est centrée sur la page
                    center = listOf(tools)
                ),
                size = ColumnSize.Full
            ),
            Column(
                // the model information button and the home button of the working folder share
                // one line: a grouped field lays its controls out in a row
                BField(Control(modelInfoButton), workFolderController.control, grouped = true),
                Column(modelController, size = ColumnSize.Full),
                size = ColumnSize.Full
            ),
            multiline = true, centered = true
        )
    )

    // ------------------------------------------------------------------ NISMA

    private fun updateNismaVisibility() {
        // Le bouton reste visible en Avancé/Expert ; sans configuration valide, un clic affiche la
        // fenêtre « fonctionnalité inactive ». Le retour depuis un aperçu lié exige la config.
        val allowedMode = mode != ExpertiseMode.Beginner
        nismaControl.hidden = !allowedMode
        backToNismaButton.hidden = !(allowedMode && nismaSession.isConfigured)
    }

    private fun openNisma() {
        if (!nismaSession.isConfigured) {
            showFeatureInactive()
            return
        }
        if (mode == ExpertiseMode.Beginner) return
        if (model.model.nismaOutdated) {
            modalDialog(
                i18n("NISMA source outdated"),
                listOf(p(i18n("This model was modified in NetBioDyn after its last NISMA compilation. Reopening NISMA starts again from the source; compiling and sending it back will replace the current model."))),
                textButton(i18n("Open NISMA"), ElementColor.Primary) { doOpenNisma() },
                textButton(i18n("Cancel"), ElementColor.Light) { }
            )
        } else {
            doOpenNisma()
        }
    }

    private fun doOpenNisma() {
        nismaSession.open(model.model.nismaSource)
        journal(JournalLevel.INFO, "NISMA opened in a linked tab.")
    }

    private fun askUnlockFromNisma() {
        modalDialog(
            i18n("Cut the link with the NISMA source?"),
            listOf(p(i18n("Editing in NetBioDyn cuts the link with the NISMA source. Returning to NISMA will restart from the earlier source and warn before replacing the model."))),
            textButton(i18n("Edit"), ElementColor.Primary) {
                setNismaLocked(false)
                journal(JournalLevel.INFO, "Model unlocked.")
            },
            textButton(i18n("Cancel"), ElementColor.Light) { }
        )
    }

    private fun setNismaLocked(locked: Boolean) {
        nismaLocked = locked
        nismaBanner.hidden = !locked
        undoRedo.locked = locked
        modelController.readOnly = locked
        modelController.settingsController.readOnly = locked
        modelName.readOnly = locked
        modelDescription.readOnly = locked
        modelInfoButton.disabled = locked
        newControl.hidden = locked
        galleryControl.hidden = locked
        importControl.hidden = locked
        modeSelect.disabled = locked || model.expert
        updateNismaVisibility()
    }

    private fun receiveNismaModel(source: String, nbd2: String) {
        val decoded = try {
            netbiodynJson.decodeFromString<ModelAndSimulation>(nbd2).migrated(appContext.locale)
        } catch (t: Throwable) {
            journal(JournalLevel.ERROR, "Unable to decode the model received from NISMA: %0", t.message ?: "")
            return
        }
        val blocking = decoded.model
            .diagnose(appContext.locale, decoded.simulation.width, decoded.simulation.height)
            .filter { !it.warning }
        if (blocking.isNotEmpty()) {
            journal(JournalLevel.ERROR, "The model received from NISMA is invalid: %0", blocking.first().message)
            return
        }
        val proposed = decoded.copy(model = decoded.model.copy(nismaSource = source, nismaOutdated = false))
        fun apply() {
            setNismaLocked(true)
            undoRedo.reset(proposed)
            model = proposed
            journal(JournalLevel.INFO, "NISMA model received.")
        }
        val current = model
        val hasContent = current.model.entities.isNotEmpty() || current.model.behaviours.isNotEmpty() ||
            current.model.name.isNotBlank() || current.model.fields.isNotEmpty() ||
            current.model.modifiers.isNotEmpty() || current.model.measures.isNotEmpty() ||
            current.simulation.agents.any { it >= 0 }
        if (!hasContent) {
            apply()
        } else {
            modalDialog(
                i18n("Replace the current model?"),
                listOf(p(i18n("A model compiled in NISMA will replace the current model."))),
                textButton(i18n("Replace"), ElementColor.Danger) { apply() },
                textButton(i18n("Cancel"), ElementColor.Light) { }
            )
        }
    }

    private fun consumePendingNismaHandoff() {
        val pending = nismaSession.pendingHandoff() ?: return
        if (pending.payload != null) {
            journal(JournalLevel.INFO, "Receiving the model from the NISMA fragment…")
            receiveNismaModel(pending.payload.source, pending.payload.nbd2)
            return
        }
        if (pending.id == "local") {
            journal(JournalLevel.INFO, "Receiving the model from the NISMA local handoff…")
            val key = "nisma.handoff." + pending.session
            val raw = try { window.localStorage.getItem(key) } catch (_: Throwable) { null }
            try { window.localStorage.removeItem(key) } catch (_: Throwable) { }
            val response = try {
                raw?.let { netbiodynJson.decodeFromString<NismaHandoff>(it) }
            } catch (_: Throwable) { null }
            if (response != null && NismaProtocol.acceptsHandoffResponse(response, pending.session)) {
                receiveNismaModel(response.source, response.nbd2)
            } else {
                journal(JournalLevel.ERROR, "NISMA handoff refused: %0", response?.error ?: "unreadable")
            }
            return
        }
        journal(JournalLevel.INFO, "Receiving the model from the NISMA token…")
        val url = nismaSession.handoffUrl(pending.id)
        // GET simple, sans en-tête Content-Type : pas de précontrôle CORS à faire accepter
        appContext.api.fetch("GET", url, null, null).then(
            onFulfilled = { text ->
                val response = try {
                    netbiodynJson.decodeFromString<NismaHandoff>(text)
                } catch (_: Throwable) { null }
                if (response != null && NismaProtocol.acceptsHandoffResponse(response, pending.session)) {
                    receiveNismaModel(response.source, response.nbd2)
                } else {
                    journal(JournalLevel.ERROR, "NISMA handoff refused: %0", response?.error ?: "unreadable")
                }
            },
            onRejected = {
                journal(JournalLevel.ERROR, "The NISMA session link failed: %0", url)
            },
        )
    }

    override val root: HTMLElement = container.root

    /** Shows the About dialog: distribution name, build date and time, authors and repository. */
    fun showAbout() {
        fun row(name: String, value: BulmaElement) = TableRow(
            TableCell(i18n(name)).apply { root.classList.add("has-text-weight-bold") },
            TableCell(body = arrayOf(value))
        )

        val body = Section(
            p(i18n("Multi-agent modelling and simulation environment.")),
            Table(
                body = listOf(
                    row("Name", span(distributionName)),
                    row(
                        "Version",
                        span(
                            listOf(versionDate, versionSha.ifBlank { i18n("unknown") })
                                .filter { it.isNotBlank() }
                                .joinToString(" — ")
                        )
                    ),
                    row("Authors", span(authors)),
                    TableRow(
                        TableCell(i18n("Git repository")).apply { root.classList.add("has-text-weight-bold") },
                        TableCell(body = arrayOf(
                            span(repositoryUrl),
                            Button(i18n("Open"), size = Size.Small, color = ElementColor.Info) {
                                window.open(repositoryUrl, "_blank")
                            }
                        ))
                    )
                ),
                fullWidth = true, striped = true
            )
        )

        modalDialog(
            i18n("About NetBioDyn"),
            listOf(body),
            Button(i18n("Close"), color = ElementColor.Primary) {}
        )
    }

    /** Fenêtre unique lorsqu'un service absent ou non vérifié rend la fonctionnalité inactive. */
    private fun showFeatureInactive() {
        modalDialog(
            i18n("This feature is not active yet"),
            listOf(p(i18n("The service is not configured or does not respond. Configure it and reload the page."))),
            Button(i18n("Close"), color = ElementColor.Primary) {}
        )
    }

    /** Opens the "Report a bug" window only after the configured backend has answered. */
    fun showBugReport() {
        if (!BugReportDialog.isConfigured) {
            showFeatureInactive()
            return
        }
        if (bugReportChecking) return
        bugReportChecking = true
        BugReportDialog.verifyBackend { ok ->
            bugReportChecking = false
            if (ok) {
                BugReportDialog(this, model, versionSha, versionDate, distributionName).show()
            } else {
                showFeatureInactive()
            }
        }
    }

    private fun showBugReportAdmin() {
        if (!BugReportDialog.isConfigured) {
            showFeatureInactive()
            return
        }
        if (bugReportChecking) return
        bugReportChecking = true
        BugReportDialog.verifyBackend { ok ->
            bugReportChecking = false
            if (ok) {
                window.open(BugReportDialog.adminEndpoint(), "_blank")
            } else {
                showFeatureInactive()
            }
        }
    }

    private fun startTutorial(tutorial: Tutorial<ShowPage>) {
        // the drawing controls are the default working bar for the tutorials; the edition
        // tutorials switch to Editing in their prepare()
        simulationController.showDrawingMode()
        // stops the tutorial in progress (if any) before starting a new one,
        // otherwise the previous layer stays in the page
        tutorialLayer?.stop()
        tutorialLayer = TutorialLayer(tutorial) { tutorialLayer = null }
        tutorialLayer?.start()
    }

    /**
     * Tutorial menu: the tour of the first connection, the editing tutorial and the stencil one
     * come first, then the two beginner tutorials (bacterias, fields) and the expert ones (Game
     * of Life, actions, field formula). Each tutorial can also be reached from the conclusion of
     * the previous one.
     */
    fun startTutorial() {
        val beginner = i18n("Beginner")
        val expert = i18n("Expert")
        val entries: List<Pair<String, Tutorial<ShowPage>>> = listOf(
            beginner to GettingStartedTour(this),
            beginner to EditSelectionTutorial(this),
            beginner to StencilTutorial(this),
            beginner to BacteriasTutorial(this),
            beginner to FieldTutorial(this),
            expert to GameOfLifeTutorial(this),
            expert to ActionsTutorial(this),
            expert to FieldFormulaTutorial(this),
            expert to OdeTutorial(this),
            expert to PdeTutorial(this),
            expert to MetaActionsTutorial(this),
            expert to PropertiesTutorial(this),
            expert to MeasuresGeometriesTutorial(this),
            expert to DrawingFieldsTutorial(this),
            beginner to DisplayTutorial(this)
        )

        // The tutorial names are long: a native <select> keeps the dialog readable
        // (the list is drawn by the browser, so it can never be clipped by the
        // modal) and the closed control stays compact.
        val labels = listOf(i18n("Choose a tutorial")) + entries.map { (level, tutorial) ->
            "$level — ${i18n(tutorial.name)}"
        }
        var dialog: ModalCard? = null
        val choice = Select(
            options = labels.map { Option(it) },
            rounded = true,
            selectedIndex = 0
        ) { _: Event, value: List<Option> ->
            val index = labels.indexOfFirst { it == value.firstOrNull()?.value }
            if (index in 1..entries.size) {
                val tutorial = entries[index - 1].second
                dialog?.active = false
                startTutorial(tutorial)
            }
        }

        dialog = modalDialog(
            i18n("Tutorials"),
            listOf(
                p(i18n("Choose a tutorial. The expert tutorials assume you already know how to create agents, behaviours and fields.")),
                p(i18n("They are also chained: the conclusion of a tutorial proposes the next one.")),
                choice
            ),
            Button(i18n("Close"), color = ElementColor.Primary) {}
        )

        // comfortable height for the dialog (the browser draws the option list
        // outside the card, so the entries are never clipped)
        dialog?.root?.querySelector(".modal-card-body")?.let { body ->
            (body as? HTMLElement)?.style?.setProperty("min-height", "200px")
        }
    }

    /**
     * Minimum expertise level required by the content of a model: an expert model (raw formula or
     * actions) or a simulation modifier needs Expert; fields and geometries need Advanced;
     * anything else opens in Beginner.
     */
    private fun requiredMode(model: ModelAndSimulation): ExpertiseMode = when {
        model.expert || model.model.modifiers.isNotEmpty() -> ExpertiseMode.Expert
        model.model.fields.isNotEmpty() || model.model.geometries.isNotEmpty() ||
            model.model.exports.isNotEmpty() || model.model.equationSystems.isNotEmpty() -> ExpertiseMode.Advanced
        else -> ExpertiseMode.Beginner
    }

    fun setModel(model: ModelAndSimulation) {
        undoRedo.reset(model)
        this.model = model
        // opening a model sets the level its content needs (Beginner, Advanced or Expert)
        mode = requiredMode(this.model)
        modeSelect.disabled = this.model.expert || nismaLocked
        refreshButtons()
    }

    fun new() = changeModelOrSimulation {accepted ->
        if (accepted) {
            setModel(ModelAndSimulation.empty)
            currentFileName = null
            saveHandle = null
            projectHandle = null
            message("New model.")
        }
    }

    fun import(input: FileInput, files: FileList?) {
        val selectedFile = files?.get(0)
        if (selectedFile != null) {
            val reader = FileReader()
            reader.onload = {
                val text: String = reader.result as String
                // the imported file name becomes the default save name for this project
                currentFileName = selectedFile.name
                // a loaded project must not be quick-saved into the previous file
                saveHandle = null
                projectHandle = null
                // an old project is migrated on import, like in Endless Bloom
                setModel(netbiodynJson.decodeFromString<ModelAndSimulation>(text).migrated(appContext.locale))
                journal(JournalLevel.INFO, "Model imported: %0.", selectedFile.name)
            }
            reader.readAsText(selectedFile)
        }
    }

    val needsSaving get() = undoRedo.changed(model)

    /**
     * Quick save: rewrites the file of the current project without dialog
     * when the write permission is already granted (the browser may show a
     * short permission prompt otherwise). Falls back to [saveAs] when the
     * project has no file yet or the permission is denied.
     */
    fun saveQuick(after: () -> Unit = {}) {
        val content = netbiodynJson.encodeToString(ModelAndSimulation.serializer(), model)
        val directory = projectHandle
        val name = currentFileName
        if (directory != null && name != null) {
            val stem = ProjectFolder.stemOf(name)
            ProjectFolder.writeText(directory, name, content).then { _: dynamic ->
                ProjectFolder.prepareProject(directory, stem, model.model.name, model.model.description, name,
                    onDone = { _ -> after() },
                    onError = { message -> journal(JournalLevel.ERROR, "Unable to complete project files: %0", message); after() }
                )
                Unit
            }.catch { _: dynamic -> saveAs(after) }
            return
        }
        val handle = saveHandle
        if (handle == null) {
            saveAs(after)
            return
        }
        quickSaveFile(
            handle, content,
            onSaved = { name ->
                currentFileName = name
                after()
            },
            onDenied = { saveAs(after) }
        )
    }

    /**
     * Ouvre un dossier de projet choisi par le visiteur : lit son `.nbd2` (déclaré dans le `.paul`
     * ou premier du dossier), adopte le dossier comme dossier de travail (captures/ et exports/)
     * et crée le descripteur `.paul` s'il manque.
     */
    private fun openProject() {
        if (!ProjectFolder.isSupported()) {
            journal(JournalLevel.WARNING, "Project folders are not available in this browser: use Import to open a .nbd2 file.")
            return
        }
        ProjectFolder.pick().then { directory: dynamic ->
            ProjectFolder.listFiles(directory).then { filesDynamic: dynamic ->
                val files = try { (filesDynamic as Array<String>).toList() } catch (_: Throwable) { emptyList() }
                val paul = files.filter { it.endsWith(".paul") }.sorted().firstOrNull()
                val stem = paul?.removeSuffix(".paul")?.let { ProjectFolder.stemOf(it) }
                val modelFile = (if (stem != null) files.firstOrNull { it == "$stem.nbd2" } else null)
                    ?: files.filter { it.endsWith(".nbd2") }.sorted().firstOrNull()
                if (modelFile == null) {
                    journal(JournalLevel.WARNING, "No .nbd2 model found in the project folder.")
                    return@then (Promise.resolve(Unit) as Promise<dynamic>)
                }
                ProjectFolder.readText(directory, modelFile).then { textDynamic: dynamic ->
                    val text = textDynamic as String
                    try {
                        val decoded = netbiodynJson.decodeFromString<ModelAndSimulation>(text).migrated(appContext.locale)
                        setModel(decoded)
                        currentFileName = modelFile
                        saveHandle = null
                        projectHandle = directory
                        rememberFileHandle("project", directory)
                        WorkFolder.adopt(directory) { workFolderController.refresh() }
                        val projectStem = ProjectFolder.stemOf(modelFile)
                        ProjectFolder.prepareProject(
                            directory, projectStem, model.model.name, model.model.description, modelFile,
                            onDone = { created ->
                                journal(
                                    JournalLevel.INFO,
                                    if (created) "Project opened: %0 (project file .paul created)."
                                    else "Project opened: %0.",
                                    modelFile
                                )
                            },
                            onError = { message ->
                                journal(JournalLevel.ERROR, "Project opened: %0, but .paul could not be created: %1", modelFile, message)
                            }
                        )
                        journal(JournalLevel.INFO, "Project folder adopted as working folder: captures and exports go into it.")
                    } catch (t: Throwable) {
                        journal(JournalLevel.ERROR, "Unable to decode the project model: %0", t.message ?: "")
                    }
                    Unit
                }.catch { _: dynamic ->
                    journal(JournalLevel.ERROR, "Unable to read the project model: %0", modelFile)
                    Unit
                } as Promise<dynamic>
            }.catch { _: dynamic ->
                journal(JournalLevel.ERROR, "Unable to list the project folder.")
                Unit
            } as Promise<dynamic>
        }.catch { error: dynamic ->
            if (error == null || error.name != "AbortError")
                journal(JournalLevel.ERROR, "Unable to open the project folder.")
        }
    }

    /**
     * Save as project: chooses the project folder (File System Access), writes `<stem>.nbd2`,
     * creates `<stem>.paul`, `captures/` and `exports/`, and adopts the folder as working folder
     * so later captures and exports stay inside the project.
     */
    private fun saveProjectAs(after: () -> Unit) {
        val suggestion = ProjectFolder.stemOf(
            currentFileName ?: if (model.model.name.isNotBlank()) model.model.name else "model"
        )
        val content = netbiodynJson.encodeToString(ModelAndSimulation.serializer(), model)

        fun writeProjectInto(parent: dynamic, stem: String, modelFile: String) {
            val parentName = (parent.name as? String) ?: ""
            val location = if (parentName.isNotBlank()) "$parentName/$stem" else stem
            ProjectFolder.createProjectFolder(parent, stem).then { result: dynamic ->
                val directory = result.directory
                val created = result.created as? Boolean ?: false
                if (!created) {
                    val replace = window.confirm(
                        i18n("Project folder %0 already exists. Overwrite its %1 file?", location, modelFile)
                    )
                    if (replace != true) return@then (Promise.resolve(Unit) as Promise<dynamic>)
                }
                ProjectFolder.writeText(directory, modelFile, content).then { _: dynamic ->
                    currentFileName = modelFile
                    saveHandle = null
                    projectHandle = directory
                    rememberFileHandle("project", directory)
                    WorkFolder.adopt(directory) { workFolderController.refresh() }
                    ProjectFolder.prepareProject(
                        directory, stem, model.model.name, model.model.description, modelFile,
                        onDone = { paulCreated ->
                            journal(
                                JournalLevel.INFO,
                                if (paulCreated) "Project saved: %0 (%1 created, %2 and captures/ exports/)."
                                else "Project saved: %0 (%1, captures/ and exports/ present).",
                                location, modelFile, "$stem.paul"
                            )
                            notification(
                                i18n(
                                    if (paulCreated) "Project saved in %0 (%1 and %2 created)."
                                    else "Project saved in %0.",
                                    location, modelFile, "$stem.paul"
                                ),
                                ElementColor.Success, 7000
                            )
                            after()
                        },
                        onError = { message ->
                            journal(JournalLevel.ERROR, "Model written in %0 but project files failed: %1", location, message)
                            notification(i18n("Project saved in %0, but .paul/captures/exports could not be created.", location), ElementColor.Warning, 8000)
                            after()
                        }
                    )
                    Unit
                }.catch { error: dynamic ->
                    journal(JournalLevel.ERROR, "Unable to write the project model in %0: %1", location, error?.message ?: modelFile)
                    after()
                }
            }.catch { error: dynamic ->
                journal(JournalLevel.ERROR, "Unable to create the project folder in %0: %1", (parent.name as? String) ?: "", error?.message ?: stem)
            }
        }

        // Le dossier de travail — le « home » choisi par le bouton maison — accueille les projets :
        // quand il est défini et accessible, le projet y est créé directement, sans second choix
        // de dossier. Sinon, on ouvre le sélecteur AVANT la saisie du nom (l'API File System
        // Access exige encore l'activation utilisateur du clic ; un prompt préalable peut la perdre).
        val home = if (WorkFolder.isFolderReady) WorkFolder.directoryHandle else null
        if (home != null) {
            val entered = window.prompt(i18n("Project name"), suggestion)
            if (entered == null) return
            val stem = ProjectFolder.stemOf(entered)
            writeProjectInto(home, stem, "$stem.nbd2")
            return
        }
        ProjectFolder.pickParent().then { parent: dynamic ->
            val entered = window.prompt(i18n("Project name"), suggestion)
            if (entered == null) return@then (Promise.resolve(Unit) as Promise<dynamic>)
            val stem = ProjectFolder.stemOf(entered)
            writeProjectInto(parent, stem, "$stem.nbd2")
            Promise.resolve(Unit) as Promise<dynamic>
        }.catch { error: dynamic ->
            if (error == null || error.name != "AbortError")
                journal(JournalLevel.ERROR, "Unable to write the project folder.")
        }
    }

    /** Save as: projet (dossier + .paul + captures/exports) si l'API le permet, sinon fichier. */
    fun saveAs(after: () -> Unit = {}) {
        if (ProjectFolder.isSupported()) { saveProjectAs(after); return }
        val content = netbiodynJson.encodeToString(ModelAndSimulation.serializer(), model)
        val base = currentFileName ?: if (model.model.name.isNotBlank()) model.model.name else "model"
        // the new format is nbd2: an old name is renamed, a new one keeps its extension
        val stem = base.removeSuffix(".netbiodyn").removeSuffix(".nbd2")
        val fileName = "$stem.nbd2"
        saveFilePicker(
            suggestedName = fileName,
            content = content,
            onSaved = { name, handle ->
                currentFileName = name
                saveHandle = handle
                rememberFileHandle("save", handle)
                after()
            },
            onFallback = {
                // write error in the native picker: plain download
                download(fileName, stringHref(content))
                after()
            },
            onUnavailable = {
                // no native dialog (Firefox, or a non-secure page): try the
                // local save bridge, which opens the OS dialog in every browser
                tryBridgeSave(fileName, content) { savedPath ->
                    if (savedPath != null) {
                        currentFileName = savedPath.substringAfterLast('/').substringAfterLast('\\')
                        after()
                        notification(i18n("Save As: saved") + " " + savedPath, ElementColor.Success, 4000)
                    } else {
                        // bridge not running (or dialog cancelled): plain download
                        download(fileName, stringHref(content))
                        after()
                        notification(i18n("Save As: bridge unavailable"), ElementColor.Warning, 8000)
                    }
                }
            }
        )
    }

    fun refreshButtons() {
        undoRedo.refresh()
    }

    fun changeModelOrSimulation(dispose: Boolean = false, after: (Boolean) -> Unit = {}) {
        fun conclude(exit: Boolean) {
            if (exit && dispose) modelController.dispose()
            after(exit)
        }

        if (needsSaving) {
            modalDialog(i18n("Modifications not saved. Do you want to save ?"),
                listOf(p(i18n("You're about to quit the page and some modifications haven't been saved."))),
                textButton(i18n("Save"), ElementColor.Success) { saveQuick { conclude(true) } },
                textButton(i18n("Don't save"), ElementColor.Danger) { conclude(true) },
                textButton(i18n("Stay here")) { conclude(false) }
            )
        } else {
            conclude(true)
        }
    }

    override fun onExit() = Promise { resolve, _ ->
        changeModelOrSimulation(true) {
            if (it) tutorialLayer?.stop()
            resolve(it)
        }
    }


    init {
        // retrieves parameters
        val params = URLSearchParams(window.location.search)
        params.get("mode")?.let { value ->
            ExpertiseMode.entries.find { it.name.equals(value, true) }?.let { mode = it }
        }
        params.get("expert")?.let { mode = if (it.toBoolean()) ExpertiseMode.Expert else ExpertiseMode.Beginner }


        val modelUrl = params.get("model")
        if (modelUrl != null) {
            appContext.api.fetch("GET", modelUrl)
                .then(
                    onFulfilled = { setModel(netbiodynJson.decodeFromString<ModelAndSimulation>(it).migrated(appContext.locale)) },
                    onRejected = { journal(JournalLevel.ERROR, "Can't load model at %0", modelUrl) },
                )
        } else {
            val storage = loadFromStorage(appContext.locale)
            if (storage != null) {
                model = storage
                // an existing model opens at the level its content needs
                mode = requiredMode(this.model)
                modeSelect.disabled = this.model.expert || nismaLocked
            }
        }

        // Après un changement de langue, le rechargement repart du modèle stocké : restaurer
        // le niveau choisi (sans jamais rétrograder un modèle qui exige un niveau supérieur).
        runCatching { window.sessionStorage.getItem(LANGUAGE_MODE_KEY) }.getOrNull()?.let { saved ->
            runCatching { window.sessionStorage.removeItem(LANGUAGE_MODE_KEY) }
            val restored = ExpertiseMode.entries.find { it.name == saved }
            if (restored != null && restored.ordinal > mode.ordinal) mode = restored
        }

        // Bulma's Select applies its initial index in a timed task scheduled at construction:
        // a mode chosen during construction (stored model, ?mode=) must be put back on the
        // list after that task, otherwise the list shows Beginner while the page is Advanced.
        window.setTimeout({ modeSelect.selectedIndex = mode.ordinal }, 0)

        appContext.api.fetchVersion().then {
            versionSha = it.sha
            versionDate = it.date
        }

        // session liée à NISMA : URL de l'éditeur dans nisma.json ; absent/invalide = fonctionnalité inactive
        appContext.api.fetch("GET", "nisma.json").then(
            onFulfilled = { text ->
                val config = try {
                    netbiodynJson.decodeFromString<NismaConfig>(text)
                } catch (_: Throwable) { NismaConfig() }
                nismaSession.configure(config.url)
                if (nismaSession.isConfigured) {
                    nismaSession.listen { source, nbd2 -> receiveNismaModel(source, nbd2) }
                    consumePendingNismaHandoff()
                }
                updateNismaVisibility()
            },
            onRejected = {
                nismaSession.configure("")
                updateNismaVisibility()
            },
        )

        // service de signalement : URLs absolues dans bugreport.json ; absent/invalide = fonctionnalité inactive
        appContext.api.fetch("GET", "bugreport.json").then(
            onFulfilled = { text ->
                val config = try {
                    netbiodynJson.decodeFromString<BugReportConfig>(text)
                } catch (_: Throwable) { BugReportConfig() }
                BugReportDialog.configure(config)
            },
            onRejected = { BugReportDialog.configure(null) },
        )

        // restore the file handle of the last saved file (quick save across restarts)
        restoreFileHandle("save").then { handle: dynamic -> saveHandle = handle }
        restoreFileHandle("project").then { handle: dynamic -> if (handle != null && handle != js("undefined")) projectHandle = handle }

        // first connection: the tour opens by itself, once. The persistent flag is set when it
        // is closed (Skip, close button or end), so a reload never starts it again; the delay
        // lets the page be attached to the document, which the layer needs to measure its
        // targets.
        if (!GettingStartedTour.seen()) {
            window.setTimeout({
                // the visitor may have opened a tutorial or a dialog in the meantime
                if (tutorialLayer == null && !GettingStartedTour.seen()) {
                    startTutorial(GettingStartedTour(this))
                }
            }, 900)
        }
    }
}
