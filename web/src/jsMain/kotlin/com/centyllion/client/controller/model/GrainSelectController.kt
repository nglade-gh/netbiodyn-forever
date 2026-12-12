package com.centyllion.client.controller.model

import com.centyllion.model.colorToCss
import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.Grain
import kotlin.properties.Delegates.observable

class GrainSelectController(
    grain: Grain?, grains: List<Grain>, val page: BulmaPage, val allowNone: Boolean = true,
    /** Numéro de réactif écrit entre crochets après le nom ([1] pour l'agent principal). */
    val numberLabel: Int? = null,
    var onUpdate: (old: Grain?, new: Grain?, controller: GrainSelectController) -> Unit = { _, _, _ -> }
) : Controller<Grain?, List<Grain>, Field> {

    override var data by observable(grain) { _, old, new ->
        if (old != new) {
            onUpdate(old, new, this@GrainSelectController)
            refresh()
        }
    }

    override var context: List<Grain> by observable(grains) { _, old, new ->
        if (old != new) {
            dropdown.items = items()
            this@GrainSelectController.refresh()
        }
    }

    override var readOnly: Boolean by observable(false) { _, old, new ->
        if (old != new) {
            dropdown.disabled = readOnly
        }
    }

    val icon = Icon(data?.icon ?: "times-circle").apply { root.style.color = colorToCss(data?.color ?: "") }

    val dropdown: Dropdown = Dropdown(
        text = grain?.let { label(it) } ?: page.i18n("none"), icon = icon, rounded = true,
        color = if (!allowNone && grain == null) ElementColor.Danger else ElementColor.None
    ).apply { items = items() }

    override val container: Field = Field(Control(dropdown))

    private fun item(grain: Grain): DropdownSimpleItem {
        val grainIcon = Icon(grain.icon)
        grainIcon.root.style.color = colorToCss(grain.color)
        // dans la liste, le type seul : le numéro est celui du produit de la ligne, il n'a pas
        // de sens répété devant chaque choix
        return DropdownSimpleItem(grain.label(), grainIcon) {
            this.data = grain
            this.dropdown.toggleDropdown()
        }
    }

    /** Nom suivi du numéro de réactif, quand il est connu. */
    private fun label(grain: Grain) = grain.label() + (numberLabel?.let { " [$it]" } ?: "")

    private fun emptyItem() = DropdownSimpleItem(page.i18n("none"), Icon("times-circle")) {
        data = null
        dropdown.toggleDropdown()
    }

    private fun items() =
        context.map { item(it) } + listOfNotNull(if (allowNone) emptyItem() else null)

    override fun refresh() {
        dropdown.text = data?.let { label(it) } ?: page.i18n("none")
        dropdown.color = if (!allowNone && data == null) ElementColor.Danger else ElementColor.None
        icon.icon = data?.icon ?: "times-circle"
        icon.root.style.color = colorToCss(data?.color ?: "")
    }

}
