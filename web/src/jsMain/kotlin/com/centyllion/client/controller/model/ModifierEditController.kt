package com.centyllion.client.controller.model

import bulma.*
import bulma.extension.Switch
import com.centyllion.client.controller.utils.EditableStringController
import com.centyllion.client.controller.utils.formulaStringController
import com.centyllion.client.controller.utils.editorBox
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.*
import kotlin.properties.Delegates.observable
import bulma.Field as BField

/**
 * Editor of a simulation modifier: name, identifier, probability, activation, condition and
 * meta-actions. The condition is evaluated once per step, outside any cell, so its functions
 * take explicit coordinates: agent(x, y), ageAt(x, y), count(id, x, y), field(id, x, y).
 */
class ModifierEditController(
    initialData: SimulationModifier,
    initialContext: EntityModel,
    val page: BulmaPage,
    var onUpdate: (old: SimulationModifier, new: SimulationModifier, controller: ModifierEditController) -> Unit = { _, _, _ -> }
) : Controller<SimulationModifier, EntityModel, Div> {

    override var data: SimulationModifier by observable(initialData) { _, old, new ->
        if (old != new) {
            nameController.data = new.name
            descriptionController.data = new.description
            probabilityController.data = "${new.probability}"
            formulaController.data = new.formula
            actionsController.data = new.actions
            enabledSwitch.checked = new.enabled
            onUpdate(old, new, this@ModifierEditController)
        }
        refresh()
    }

    override var context: EntityModel by observable(initialContext) { _, old, new ->
        if (old != new) refresh()
    }

    override var readOnly: Boolean by observable(false) { _, _, new ->
        nameController.readOnly = new
        descriptionController.readOnly = new
        probabilityController.readOnly = new
        formulaController.readOnly = new
        actionsController.readOnly = new
        enabledSwitch.disabled = new
    }

    val nameController = EditableStringController(data.name, page.i18n("Name")) { _, new, _ ->
        this.data = this.data.copy(name = new)
    }

    val descriptionController = EditableStringController(data.description, page.i18n("Description"), columns = 40) { _, new, _ ->
        this.data = this.data.copy(description = new)
    }

    val probabilityController = EditableStringController("${data.probability}", page.i18n("Probability")) { _, new, controller ->
        val value = new.trim().toDoubleOrNull()
        if (value == null || value < 0.0 || value > 1.0) {
            controller.data = "${this.data.probability}"
        } else {
            this.data = this.data.copy(probability = value)
        }
    }

    val enabledSwitch = Switch(
        page.i18n("Active"), checked = data.enabled, rounded = true, outlined = true
    ) { _, checked -> this.data = this.data.copy(enabled = checked) }

    val formulaController = formulaStringController(data.formula, page.i18n("Condition")) { _, new, _ ->
        this.data = this.data.copy(formula = new)
    }

    val actionsController = formulaStringController(data.actions, page.i18n("Actions")) { _, new, _ ->
        this.data = this.data.copy(actions = new)
    }

    /**
     * One command of the help: the syntax in the first column, what it does (with an example
     * substituted for `%0`) in the second one.
     */
    private fun helpLine(name: String, description: String, example: String? = null) = TableRow(
        TableCell(name).apply {
            root.classList.add("has-text-weight-bold")
            // some entries document two forms of the same command on two lines
            root.style.whiteSpace = "pre-line"
        },
        TableCell(if (example == null) page.i18n(description) else page.i18n(description, example)),
    )

    private fun helpButton(title: String, sections: List<BulmaElement>) = Button(
        page.i18n("Help"), size = Size.Small, color = ElementColor.Info
    ) {
        page.modalDialog(page.i18n(title), sections, Button(page.i18n("Close"), color = ElementColor.Primary) {})
    }

    private val conditionHelp = Section(
        p(page.i18n("Evaluated once per step, outside any cell. The variables and functions that depend on a cell therefore take explicit coordinates.")),
        p(page.i18n("The formula must be a logical predicate returning true or false; the mathematical operators and functions (abs, min, max, sin, cos, log…) are available.")),
        SubTitle(page.i18n("Variables and functions")),
        Table(
            body = listOf(
                helpLine("step", "Number of the current step"),
                helpLine("agent(x, y)", "Type of the agent at the cell (x, y), -1 when the cell is empty"),
                helpLine("ageAt(x, y)", "Age of the agent at the absolute cell (x, y), 0 when the cell is empty"),
                helpLine("count(id, x, y)", "Number of neighbours of type id around the cell (x, y)"),
                helpLine("field(id, x, y)", "Value of the field id at the cell (x, y)"),
                helpLine("IsBehaviourActive(id)", "1 quand le comportement id est actif, 0 sinon — identique à IsActive(B, id)"),
                helpLine("IsModifierActive(id)", "1 quand le modificateur id est actif, 0 sinon — identique à IsActive(M, id)"),
                helpLine("IsToricSelectionOn()", "1 quand le commutateur « Torique » de la barre d'édition est enclenché, 0 sinon"),
                helpLine("IsOverwritingOn()", "1 quand le commutateur « Écraser » de la barre d'édition est enclenché, 0 sinon"),
                helpLine("IsVisible(id)", "1 quand les agents de type id sont visibles dans la vue de simulation, 0 sinon"),
                helpLine("get(P, \"nom\")", "Valeur d'une variable globale déclarée dans l'onglet Variables ; le nom peut être nu : get(P, vitesse)"),
                helpLine("IsActive(ObjectType, id)", "ObjectType : B = comportement, M = modificateur, F = champ, S = mesure (capteur), G = géométrie, X = export ; 1 quand cet élément est actif"),
                helpLine("GetBoundaryType(ObjectType, id, Boundary)", "ObjectType : A = agent, B = comportement, F = champ ; Boundary : L = gauche, R = droite, U = haut, D = bas. Retour : 0 paroi fermée, 1 torique, 2 Dirichlet"),
                helpLine("GetBoundaryValue(Boundary, id)", "Valeur imposée par cette paroi du champ id ; 0 quand la paroi n'est pas de Dirichlet. Boundary : L, R, U, D"),
            ),
            fullWidth = true, striped = true
        ),
        p("Autorisé ici : step, agent(x, y), ageAt(x, y), count(id, x, y), field(id, x, y), les huit tests d'état (Is*, GetBoundary*), les opérateurs et fonctions mathématiques, et les fonctions de texte et de booléens (subStr, extract, insert, length, texte[i], add, asNumeric, and, or, xor, not) — elles s'écrivent partout."),
        p("Les identifiants sont obligatoires : GetBoundaryType(ObjectType, id, Boundary) et GetBoundaryValue(Boundary, id) disent toujours de quel objet on lit la paroi — un type d'agent, un comportement ou un champ. Les formes courtes GetBoundaryType(F, L) et GetBoundaryValue(L), qui lisaient silencieusement l'élément 0, ne sont plus acceptées : elles cachaient l'objet testé."),
        p("Interdit ici : get(\"masse\", reactive(n)) et age(n) — il n'y a pas de case, donc pas de réactif ; x, y et z — mêmes raisons ; countEmpty(), onAgent() et les prédicats d'ensemble hasAnyOf/hasAllOf/hasOnly/hasExactly — ils décrivent un voisinage, qui n'existe qu'autour d'une case."),
        p(page.i18n("The tests whose name begins with Is are written here, in the condition of the modifier, and nowhere else: an actions formula refuses them, and so does the condition of a behaviour.")),
        p(page.i18n("Coordinates are wrapped around the grid (toroidal). There is no x, y, z variable and no age(n): those depend on the cell of a behaviour."))
    )

    private val modifierActionsHelp = Section(
        p(page.i18n("The actions are executed at the beginning of each step, before the behaviours, when the condition is true.")),
        p("Un modificateur accepte les méta-actions (elles agissent sur la simulation entière) et aussi les actions de case : Add, Remove, Move, SetField, AddField, ClearField."),
        p(page.i18n("One command per line, nothing to write at the end; two commands on the same line are separated by a semicolon. A comma no longer separates two commands: it is refused with the expected form in the message, and only a last comma with nothing after it is ignored.")),
        p(page.i18n("Meta-functions and meta-tests start with a capital letter (Pause, RunNStep, IsVisible); the functions used in the conditions and in the arguments stay in lower case (abs, min, max, sin, cos, count, field, age, agent).")),
        p(page.i18n("pause() in lower case is still accepted for the models already recorded, but it is obsolete: write Pause().")),
        SubTitle(page.i18n("The simulation loop")),
        p(page.i18n("These meta-actions drive the run loop, not the grid: they stop it, run a given number of steps, or rewind the simulation to its initial state. A request is applied at the end of the step that emits it.")),
        Table(
            body = listOf(
                helpLine("Pause()", "Pauses the simulation at the end of the current step, for good: only the reader starts it again, for instance %0.", "Pause()"),
                helpLine("Pause(t)", "Pauses the simulation for t seconds of real time (t > 0, for instance 2.5), then resumes it by itself, for instance %0.", "Pause(2.5)"),
                helpLine("RunOneStep()", "Runs exactly one more step, then pauses the run, for instance %0.", "RunOneStep()"),
                helpLine("RunNStep(N)", "Runs N more steps (N >= 1, rounded), then pauses the run; N <= 0 is ignored, for instance %0.", "RunNStep(10)"),
                helpLine("Rewind()", "Goes back to the initial state and pauses the run, like the rewind button, for instance %0.", "Rewind()"),
                helpLine("Restart()", "Goes back to the initial state and starts the run again, for instance %0.", "Restart()"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle(page.i18n("Working folder and captures")),
        Table(
            body = listOf(
                helpLine(
                    "Capture()",
                    "Takes a JPEG picture of the simulation view at the end of the step (quality 0.92), for instance %0.",
                    "Capture()"
                ),
            ),
            fullWidth = true, striped = true
        ),
        p(page.i18n("The picture is named model__step.jpg: the model name is cleaned for the file system (no slash, backslash, colon, star, question mark, quotation mark, angle bracket or vertical bar; no surrounding space; bounded length) and becomes the sub-folder of the working folder; the number is the step of the picture, that is the counter displayed once the step has run, so a Capture() triggered by step == 5 writes model__6.jpg. Without a working folder, or on a browser without the File System Access API, the picture is downloaded.")),
        p(page.i18n("A timed pause never advances the simulation: no step runs while it lasts, so the sequence of states stays reproducible as soon as the trigger is deterministic (step == 10). Only its duration comes from the clock of the machine: at least t seconds, and longer in a background tab, where the animation frames that notice the end of the pause are rare.")),
        SubTitle(page.i18n("Meta-actions")),
        Table(
            body = listOf(
                helpLine("AddAgent(world, agent, N[, fill])", "Ajoute N agents du type indiqué sur des cellules vides tirées au hasard dans tout le monde ; la forme courte omet l'id du monde (0). fill faux : le contour seul, par exemple %0.", "AddAgent(world, 1, 20)"),
                helpLine("AddAgent(rect, id, agent, N, x1, y1, x2, y2[, fill])", "Ajoute N agents du type indiqué sur les cellules du rectangle (x1, y1)-(x2, y2) ; fill vrai (défaut) : rectangle plein, faux : bord seul, par exemple %0.", "AddAgent(rect, 0, 1, 10, 0, 0, 9, 9) / AddAgent(rect, 0, 1, 40, 0, 0, 9, 9, false)"),
                helpLine("AddAgent(circle, id, agent, N, x, y, radius[, fill])", "Ajoute N agents du type indiqué sur les cellules du disque centré sur (x, y) ; fill faux : anneau seul, par exemple %0.", "AddAgent(circle, 0, 1, 10, 50, 50, 5) / AddAgent(circle, 0, 1, 40, 50, 50, 8, false)"),
                helpLine("AddAgent(line, id, agent, N, x1, y1, x2, y2)", "Trace une ligne d'agents du type indiqué de (x1, y1) à (x2, y2), sur les cellules vides ; N tire jusqu'à N cellules de la ligne, par exemple %0.", "AddAgent(line, 0, 1, 100, 0, 0, 99, 99)"),
                helpLine("AddAgent(point, id, agent, x, y)", "Ajoute un agent du type indiqué sur la case absolue (x, y) si elle est vide, par exemple %0.", "AddAgent(point, 0, 1, 5, 5)"),
                helpLine("EraseAgent(rect, id, [agent,] x1, y1, x2, y2[, fill])\nEraseAgent(circle, id, [agent,] x, y, radius[, fill])", "Efface tous les agents de la forme, ou seulement ceux du type indiqué ; fill faux : le bord ou l'anneau seul. Sans agent, tous les types ; les cellules hors grille sont perdues, par exemple %0.", "EraseAgent(rect, 0, 0, 0, 9, 9) / EraseAgent(rect, 0, 1, 0, 0, 9, 9, false)"),
                helpLine("EraseAgent(line, id, [agent,] x1, y1, x2, y2)\nEraseAgent(point, id, [agent,] x, y)", "Efface les agents de la ligne ou de la case, tous types ou un type donné, par exemple %0.", "EraseAgent(line, 0, 0, 0, 9, 9)"),
                helpLine("EraseAgent(world, id, agent[, fill])", "Efface tous les agents du type indiqué dans le monde (id 0 implicite ou explicite), par exemple %0.", "EraseAgent(world, 1)"),
                helpLine("Les raccourcis de forme", "r, c, l, p, w sont les formes courtes de rect, circle, line, point, world, par exemple %0.", "AddAgent(r, 0, 1, 10, 0, 0, 9, 9)"),
                helpLine("Remove(id, dx, dy) / Move(id, dx1, dy1, dx2, dy2)", "Détruit un agent, ou le déplace d'une case à une autre"),
                helpLine("SetField(id, dx, dy, valeur) / AddField(id, dx, dy, delta) / ClearField(id, dx, dy)", "Fixe, augmente ou remet à zéro la valeur d'un champ sur une case"),
                helpLine("set(P, \"nom\", valeur)", "Écrit une variable globale dans son type déclaré, par exemple %0. Un rembobinage remet sa valeur initiale.", "set(P, \"x\", get(P, \"x\") + 1)"),
                helpLine("Set(B, id, ON)", "Activates the behaviour id, for instance %0.", "Set(B, 2, ON)"),
                helpLine("Set(B, id, OFF)", "Inactivates the behaviour id, for instance %0.", "Set(B, 2, OFF)"),
                helpLine("Set(M, id, ON)", "Activates the simulation modifier id, for instance %0.", "Set(M, 0, ON)"),
                helpLine("Set(M, id, OFF)", "Inactivates the simulation modifier id, for instance %0.", "Set(M, 0, OFF)"),
                helpLine("SetBoundary(ObjectType, [id,] Boundary, Mode[, valeur])", "Change une paroi pendant la course. ObjectType : An agent, B comportement, F champ ; Boundary : L, R, U, D ; Mode : N fermée, T torique, D Dirichlet (champs, suivi de la valeur imposée). Sans identifiant, la paroi vaut pour tous les éléments de la famille — et non pour l'élément 0"),
                helpLine("Set(F, id, ON|OFF)", "Freezes the field id (OFF): it keeps its values and stops producing, diffusing and decaying; ON resumes it where it stopped, for instance %0.", "Set(F, 1, OFF) / Set(F, 1, ON)"),
                helpLine("Set(G, id, ON|OFF)", "Allume ou éteint une géométrie : éteinte, ses cases reviennent au domaine et ses voisins redeviennent accessibles, par exemple %0.", "Set(G, 0, OFF) / Set(G, 0, ON)"),
                helpLine("Set(X, id, ON|OFF)", "Allume ou éteint un export de données : éteint, il n'ajoute plus de ligne à son historique, par exemple %0.", "Set(X, 0, OFF) / Set(X, 0, ON)"),
                helpLine("WriteExport(id)", "Écrit le CSV de l'export id avec l'historique collecté jusqu'à ce pas, dans le dossier de travail ou en téléchargement, par exemple %0.", "WriteExport(0)"),
                helpLine("IsActive(X, id)", "1 quand l'export id est actif, 0 sinon."),
                helpLine("SetBoundary(G, id, champ, Mode[, valeur])", "Change l'état d'un champ (ou de tous, champ = -1) sur la géométrie id : Mode N (aucun flux), T (transparent) ou D avec sa valeur, par exemple %0. L'effet vaut au pas suivant et le rewind l'efface.", "SetBoundary(G, 0, 1, D, 0.5)"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle("Actions sur les propriétés"),
        p("Un modificateur peut aussi passer une propriété d'un agent à un autre : la lecture vise un réactif, l'écriture un produit."),
        Table(
            body = listOf(
                helpLine("get(\"poids\", reactive(2))", "Lit le réactif 2"),
                helpLine("set(\"poids\", product(1), 5)", "Écrit sur le produit 1"),
                helpLine("copy(\"poids\", reactive(2), product(1))", "Le produit 1 reçoit la valeur du réactif 2"),
                helpLine("transfer / add / sub", "Mêmes adresses, toujours du réactif vers le produit"),
                helpLine("Numérotation", "product(1) = produit principal, product(2) = produit de la première ligne de réaction ; created(n) = n-ième agent créé par AddProduct"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle(page.i18n("State tests")),
        p(page.i18n("The tests whose name begins with Is (IsBehaviourActive, IsModifierActive, IsToricSelectionOn, IsVisible…) test the state of the simulation: they are written in the Condition of the modifier, never here. An actions formula that calls one of them is refused.")),
        p("Une action de case — AddProduct(id, dx, dy), Remove, Move, SetField, AddField, ClearField — et une opération de propriété — set, copy, transfer, add, sub — sont refusées ici : un modificateur n'a pas de case, il n'a que des coordonnées absolues."),
        p(page.i18n("The identifiers are those displayed in the explorer, after the name: name (id). Arguments can be expressions built on the condition functions.")),
        p(page.i18n("fill is written after the other arguments, as the literal true or false: AddAgent(rect, 0, 1, 10, 0, 0, 9, 9, false) draws the border of the rectangle and EraseAgent(circle, 0, 50, 50, 10, false) erases the ring of the disc. Omitting it means true, the solid shape, so a formula written before the flag existed keeps its meaning.")),
        p(page.i18n("AddAgent draws its positions among the empty cells of the zone: asking for more agents than there are free cells adds only the free ones.")),
        p(page.i18n("The former shape names (AddRect, AddCircle, DrawLine, EraseRect, EraseCircle, Erase) and Within are no longer accepted: they were replaced by AddAgent, EraseAgent, AddSensor and EraseSensor with an explicit shape word and world id.")),
        p("La forme world désigne tout le monde (fill vrai, défaut) ou son contour (fill faux). L'id du monde vaut 0 ; l'écrire est facultatif pour la seule forme world, obligatoire pour rect, circle, line et point."),
        p(page.i18n("The rectangle and the circle are the same shapes as in the drawing bar: the Fill ? switch of the bar traces them solid or outlined, with the same functions as the meta-actions.")),
        SubTitle(page.i18n("Grid commands")),
        Table(
            body = listOf(
                helpLine("Show(id)", "Makes the agents of type id visible again in the simulation view, like the Show ? switch of the explorer, for instance %0.", "Show(1)"),
                helpLine("Hide(id)", "Hides the agents of type id in the simulation view, without touching the simulation, for instance %0.", "Hide(1)"),
                helpLine("Select(x1, y1, x2, y2)", "Selects the rectangle between the two corners, in any order, like Shift + drag, for instance %0.", "Select(10, 10, 20, 20)"),
                helpLine("Copy()", "Copies the visible agents of the selection into the clipboard, for instance %0.", "Copy()"),
                helpLine("Cut()", "Copies the visible agents of the selection into the clipboard, then erases them from the grid, for instance %0.", "Cut()"),
                helpLine("Paste(x, y, overwrite)", "Pastes the clipboard with (x, y) as its top-left corner; overwrite is true (replace) or false (keep), for instance %0.", "Paste(10, 10, false)"),
                helpLine("FlushSelection()", "Empties the memory: the copied or cut selection is forgotten and nothing is left to paste. The grid is not modified, and the selection rectangle is dropped as well, for instance %0.", "FlushSelection()"),
                helpLine("Unselect()", "Drops the selection rectangle without touching the grid or the memory: it does only that, for instance %0.", "Unselect()"),
                helpLine("EraseSelection()", "Erases the visible agents of the selection from the grid, then drops the selection rectangle, for instance %0.", "EraseSelection()"),
                helpLine("PasteAndFlush(x, y, overwrite)", "Pastes the clipboard with (x, y) as its top-left corner, then empties the memory and drops the selection rectangle, for instance %0.", "PasteAndFlush(10, 10, true)"),
                helpLine("Rotate(N)", "Turns the clipboard N quarter turns clockwise (negative: counter-clockwise), for instance %0.", "Rotate(1)"),
                helpLine("FlipX()", "Mirrors the clipboard left/right, for instance %0.", "FlipX()"),
                helpLine("FlipY()", "Mirrors the clipboard top/bottom, for instance %0.", "FlipY()"),
                helpLine("AllowToricSelection(enabled)", "Turns the Toric ? switch of the edit bar on (true) or off (false), like the switch itself, for instance %0.", "AllowToricSelection(true)"),
                helpLine("AllowOverwriting(enabled)", "Turns the Overwrite ? switch of the edit bar on (true) or off (false), like the switch itself, for instance %0.", "AllowOverwriting(true)"),
                helpLine("DisplayProperty(name|None)", "Chooses the property encoded in the agents' saturation, or None for none, for instance %0.", "DisplayProperty(\"cyclin\") / DisplayProperty(None)"),
                helpLine("DisplayMask(id|None|All)", "Overlays the mask of measure id (None: none, All: every measure), for instance %0.", "DisplayMask(0) / DisplayMask(None) / DisplayMask(All)"),
                helpLine("DisplayGeometry(id|None|All)", "Overlays the boundary cells of geometry id (None: none, All: every geometry), for instance %0.", "DisplayGeometry(0) / DisplayGeometry(All)"),
                helpLine("DisplayRender(enabled[, palette])", "Switches the normalized field rendering on (true) or off (false); palette is Viridis, Magma, Inferno or Greyscale (omitted: keep the current palette), for instance %0.", "DisplayRender(true, \"Inferno\") / DisplayRender(false)"),
            ),
            fullWidth = true, striped = true
        ),
        p(page.i18n("The grid commands work on the current selection and on the clipboard of the simulation view, not on a cell. They s'exécutent pendant la phase des modificateurs, dans l'ordre de la formule : une sélection ou un presse-papiers construit par un modificateur sert aussitôt à la commande suivante, et reste ensuite utilisable à la main. Copy, Cut, Paste, PasteAndFlush, Rotate, FlipX and FlipY are ignored when the selection or the clipboard they need is empty. Four commands end an operation and drop the selection rectangle as well: EraseSelection() destroys the agents of the selected zone, then deselects; FlushSelection() empties the memory, so the copied or cut selection is forgotten, and deselects; PasteAndFlush() pastes, then empties the memory and deselects. Unselect() does only that: it drops the rectangle, without touching the grid or the memory.")),
        p(page.i18n("Paste and PasteAndFlush follow the Toric ? switch of the edit bar: on, the cells that overflow the grid are folded on the opposite side (coordinates wrapped modulo the width and the height), so Paste(-10, 10, true) brings back on the right what comes out on the left; off, the cells outside the grid are lost.")),
        SubTitle(page.i18n("Sensors")),
        p("Les capteurs d'une mesure se dessinent aussi depuis un modificateur avec AddSensor et EraseSensor : après le mot de forme vient l'id du monde (0), puis celui de la mesure. Pour la seule forme world l'id du monde est facultatif : AddSensor(world, sensor, N). Les commandes de sélection et de presse-papiers capteur sont explicites : SelectSensor, CopySensor, CutSensor, EraseSelectionSensor, FlushSelectionSensor, UnselectSensor, PasteSensor, PasteAndFlushSensor. Un seul presse-papiers : ce qui est copié dans un monde se colle dans l'autre."),
        Table(
            body = listOf(
                helpLine("AddSensor(rect, id, sensor, N, x1, y1, x2, y2[, fill])", "Tire au hasard N capteurs élémentaires dans le rectangle de la mesure sensor ; fill faux : le bord seul, par exemple %0.", "AddSensor(rect, 0, 0, 10, 0, 0, 9, 9)"),
                helpLine("AddSensor(circle, id, sensor, N, x, y, r[, fill])", "Idem dans le disque centré sur (x, y), par exemple %0.", "AddSensor(circle, 0, 0, 10, 50, 50, 8)"),
                helpLine("AddSensor(line, id, sensor, N, x1, y1, x2, y2)", "Tire jusqu'à N capteurs sur la ligne de (x1, y1) à (x2, y2), par exemple %0.", "AddSensor(line, 0, 0, 100, 0, 0, 99, 99)"),
                helpLine("AddSensor(point, id, sensor, x, y)", "Ajoute un capteur sur la case (x, y), par exemple %0.", "AddSensor(point, 0, 0, 5, 5)"),
                helpLine("AddSensor(world, [id,] sensor, N[, fill])", "Ajoute N capteurs dans tout le monde (ou son contour si fill faux), par exemple %0.", "AddSensor(world, 0, 100)"),
                helpLine("EraseSensor(rect|circle|line|point, id, [sensor,] ...[, fill])", "Gomme une zone du masque ; sans sensor : toutes les mesures, par exemple %0.", "EraseSensor(rect, 0, 0, 0, 0, 9, 9)"),
                helpLine("EraseSensor(world, [id,] sensor[, fill])", "Vide le masque de la mesure sensor (ou son contour si fill faux), par exemple %0.", "EraseSensor(world, 0, 0)"),
                helpLine("SelectSensor(x1, y1, x2, y2)\nCopySensor()\nCutSensor()\nEraseSelectionSensor()\nFlushSelectionSensor()\nUnselectSensor()", "Sélection et presse-papiers des capteurs, explicites et sans portée Within.", "SelectSensor(0, 0, 20, 20); CopySensor()"),
                helpLine("PasteSensor(sensor, x, y, overwrite)\nPasteAndFlushSensor(sensor, x, y, overwrite)", "Colle les cases du presse-papiers dans le masque de la mesure sensor, par exemple %0.", "PasteSensor(0, 10, 10, true)"),
                helpLine("AsAgent(type, Paste(x, y, overwrite))", "Colle le presse-papiers en agents du type donné — par exemple des capteurs copiés — par exemple %0.", "SelectSensor(0, 0, 20, 20); CopySensor(); AsAgent(1, Paste(10, 10, true))"),
                helpLine("Set(S, id, ON|OFF)", "Allume ou éteint une mesure : éteinte, elle n'échantillonne plus mais son masque reste éditable, par exemple %0.", "Set(S, 0, OFF) / Set(S, 0, ON)"),
            ),
            fullWidth = true, striped = true
        ),
        p("Un masque édité par un modificateur est visible de l'échantillon du même pas. La liste Mesure de la barre d'affichage de la simulation superpose le masque courant d'une mesure : c'est le seul moyen de voir ce que le modificateur a dessiné.")
    )

    /** Problems of the two formulas, refreshed as they are typed. */
    private val problemsLabel = Label("").apply { root.style.color = "#f14668" }

    private fun problems(): String = buildList {
        validateModifierCondition(data.formula, context.variables)?.let { add("${page.i18n("Condition")}: $it") }
        validateModifierActions(data.actions)?.let { add("${page.i18n("Actions")}: $it") }
    }.joinToString("\n")

    override val container = editorBox(
        page.i18n("Simulation modifier"), "sliders-h",
        HorizontalField(
            Label(page.i18n("Name")),
            nameController.container,
            BField(Control(Label("ID = ${data.id}")))
        ),
        HorizontalField(Label(page.i18n("Description")), descriptionController.container),
        HorizontalField(Label(page.i18n("Probability")), probabilityController.container),
        HorizontalField(Label(page.i18n("Active")), BField(enabledSwitch)),
        HorizontalField(
            Label(page.i18n("Condition")),
            BField(Control(helpButton("Condition of a modifier", listOf(conditionHelp)))),
            formulaController.container
        ),
        HorizontalField(
            Label(page.i18n("Actions")),
            BField(Control(helpButton("Meta-actions", listOf(modifierActionsHelp)))),
            actionsController.container
        ),
        p(page.i18n("The condition and the actions are evaluated once per step, outside any cell: use agent(x, y), ageAt(x, y), count(id, x, y) and field(id, x, y).")),
        problemsLabel
    )

    override fun refresh() {
        nameController.refresh()
        descriptionController.refresh()
        probabilityController.refresh()
        formulaController.refresh()
        actionsController.refresh()
        val text = problems()
        problemsLabel.text = text
        problemsLabel.root.style.display = if (text.isEmpty()) "none" else ""
    }
}
