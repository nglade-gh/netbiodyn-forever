package com.centyllion.client.controller.model

import bulma.*
import bulma.extension.Switch
import com.centyllion.client.controller.utils.EditableStringController
import com.centyllion.client.controller.utils.editableFloatController
import com.centyllion.client.controller.utils.editableIntController
import com.centyllion.client.controller.utils.editorBox
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.*
import kotlin.properties.Delegates.observable
import org.w3c.dom.events.Event
import kotlinx.browser.window
import bulma.Field as BField

class FieldEditController (
    initialData: Field, initialContext: EntityModel, val page: BulmaPage,
    var onUpdate: (old: Field, new: Field, controller: FieldEditController) -> Unit = { _, _, _ -> }
) : Controller<Field, EntityModel, Div> {

    override var data: Field by observable(initialData) { _, old, new ->
        if (old != new) {
            colorController.data = new.color
            nameController.data = new.name
            descriptionController.data = new.description
            speedController.data = "${new.speed}"
            directionController.context = null to new.color
            directionController.data = new.allowedDirection
            halfLifeController.data = halfLifeText(new.halfLife)
            opacityController.data = "${new.opacity}"
            fieldWallsController.data = new.effectiveWalls
            rangeSelect.selectedIndex = FieldRange.entries.indexOf(new.range)
            signSelect.selectedIndex = FieldSignConstraint.entries.indexOf(new.sign)
            onUpdate(old, new, this@FieldEditController)
        }
        refresh()
    }

    override var context: EntityModel by observable(initialContext) { _, old, new ->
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
            rangeSelect.disabled = new
            signSelect.disabled = new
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
        page.appContext.locale, data.speed, page.i18n("Diffusion"), 0f, 1f
    ) { _, new, _ -> this.data = this.data.copy(speed = new) }

    val directionController = DirectionController(data.allowedDirection, null to data.color)
    { _, new, _ -> this.data = this.data.copy(allowedDirection = new) }

    private fun halfLifeText(value: Int): String = if (value == 0) "∞" else value.toString()

    val halfLifeController = EditableStringController(
        initialData = halfLifeText(data.halfLife),
        placeHolder = page.i18n("Half-life"),
        columns = 5,
        isValid = { value ->
            val text = value.trim()
            when {
                text == "∞" || text.equals("inf", ignoreCase = true) -> null
                text.toIntOrNull()?.let { it >= 0 } == true -> null
                else -> page.i18n("Half-life must be positive or zero")
            }
        },
        onUpdate = { _, new, _ ->
            val text = new.trim()
            val value = if (text == "∞" || text.equals("inf", ignoreCase = true)) 0 else text.toIntOrNull() ?: 0
            if (value != this.data.halfLife) this.data = this.data.copy(halfLife = value)
        }
    )

    val rangeSelect = Select(
        FieldRange.entries.map { Option(page.i18n(fieldRangeLabelKey(it)), it.name) },
        rounded = true,
        selectedIndex = FieldRange.entries.indexOf(data.range)
    ) { _: Event, selected: List<Option> ->
        val chosen = FieldRange.entries.firstOrNull { it.name == selected.firstOrNull()?.value } ?: return@Select
        if (chosen != data.range) this.data = this.data.copy(range = chosen)
    }

    val signSelect = Select(
        FieldSignConstraint.entries.map { Option(page.i18n(fieldSignLabelKey(it)), it.name) },
        rounded = true,
        selectedIndex = FieldSignConstraint.entries.indexOf(data.sign)
    ) { _: Event, selected: List<Option> ->
        val chosen = FieldSignConstraint.entries.firstOrNull { it.name == selected.firstOrNull()?.value } ?: return@Select
        if (chosen != data.sign) this.data = this.data.copy(sign = chosen)
    }

    private fun fieldRangeLabelKey(range: FieldRange): String = when (range) {
        FieldRange.UNIT -> "Unit interval"
        FieldRange.SYMMETRIC -> "Symmetric interval"
        FieldRange.FREE -> "Free"
    }

    private fun fieldSignLabelKey(sign: FieldSignConstraint): String = when (sign) {
        FieldSignConstraint.NONE -> "None"
        FieldSignConstraint.NON_NEGATIVE -> "Non-negative"
        FieldSignConstraint.POSITIVE -> "Strictly positive"
        FieldSignConstraint.NON_POSITIVE -> "Non-positive"
        FieldSignConstraint.NEGATIVE -> "Strictly negative"
    }

    /** Opacity of the field rendering, in percent. */
    val opacityController = editableIntController(
        page.appContext.locale, data.opacity, page.i18n("Opacity"), 0, 100
    ) { _, new, _ -> this.data = this.data.copy(opacity = new.coerceIn(0, 100)) }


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
        HorizontalField(Label(page.i18n("Diffusion")),
            speedController.container,
            BField(Control(directionController)),
        ),
        HorizontalField(Label(page.i18n("Domain")),
            BField(Control(rangeSelect)),
            BField(Control(signSelect)),
        ),
        fieldWallsController.container,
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
        rangeSelect.selectedIndex = FieldRange.entries.indexOf(data.range)
        signSelect.selectedIndex = FieldSignConstraint.entries.indexOf(data.sign)
    }

}
