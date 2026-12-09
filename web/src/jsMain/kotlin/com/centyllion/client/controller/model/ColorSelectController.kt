package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.controller.utils.hsvToHex
import com.centyllion.model.colorNames
import kotlin.properties.Delegates.observable

class ColorSelectController(
    color: String,
    var onUpdate: (old: String, new: String, controller: ColorSelectController) -> Unit = { _, _, _ -> }
) : NoContextController<String, Dropdown>() {

    override var data by observable(color) { _, old, new ->
        if (old != new) {
            onUpdate(old, new, this@ColorSelectController)
            refresh()
        }
    }

    override var readOnly: Boolean by observable(false) { _, old, new ->
        if (old != new) {
            container.disabled = readOnly
        }
    }

    val icon = Icon("circle").apply {
        root.style.color = color
    }

    val search = Input(placeholder = "Search", rounded = true) { _, filter ->
        colorColumns.columns = colorNames.keys.filter { it.contains(filter, true) }.map { column(it) }
    }

    val colorColumns = Columns(gapless = true, multiline = true, mobile = true)

    /**
     * Bandeau HSV : la teinte va de 0 à 360° en abscisse, la valeur (luminosité) de 1.0 en haut à
     * 0.3 en bas — les teintes plus sombres sont écartées. La saturation vaut 1 : la couleur
     * obtenue est pleine, c'est la simulation qui peut la désaturer selon une propriété.
     */
    val gradient = Div().apply {
        root.style.width = "100%"
        root.style.height = "7rem"
        root.style.borderRadius = "4px"
        root.style.border = "1px solid rgba(0,0,0,0.2)"
        root.style.cursor = "crosshair"
        root.style.marginBottom = "0.5rem"
        // valeur : un voile noir croissant de 0 à 70 % (1.0 en haut, 0.3 en bas)
        // teinte : rouge, jaune, vert, cyan, bleu, magenta, rouge
        root.style.backgroundImage = "linear-gradient(to bottom, rgba(0,0,0,0) 0%, rgba(0,0,0,0.7) 100%), " +
            "linear-gradient(to right, #ff0000 0%, #ffff00 16.6%, #00ff00 33.3%, #00ffff 50%, " +
            "#0000ff 66.6%, #ff00ff 83.3%, #ff0000 100%)"
        root.onclick = { event ->
            val bounds = root.getBoundingClientRect()
            val x = event.clientX - bounds.left
            val y = event.clientY - bounds.top
            val hue = (x / bounds.width) * 360.0
            val value = 1.0 - 0.7 * (y / bounds.height)
            this@ColorSelectController.data = hsvToHex(hue, 1.0, value.coerceIn(0.3, 1.0))
        }
    }

    private val gradientCaption = Value("Teinte →, valeur de 1.0 (haut) à 0.3 (bas)")

    override val container = Dropdown(
        DropdownContentItem(gradient),
        DropdownContentItem(gradientCaption),
        DropdownContentItem(Field(Control(search, Icon("search")))),
        DropdownContentItem(colorColumns),
        icon = icon, rounded = true, menuWidth = "30rem"
    ) {
        // only append colors when clicked
        if (colorColumns.columns.isEmpty()) colorColumns.columns = colorNames.keys.map { column(it) }
    }

    private fun column(color: String): Column {
        val colorIcon = Icon("").apply {
            root.style.backgroundColor = color
            root.style.border = "black solid 0.1rem"
            root.style.borderRadius = "50%"
        }
        colorIcon.root.style.color = color
        val item = DropdownSimpleItem("", colorIcon) {
            this.data = color
            this.container.toggleDropdown()
        }
        return Column(item, size = ColumnSize.S1, mobileSize = ColumnSize.S2)
    }

    override fun refresh() {
        icon.root.style.color = data
    }
}
