package com.centyllion.client.controller.model

import bulma.*
import bulma.extension.Switch
import com.centyllion.client.controller.utils.EditableStringController
import com.centyllion.client.controller.utils.formulaStringController
import com.centyllion.client.controller.utils.editableFloatController
import com.centyllion.client.controller.utils.editableIntController
import com.centyllion.client.controller.utils.editorBox
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.*
import kotlin.properties.Delegates.observable
import bulma.Field as BField

class FieldEditController (
    initialData: Field, initialContext: GrainModel, val page: BulmaPage,
    var onUpdate: (old: Field, new: Field, controller: FieldEditController) -> Unit = { _, _, _ -> }
) : Controller<Field, GrainModel, Div> {

    override var data: Field by observable(initialData) { _, old, new ->
        if (old != new) {
            colorController.data = new.color
            nameController.data = new.name
            descriptionController.data = new.description
            speedController.data = "${new.speed}"
            directionController.context = null to new.color
            directionController.data = new.allowedDirection
            halfLifeController.data = "${new.halfLife}"
            opacityController.data = "${new.opacity}"
            formulaController.data = new.formula
            fieldWallsController.data = new.effectiveWalls
            onUpdate(old, new, this@FieldEditController)
        }
        refresh()
    }

    override var context: GrainModel by observable(initialContext) { _, old, new ->
        if (old != new) {
            refresh()
        }
    }

    override var readOnly: Boolean by observable(false) { _, old, new ->
        if (old != new) {
            colorController.readOnly = new
            invisibleCheckbox.disabled = new
            fieldWallsController.readOnly = new
            nameController.readOnly = new
            descriptionController.readOnly = new
            speedController.readOnly = new
            directionController.readOnly = new
            halfLifeController.readOnly = new
            opacityController.readOnly = new
            formulaController.readOnly = new
        }
    }

    val colorController = ColorSelectController(data.color) { _, new, _ ->
        data = data.copy(color = new)
    }

    val invisibleCheckbox = Switch(
        page.i18n("Invisible"), rounded = true, outlined = true,
        size = Size.Small, color = ElementColor.Info, checked = data.invisible
    ) { _, new -> data = data.copy(invisible = new) }

    /**
     * Parois du champ : Neumann, torique ou Dirichlet, paroi par paroi. Le booléen `toric` du
     * modèle reste tenu à jour (vrai quand les quatre parois bouclent) pour que les versions
     * antérieures de NetBioDyn relisent le fichier comme avant.
     */
    val fieldWallsController = FieldWallsController(data.effectiveWalls, page) { _, new ->
        data = data.copy(walls = new, toric = new.isAllToric)
    }

    val nameController = EditableStringController(data.name, page.i18n("Name"), columns = 8) { _, new, _ ->
        data = data.copy(name = new)
    }

    val descriptionController = EditableStringController(data.description, page.i18n("Description"), columns = 40) { _, new, _ ->
        data = data.copy(description = new)
    }

    val speedController = editableFloatController(
        page.appContext.locale, data.speed, page.i18n("Speed"), 0f, 1f
    ) { _, new, _ -> this.data = this.data.copy(speed = new) }

    val directionController = DirectionController(data.allowedDirection, null to data.color)
    { _, new, _ -> this.data = this.data.copy(allowedDirection = new) }

    val halfLifeController = editableIntController(
        page.appContext.locale, data.halfLife, page.i18n("Half-life"), 0
    ) { _, new, _ -> this.data = this.data.copy(halfLife = new) }

    /** Opacity of the field rendering, in percent. */
    val opacityController = editableIntController(
        page.appContext.locale, data.opacity, page.i18n("Opacity"), 0, 100
    ) { _, new, _ -> this.data = this.data.copy(opacity = new.coerceIn(0, 100)) }


    val formulaController = formulaStringController(
        initialData = data.formula,
        placeHolder = page.i18n("Formula"),
        isValid = { validateNumericFormula(it, context.grains.mapTo(mutableSetOf()) { grain -> grain.id }, context.variables) },
        onUpdate =  { _, new, _ ->
            data = data.copy(formula = new)
        }
    )
    fun helpLine(name: String, description: String, vararg items: Any) = TableRow(
        TableCell(name).apply { root.classList.add("has-text-weight-bold") },
        TableCell(page.i18n(description, *items)),
    )

    val parametersTable = Table(
        body = listOf(
            helpLine("step", "Current simulation step"),
            helpLine("x", "Slot x position"),
            helpLine("y", "Slot y position"),
            helpLine("current", "Current field value (value if no formula is provided)"),
        ),
        fullWidth = true,
        striped = true
    )

    fun helpBody() = listOf(
        helpLine("count(agentId)", "Number of neighbour agents with the given id (8 adjacent cells)"),
        helpLine("field(id)", "Value of field id at the current cell"),
        helpLine("field(id, dx, dy)", "Value of field id at offset (dx, dy) from the current cell (e.g. 1, 0 = east neighbour)"),
        helpLine("agent(x, y)", "Agent id at position (x, y), -1 if none"),
        helpLine("onAgent(id)", "True when at least one of the eight neighbours holds that agent (the cell itself is not counted)"),
        helpLine("onAgent(id, dx, dy)", "True when the single cell at that offset holds that agent: dx and dy are -1, 0 or 1, (0, 0) being the cell itself"),
        helpLine("hasAnyOf({ids})", "True when at least one of the listed agent types is present among the eight neighbours (the cell itself is not counted)"),
        helpLine("hasAllOf({ids})", "True when all the listed agent types are present among the eight neighbours (the cell itself is not counted)"),
        helpLine("hasOnly({ids})", "True when no agent type other than the listed ones is present among the eight neighbours: the listed ones may be absent or present"),
        helpLine("hasExactly({ids})", "True when the eight neighbours hold exactly the listed agent types, neither more nor fewer"),
        helpLine("{0,1,3}", "Agent type list, e.g. {0,1,3}: accepted only as the argument of the four set predicates. The empty list {} is refused and so is an unknown id. At most 30 types (ids 0 to 29)."),
        helpLine("get(\"masse\")", "Value of a property of the agent on the current cell"),
        helpLine("get(P, \"nom\")", "Value of a global variable declared in the Variables tab; the name may be written without quotes: get(P, vitesse)"),
        helpLine("m + n, m * v, transpose(m), det(m)", "Matrix arithmetic on inside matrices: sum and difference, product by a matrix or a vector, transpose and determinant (also inverse, scalar product in both directions)"),
        helpLine("n is the reactive number", "In get, set, copy, transfer, add and sub, n is the reactive number: 1 is the main agent, 2 and more are the neighbours of the reaction — the very number the reactive lists write in brackets, as in Predateur [2]"),
        helpLine("get(\"masse\", 2)", "Value of the property on reactive 2"),
        helpLine("get(\"masse\", dx, dy)", "Value of a property of the agent at that offset (dx and dy are -1, 0 or 1)"),
        helpLine("age(n)", "Age of a reactive: 1 is the main agent, 2 and more are the neighbours"),
        helpLine("ageAt(dx, dy)", "Age of the agent at that offset"),
        helpLine("countEmpty()", "Number of empty cells among the eight neighbours"),
    )

    val functionsTable = Table(body = helpBody(), fullWidth = true, striped = true)

    val propertyActionsTable = Table(
        body = listOf(
            helpLine("copy(\"masse\", reactive(2), product(1))", "Product 1 receives the value of reactive 2"),
            helpLine("set(\"masse\", product(1), 5)", "Writes 5 on product 1; created(1) is the first agent added by Add"),
            helpLine("transfer(\"masse\", reactive(2), product(1))", "Same, and reactive 2 goes back to its default value"),
            helpLine("add(\"masse\", reactive(2), product(1)) / sub(…)", "Product 1 receives its value plus, or minus, the value of reactive 2"),
            helpLine("Reading and writing are separate", "get reads reactives only (get(\"masse\", reactive(2))); set, copy, transfer, add and sub write products only (product(1)) or an agent created by AddProduct(created(1)). Writing on a reactive or reading a product is refused."),
            helpLine("copy(\"masse\", dx1, dy1, dx2, dy2)", "Same actions with offsets instead of reactives: from (dx1, dy1) to (dx2, dy2)"),
            helpLine("set(\"masse\", 2, 5)", "Writes a value on a reactive: set(property, reactive, value)"),
            helpLine("set(\"masse\", 1, 0, 5)", "Writes a value at an offset: set(property, dx, dy, value)"),
            helpLine("Actions are separated by ;", "Actions of a behaviour are written on one line, separated by a semicolon: AddProduct(0, 1, 0); set(\"masse\", 1, 2)"),
        ),
        fullWidth = true, striped = true
    )

    val metaActionsTable = Table(
        body = listOf(
            helpLine("Set(B|M|F|S|G, id, ON|OFF)", "Switches a behaviour, a modifier, a field, a sensor or a geometry on or off (simulation modifier only)"),
            helpLine("SetBoundary(ObjectType, [id,] Boundary, Mode[, valeur])", "Changes a wall during the run. ObjectType: An agent, B behaviour, F field; Boundary: L, R, U, D; Mode: N closed, T toric, D Dirichlet (fields, followed by the imposed value). Without an identifier the wall applies to every element of the family — not to element 0"),
            helpLine("SetBoundary(G, id, champ, Mode[, valeur])", "Changes the state of a field (or of all, field = -1) on geometry id: Mode N (no flux), T (transparent) or D with its value"),
            helpLine("GetBoundaryType(ObjectType, id, Boundary)", "0 closed, 1 toric, 2 Dirichlet — state test, modifier condition only"),
            helpLine("GetBoundaryValue(Boundary, id)", "Imposed value of that wall of a field, 0 when the wall is not of Dirichlet"),
            helpLine("IsActive(B|M|F|S|G|X, id)", "1 when that behaviour, modifier, field, sensor, geometry or export is active"),
            helpLine("IsVisible(id), IsToricSelectionOn(), IsOverwritingOn()", "State tests of the view"),
            helpLine("Pause(), Pause(t), RunOneStep, RunNStep(n), Rewind, Restart", "Control of the run"),
            helpLine("Capture(), AddRect, AddCircle, EraseRect, EraseCircle, DrawLine", "Capture and drawing on the grid"),
            helpLine("Select, Cut, Copy, Paste, Unselect, Hide, Show", "Commandes de sélection et de presse-papier de la barre d'édition"),
            helpLine("EraseSelection, FlushSelection, PasteAndFlush", "Efface la sélection, vide le presse-papier, colle puis le vide"),
            helpLine("Rotate, FlipX, FlipY", "Fait tourner le presse-papier d'un quart de tour, le retourne"),
            helpLine("AllowToricSelection, AllowOverwriting", "Règle les deux interrupteurs « Torique ? » et « Écraser ? » de la barre"),
        ),
        fullWidth = true, striped = true
    )

    val help = Section(
        SubTitle(page.i18n("Formula Parameters")),
        parametersTable,
        SubTitle(page.i18n("Model functions")),
        functionsTable,
        p("Autorisé dans une formule de champ : step, x, y, current, count(agentId), count({ids}), field(id), field(id, dx, dy), agent(x, y), ageAt(x, y), onAgent et les quatre prédicats d'ensemble, les opérateurs et fonctions mathématiques."),
        p("Interdit ici : get(\"masse\", reactive(n)) et age(n) — il n'y a pas d'agent, donc pas de réactif ; les tests d'état Is* et GetBoundary* — réservés à la condition d'un modificateur."),
        SubTitle(page.i18n("Properties and their actions")),
        propertyActionsTable,
        SubTitle(page.i18n("Meta-actions (simulation modifiers)")),
        metaActionsTable,
        SubTitle(page.i18n("Operators and functions")),
        Table(
            body = listOf(
                helpLine("+, -, *, /", "Mathematical operators"),
                helpLine("%", "Modulo: returns the remainder of a division, after one number is divided by another"),
                helpLine("^", "Exponentiation: a^b means a raised to the power of b"),
                helpLine("&&, ||, !", "Logical 'and', 'or', 'not' operators"),
                helpLine("==, !=", "Equality operators"),
                helpLine("<, >, <=, >=", "Comparison operators"),
                helpLine("a ? b : c", "If else ternary operator"),
                helpLine("pi, e", "PI and E constants"),
                helpLine("abs(x)", "Absolute value"),
                helpLine("cos(x), sin(x), tan(x)", "Trigonometry functions (also asin, acos, atan)"),
                helpLine("floor(x), ceil(x), round(x)", "Floor, ceil and round functions"),
                helpLine("ln(x), log(x, base)", "Logarithmic functions"),
                helpLine("min(a1, ..., an), max(a1, ..., an)", "Min and max functions"),
                helpLine("v * 2, 2 * v, v + w, v - w", "Vector arithmetic: a vector multiplied by a number, added to or subtracted from a vector of the same size. v * w is refused: use dot or cross"),
                helpLine("dot(a, b)", "Scalar product of two vectors: a1*b1 + a2*b2 (+ a3*b3), a number"),
                helpLine("cross(a, b)", "Vector product of two three-component vectors: (a2*b3-a3*b2, a3*b1-a1*b3, a1*b2-a2*b1)"),
                helpLine("+, add(a, b)", "Numbers: sum. As soon as a string is involved: concatenation — « a » + 1 gives « a1 », add(« a », 1) the same"),
                helpLine("and(a, b), or(a, b), xor(a, b), not(a)", "Logical functions on booleans. The operators && and || exist, but not xor: xor(a, b) is the exclusive or"),
                helpLine("subStr(text, start[, length]), extract(…)", "Extracts a substring. start is 1-based, as in R: subStr(\"abcdef\", 2, 3) gives « bcd »; without length, up to the end"),
                helpLine("insert(text, position, added)", "Inserts added at position, 1-based: insert(\"abc\", 2, \"XY\") gives « aXYbc »"),
                helpLine("length(text)", "Number of characters of the text"),
                helpLine("text[i]", "i-th character of the text, 1-based; out of range gives an empty text. Works on any text expression: get(\"code\", reactive(1))[2], subStr(…)[3]"),
                helpLine("asNumeric(text[, encoding]), as.numeric(…)", "Converts a text to a number. Encodings: \"parse\" (the whole text must be a number, default), \"prefix\" (the leading number, 0 when none), \"hash\" (deterministic value in [0, 1): colour agents by a text property), \"length\" (number of characters)"),
            ),
            fullWidth = true, striped = true
        )
    )

    val formulaHelpButton = Button(
        page.i18n("Help"), size = Size.Small, color = ElementColor.Info
    ) {
        page.modalDialog(
            page.i18n("Formula"),
            listOf(help),
            Button(page.i18n("Close"), color = ElementColor.Primary) {}
        )
    }

    /** Systèmes qui pilotent ce champ : leur formule intégrée est alors ignorée. */
    private fun drivingSystems(): List<EquationSystem> =
        context.equationSystems.filter { system ->
            system.enabled &&
                (system.kind == SYSTEM_KIND_FIELD || system.kind == SYSTEM_KIND_KERNEL) &&
                data.id in system.targetFieldIds(context)
        }

    val formulaDrivenLabel = Label("").apply {
        root.classList.add("has-text-grey", "is-italic")
    }

    val formulaLine = HorizontalField(
        Label(page.i18n("Formula")), BField(Control(formulaHelpButton)), formulaController.container
    )

    val formulaDrivenLine = HorizontalField(
        Label(page.i18n("Formula")), BField(formulaDrivenLabel)
    )

    private fun refreshFormulaAvailability() {
        val systems = drivingSystems()
        formulaLine.hidden = systems.isNotEmpty()
        formulaDrivenLine.hidden = systems.isEmpty()
        if (systems.isNotEmpty()) {
            val names = systems.joinToString(", ") { it.name.ifBlank { "?" } }
            formulaDrivenLabel.root.textContent = page.i18n(
                "This field is driven by equation system(s) %0: its formula is ignored.", names
            )
        }
    }

    init {
        refreshFormulaAvailability()
    }

    override val container = editorBox(page.i18n("Field"), fieldIcon,
        HorizontalField(
            Label(page.i18n("Name")),
            nameController.container,
            BField(Control(Label("ID = ${data.id}")))
        ),
        HorizontalField(
            Label(page.i18n("Display")),
            BField(
                Control(colorController.container),
                addons = true
            ),
            BField(invisibleCheckbox)
        ),
        HorizontalField(Label(page.i18n("Description")), descriptionController.container),
        HorizontalField(Label(page.i18n("Half-life")), halfLifeController.container),
        HorizontalField(Label(page.i18n("Movement")),
            BField(Control(Value(page.i18n("Speed"))), speedController.container, grouped = true),
            BField(Control(directionController)),
        ),
        fieldWallsController.container,
        formulaLine,
        formulaDrivenLine,
        // blue separator: the settings below it only affect the display
        Div(classes = "field").apply {
            root.style.borderTop = "2px solid #3273dc"
            root.style.marginTop = "0.9rem"
            root.style.marginBottom = "0.7rem"
        },
        HorizontalField(
            Label(page.i18n("Opacity") + " (%)"),
            opacityController.container
        )
    )

    override fun refresh() {
        colorController.refresh()
        nameController.refresh()
        descriptionController.refresh()
        speedController.refresh()
        directionController.refresh()
        halfLifeController.refresh()
        opacityController.refresh()
        formulaController.refresh()
        refreshFormulaAvailability()
    }

}
