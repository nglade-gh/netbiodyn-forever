package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.ALL_PROPERTIES
import com.centyllion.model.AgentProperty
import com.centyllion.model.PropertyOperation
import com.centyllion.model.PropertyTransfer
import com.centyllion.model.TransferSide

/**
 * Ligne « Propriétés » d'un produit : quelle propriété, quelle opération, et le réactif source
 * (choisi par le menu qui suit, [SourceReactiveSelectController]).
 *
 * Le menu des propriétés liste celles du **produit** — c'est lui qui reçoit la valeur — avec leur
 * identifiant (`0  age`, `1  poids`…). Choisir « aucune » revient à ne pas transférer : la ligne
 * disparaît du modèle. L'opération est l'une des cinq de la spécification.
 */
class PropertyTransferController(
    initial: PropertyTransfer?,
    val page: BulmaPage,
    var onUpdate: (PropertyTransfer?) -> Unit = { }
) {

    var transfer: PropertyTransfer? = initial
        private set

    /** Propriétés du produit, avec leur identifiant ; remplacé par [update]. */
    var properties: List<Pair<Int, AgentProperty>> = emptyList()
        private set

    var readOnly: Boolean = false
        set(value) {
            field = value
            propertyDropdown.disabled = value
            operationDropdown.disabled = value
            sideDropdown.disabled = value
        }

    private val propertyIcon = Icon("tag")
    private val operationIcon = Icon("exchange-alt")

    private val sideIcon = Icon("arrows-alt-h")

    val propertyDropdown: Dropdown =
        Dropdown(text = propertyLabel(), icon = propertyIcon, rounded = true)
    val operationDropdown: Dropdown =
        Dropdown(text = operationLabel(), icon = operationIcon, rounded = true)

    /** Qui donne la valeur : le réactif (défaut) ou le produit. */
    val sideDropdown: Dropdown = Dropdown(text = sideLabel(), icon = sideIcon, rounded = true)

    val container: Field = Field(
        Control(propertyDropdown), Control(operationDropdown), Control(sideDropdown), addons = true
    )

    init {
        propertyDropdown.items = propertyItems()
        operationDropdown.items = operationItems()
        sideDropdown.items = sideItems()
    }

    /** Nouveau contexte : propriétés du produit et ligne courante. */
    fun update(properties: List<Pair<Int, AgentProperty>>, transfer: PropertyTransfer?) {
        val sameProperties = properties.map { it.first to it.second.name } ==
            this.properties.map { it.first to it.second.name }
        this.properties = properties
        this.transfer = transfer
        if (!sameProperties) propertyDropdown.items = propertyItems()
        propertyDropdown.text = propertyLabel()
        operationDropdown.text = operationLabel()
    }

    fun refresh() {
        propertyDropdown.text = propertyLabel()
        operationDropdown.text = operationLabel()
        sideDropdown.text = sideLabel()
    }

    private fun choose(property: String?) {
        val operation = transfer?.operation ?: PropertyOperation.COPY
        val source = transfer?.sourceReactive ?: 1
        val side = transfer?.source ?: TransferSide.REACTIVE
        val new = if (property == null) null else PropertyTransfer(property, operation, source, side)
        transfer = new
        propertyDropdown.text = propertyLabel()
        operationDropdown.text = operationLabel()
        onUpdate(new)
        propertyDropdown.toggleDropdown()
    }

    private fun choose(operation: PropertyOperation) {
        val property = transfer?.property ?: properties.firstOrNull()?.second?.name ?: return
        val new = PropertyTransfer(
            property, operation, transfer?.sourceReactive ?: 1, transfer?.source ?: TransferSide.REACTIVE
        )
        transfer = new
        operationDropdown.text = operationLabel()
        onUpdate(new)
        operationDropdown.toggleDropdown()
    }

    private fun propertyItems(): List<DropdownItem> = buildList {
        add(DropdownSimpleItem(page.i18n("none"), Icon("times-circle")) { choose(null) })
        // « toutes » : une seule ligne pour hériter de plusieurs propriétés d'un coup
        if (properties.size > 1) {
            add(DropdownSimpleItem(page.i18n("all properties"), Icon("tags")) { choose(ALL_PROPERTIES) })
        }
        properties.forEach { (id, property) ->
            add(DropdownSimpleItem("$id  ${property.name}", Icon("tag")) { choose(property.name) })
        }
    }

    private fun operationItems(): List<DropdownItem> = PropertyOperation.entries.map { operation ->
        DropdownSimpleItem(operationLabel(operation), Icon("exchange-alt")) { choose(operation) }
    }

    private fun chooseSide(side: TransferSide) {
        val property = transfer?.property ?: properties.firstOrNull()?.second?.name ?: return
        val new = PropertyTransfer(
            property, transfer?.operation ?: PropertyOperation.COPY, transfer?.sourceReactive ?: 1, side
        )
        transfer = new
        sideDropdown.text = sideLabel()
        onUpdate(new)
        sideDropdown.toggleDropdown()
    }

    private fun sideItems(): List<DropdownItem> = TransferSide.entries.map { side ->
        DropdownSimpleItem(sideLabel(side), Icon("arrows-alt-h")) { chooseSide(side) }
    }

    private fun sideLabel(side: TransferSide? = transfer?.source): String = when (side ?: TransferSide.REACTIVE) {
        TransferSide.REACTIVE -> page.i18n("reactive → product")
        TransferSide.PRODUCT -> page.i18n("product → reactive")
    }

    private fun propertyLabel(): String = transfer?.let { current ->
        if (current.property == ALL_PROPERTIES) return@let page.i18n("all properties")
        val id = properties.firstOrNull { it.second.name == current.property }?.first
        if (id != null) "$id  ${current.property}" else current.property
    } ?: page.i18n("none")

    private fun operationLabel(operation: PropertyOperation? = transfer?.operation): String =
        (operation ?: PropertyOperation.COPY).label
}
