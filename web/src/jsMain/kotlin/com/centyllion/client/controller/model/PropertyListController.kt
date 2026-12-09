package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.controller.utils.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.AgentProperty
import com.centyllion.model.PropertyType
import com.centyllion.model.defaultError
import com.centyllion.model.isPropertyName
import org.w3c.dom.events.Event

/**
 * Éditeur de la liste des propriétés d'un type d'agent.
 *
 * Une ligne par propriété : le nom, le type (menu déroulant), la valeur par défaut, et une croix
 * de suppression. Le bouton « + » ajoute une propriété `double` valant `0`.
 *
 * La liste est réécrite à chaque modification ([onChange]) ; l'éditeur ne réaffiche les lignes
 * qu'à l'ajout et à la suppression, pour ne pas perdre le curseur pendant la frappe.
 */
class PropertyListController(
    initial: List<AgentProperty>,
    val page: BulmaPage,
    var onChange: (List<AgentProperty>) -> Unit = { }
) {

    var properties: List<AgentProperty> = initial
        private set

    var readOnly: Boolean = false
        set(value) {
            field = value
            render()
        }

    private val rows = Div()

    private val addButton = Button(
        page.i18n("Add a property"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) {
        update(properties + AgentProperty(name = freeName(), type = PropertyType.DOUBLE, default = "0"), rerender = true)
    }

    val container: Div = Div(rows, Div(addButton))

    init {
        render()
    }

    /** Reprend la liste du modèle (édition ailleurs, annulation, chargement) sans la réécrire. */
    fun update(list: List<AgentProperty>, rerender: Boolean = false) {
        if (list == properties) return
        properties = list
        if (rerender) render()
        onChange(list)
    }

    fun refresh() = render()

    private fun freeName(): String {
        var index = properties.size + 1
        while (properties.any { it.name == "p$index" }) index += 1
        return "p$index"
    }

    private fun render() {
        rows.body = properties.mapIndexed { index, property -> row(index, property) }
        addButton.disabled = readOnly
    }

    private fun replace(index: Int, property: AgentProperty) {
        val list = properties.toMutableList()
        list[index] = property
        update(list)
    }

    private fun row(index: Int, property: AgentProperty): BulmaElement {
        val name = EditableStringController(property.name, page.i18n("Name"), columns = 10) { _, new, _ ->
            replace(index, property.copy(name = new))
        }
        name.readOnly = readOnly

        val type = Select(typeOptions(property.type), rounded = true) { _: Event, selected: List<Option> ->
            val value = selected.firstOrNull()?.value
            val chosen = PropertyType.entries.firstOrNull { it.name == value } ?: property.type
            replace(index, property.copy(type = chosen))
        }
        type.disabled = readOnly

        val default = EditableStringController(property.default, page.i18n("Default value"), columns = 12) { _, new, _ ->
            replace(index, property.copy(default = new))
        }
        default.readOnly = readOnly

        val delete = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
            update(properties.filterIndexed { i, _ -> i != index }, rerender = true)
        }
        delete.disabled = readOnly

        return Column(
            Level(
                left = listOf(Label("${index + 1}")),
                center = listOf(
                    Field(
                        name.container,
                        Control(type),
                        default.container,
                        addons = true
                    )
                ),
                right = listOf(delete)
            ),
            // message d'erreur du nom ou de la valeur par défaut, sans bloquer la saisie
            message(property)
        )
    }

    private fun message(property: AgentProperty): BulmaElement {
        val text = when {
            property.name.isBlank() -> page.i18n("A property has no name")
            !isPropertyName(property.name) ->
                page.i18n("A name starts with a letter or _, then letters, digits or _: no space, no other character")
            else -> defaultError(property.default, property.type)
        }
        return Value(text ?: "")
    }

    /** Le type courant en tête, pour que le menu l'affiche sans qu'on ait à le sélectionner. */
    private fun typeOptions(current: PropertyType): List<Option> =
        (listOf(current) + PropertyType.entries.filter { it != current })
            .map { Option(typeLabel(it), it.name) }

    private fun typeLabel(type: PropertyType): String = page.i18n(
        when (type) {
            PropertyType.UINT -> "unsigned int"
            PropertyType.INT -> "int"
            PropertyType.BOOL -> "bool"
            PropertyType.DOUBLE -> "double"
            PropertyType.POSITIVE_DOUBLE -> "positive double"
            PropertyType.VECTOR2 -> "vector2<double>"
            PropertyType.VECTOR3 -> "vector3<double>"
            PropertyType.STRING -> "string"
        }
    )
}
