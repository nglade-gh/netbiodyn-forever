package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.ANY_AGENT
import com.centyllion.model.Behaviour
import com.centyllion.model.GrainModel
import com.centyllion.model.colorToCss
import kotlin.properties.Delegates.observable

class SourceReactiveSelectController(
    index: Int, behaviour: Behaviour, model: GrainModel, val page: BulmaPage,
    var onUpdate: (old: Int, new: Int, controller: SourceReactiveSelectController) -> Unit = { _, _, _ -> }
) : Controller<Int, Pair<Behaviour, GrainModel>, Field> {

    override var data: Int by observable(index) { _, old, new ->
        if (old != new) {
            onUpdate(old, new, this@SourceReactiveSelectController)
            refresh()
        }
    }

    override var context: Pair<Behaviour, GrainModel> by observable(behaviour to model) { _, old, new ->
        if (old != new) {
            dropdown.items = items()
            this@SourceReactiveSelectController.refresh()
        }
    }

    override var readOnly: Boolean by observable(false) { _, old, new ->
        if (old != new) {
            dropdown.disabled = readOnly
        }
    }

    val icon = Icon(indexIcon(data)).apply {
        root.style.color = colorToCss(indexColor(data))
    }

    val dropdown: Dropdown = Dropdown(text = indexLabel(data), icon = icon, rounded = true).apply { items = items() }

    override val container: Field = Field(Control(dropdown))

    private fun item(index: Int): DropdownSimpleItem {
        val grainIcon = Icon(indexIcon(index))
        grainIcon.root.style.color = colorToCss(indexColor(index))
        return DropdownSimpleItem(indexLabel(index), grainIcon) {
            this.data = index
            this.dropdown.toggleDropdown()
        }
    }

    private fun emptyItem() = DropdownSimpleItem(page.i18n("none"), Icon("times-circle")) {
        data = -1
        dropdown.toggleDropdown()
    }

    /**
     * « Predateur [2] » : le numéro écrit entre crochets est celui que prennent `get`, `set`,
     * `copy`… (`n` = numéro de réactif, 1 = agent principal).
     */
    private fun indexLabel(index: Int): String {
        if (index < 0) return page.i18n("none")
        val grainId = grainIdOf(index)
        // un agent « quelconque » n'a pas de type : il se nomme, au lieu de s'appeler « aucun »
        if (grainId == ANY_AGENT) return page.i18n("any agent") + " [${index + 1}]"
        val grain = context.second.grainForId(grainId)
        val name = grain?.let { it.label() } ?: page.i18n("none")
        return "$name [${index + 1}]"
    }

    /** Grain designated by reactive [index] (0 = main reactive), or [ANY_AGENT] / -1. */
    private fun grainIdOf(index: Int) = if (index == 0)
        context.first.mainReactiveId else
        // un comportement sans réaction rendait tout éditeur impossible : index hors liste = -1
        context.first.reaction.getOrNull(index - 1)?.reactiveId ?: -1

    /** A wildcard reactive has no grain: show it distinctly from an empty cell. */
    private fun indexIcon(index: Int) = when {
        index < 0 -> "times-circle"
        grainIdOf(index) == ANY_AGENT -> "asterisk"
        else -> {
            val grain = context.second.grainForId(grainIdOf(index))
            if (grain != null) grain.icon else "times-circle"
        }
    }

    private fun indexColor(index: Int) = when {
        index < 0 -> ""
        grainIdOf(index) == ANY_AGENT -> "#7a7a7a"
        else -> context.second.grainForId(grainIdOf(index))?.color ?: ""
    }

    /**
     * Réactifs réellement disponibles : l'agent principal s'il est défini, puis chaque ligne de
     * réaction qui désigne un agent. Une ligne sans réactif n'offre rien à copier : elle est
     * omise. L'entrée « none » disparaît aussi — une ligne d'héritage n'a de sens qu'avec une
     * source, et elle doublonnait avec un agent de type indéterminé, tous deux étiquetés
     * « aucun ».
     */
    private fun items(): List<DropdownItem> = buildList {
        if (grainIdOf(0) != -1) add(item(0))
        context.first.reaction.forEachIndexed { index, _ ->
            if (grainIdOf(index + 1) != -1) add(item(index + 1))
        }
    }


    override fun refresh() {
        dropdown.text = indexLabel(data)
        icon.icon = indexIcon(data)
        icon.root.style.color = colorToCss(indexColor(data))
    }

}
