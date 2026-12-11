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
        isValid = { validateNumericFormula(it, context.grains.mapTo(mutableSetOf()) { grain -> grain.id }) },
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
        helpLine("count(grainId)", "Number of neighbour agents with the given id (8 adjacent cells)"),
        helpLine("field(id)", "Value of field id at the current cell"),
        helpLine("field(id, dx, dy)", "Value of field id at offset (dx, dy) from the current cell (e.g. 1, 0 = east neighbour)"),
        helpLine("agent(x, y)", "Agent id at position (x, y), -1 if none"),
        helpLine("onAgent(id)", "True when at least one of the eight neighbours holds that grain (the cell itself is not counted)"),
        helpLine("onAgent(id, dx, dy)", "True when the single cell at that offset holds that grain: dx and dy are -1, 0 or 1, (0, 0) being the cell itself"),
        helpLine("hasAnyOf({ids})", "True when at least one of the listed agent types is present among the eight neighbours (the cell itself is not counted)"),
        helpLine("hasAllOf({ids})", "True when all the listed agent types are present among the eight neighbours (the cell itself is not counted)"),
        helpLine("hasOnly({ids})", "True when no agent type other than the listed ones is present among the eight neighbours: the listed ones may be absent or present"),
        helpLine("hasExactly({ids})", "True when the eight neighbours hold exactly the listed agent types, neither more nor fewer"),
        helpLine("{0,1,3}", "Agent type list, e.g. {0,1,3}: accepted only as the argument of the four set predicates. The empty list {} is refused and so is an unknown id. At most 30 types (ids 0 to 29)."),
    )

    val functionsTable = Table(body = helpBody(), fullWidth = true, striped = true)

    val help = Section(
        SubTitle(page.i18n("Formula Parameters")),
        parametersTable,
        SubTitle(page.i18n("Model functions")),
        functionsTable,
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
        HorizontalField(Label(page.i18n("Formula")), BField(Control(formulaHelpButton)), formulaController.container),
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
    }

}
