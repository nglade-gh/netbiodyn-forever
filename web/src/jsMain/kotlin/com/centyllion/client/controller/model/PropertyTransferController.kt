package com.centyllion.client.controller.model

import bulma.*
import org.w3c.dom.HTMLElement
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
    /** Comportement et modèle : le menu du réactif source y lit la liste des réactifs. */
    private val behaviour: com.centyllion.model.Behaviour,
    private val model: com.centyllion.model.EntityModel,
    /** Numéro du produit de cette ligne (1 = produit principal, 2.. = lignes de réaction). */
    private val ownProduct: Int = 1,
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
            sourceController.readOnly = value
        }

    // Les menus de la colonne « Propriétés » n'ont plus d'icône : l'étiquette, les deux flèches
    // et la double flèche mangeaient la largeur utile et se répétaient à chaque ligne. Le texte
    // suffit à dire la propriété, l'opération et le sens.
    val propertyDropdown: Dropdown = Dropdown(text = propertyLabel(), rounded = true)
    val operationDropdown: Dropdown = Dropdown(text = operationLabel(), rounded = true)

    /**
     * Réactif d'où vient la valeur : entre l'opération et le sens, comme sur le schéma
     * (`réactif 1`, `réactif 2`…). C'est la colonne qui manquait pour lire une ligne d'héritage
     * d'un coup d'œil : quelle propriété, quelle opération, depuis quel réactif, vers où.
     */
    // le contrôle travaille en indices 0-based (-1 = aucun), le modèle en réactifs 1-based
    val sourceController = SourceReactiveSelectController(
        (initial?.sourceReactive ?: 1) - 1, behaviour, model, page
    ) { _, new, _ -> chooseSource(new) }

    /**
     * Trois menus seulement : la propriété, l'opération et le **réactif d'où vient** la valeur.
     * Le produit n'est plus affiché : c'est celui de la ligne, sans ambiguïté, et une cible
     * différente s'écrit dans les actions avec `product(n)`.
     */
    val container: Field = Field(
        Control(propertyDropdown), Control(operationDropdown), Control(sourceController.dropdown),
        addons = true
    )

    init {
        propertyDropdown.items = propertyItems()
        operationDropdown.items = operationItems()
        // trois menus et une croix doivent tenir sur une seule ligne : on resserre le bouton
        // (padding et taille de police) plutôt que d'élargir la colonne au détriment des autres
        for (dropdown in listOf(propertyDropdown, operationDropdown)) {
            dropdown.root.style.fontSize = "0.9rem"
            (dropdown.root.querySelector("button") as? HTMLElement)?.style?.padding = "0.25rem 0.55rem"
        }
    }

    /** Nouveau contexte : propriétés du produit et ligne courante. */
    fun update(properties: List<Pair<Int, AgentProperty>>, transfer: PropertyTransfer?) {
        val sameProperties = properties.map { it.first to it.second.name } ==
            this.properties.map { it.first to it.second.name }
        this.properties = properties
        this.transfer = transfer
        if (!sameProperties) propertyDropdown.items = propertyItems()
        sourceController.context = behaviour to model
        sourceController.data = (transfer?.sourceReactive ?: 1) - 1
        propertyDropdown.text = propertyLabel()
        operationDropdown.text = operationLabel()
    }

    fun refresh() {
        propertyDropdown.text = propertyLabel()
        operationDropdown.text = operationLabel()
        sourceController.refresh()
    }

    /** Choix du réactif source : seule cette valeur change. */
    private fun chooseSource(index: Int) {
        val property = transfer?.property ?: properties.firstOrNull()?.second?.name ?: return
        val new = PropertyTransfer(
            property, transfer?.operation ?: PropertyOperation.COPY, index + 1,
            targetProduct = ownProduct
        )
        transfer = new
        onUpdate(new)
        sourceController.dropdown.toggleDropdown()
    }

    private fun choose(property: String?) {
        val operation = transfer?.operation ?: PropertyOperation.COPY
        val source = transfer?.sourceReactive ?: 1
        val new = if (property == null) null
        else PropertyTransfer(property, operation, source, targetProduct = ownProduct)
        transfer = new
        propertyDropdown.text = propertyLabel()
        operationDropdown.text = operationLabel()
        onUpdate(new)
        propertyDropdown.toggleDropdown()
    }

    private fun choose(operation: PropertyOperation) {
        val property = transfer?.property ?: properties.firstOrNull()?.second?.name ?: return
        val new = PropertyTransfer(
            property, operation, transfer?.sourceReactive ?: 1, targetProduct = ownProduct
        )
        transfer = new
        operationDropdown.text = operationLabel()
        onUpdate(new)
        operationDropdown.toggleDropdown()
    }

    private fun propertyItems(): List<DropdownItem> = buildList {
        add(DropdownSimpleItem(page.i18n("none")) { choose(null) })
        // « toutes » : une seule ligne pour hériter de plusieurs propriétés d'un coup
        if (properties.size > 1) {
            add(DropdownSimpleItem(page.i18n("all properties")) { choose(ALL_PROPERTIES) })
        }
        properties.forEach { (id, property) ->
            add(DropdownSimpleItem("$id  ${property.name}") { choose(property.name) })
        }
    }

    /** Opérations proposées : celles qui restent, `exchange` ayant été retirée du langage. */
    private fun operationItems(): List<DropdownItem> = PropertyOperation.entries.map { operation ->
        DropdownSimpleItem(operationLabel(operation)) { choose(operation) }
    }

    private fun propertyLabel(): String = transfer?.let { current ->
        if (current.property == ALL_PROPERTIES) return@let page.i18n("all properties")
        val id = properties.firstOrNull { it.second.name == current.property }?.first
        if (id != null) "$id  ${current.property}" else current.property
    } ?: page.i18n("none")

    /**
     * Nom affiché de l'opération. La valeur va toujours **du** réactif **vers** le produit de la
     * ligne : le libellé le dit, « copy from », « transfer from », « add value of »,
     * « sub value from ». Le nom technique (`copy`, `transfer`…) reste celui du fichier et des
     * actions.
     */
    private fun operationLabel(operation: PropertyOperation? = transfer?.operation): String =
        when (operation ?: PropertyOperation.COPY) {
            PropertyOperation.COPY -> page.i18n("copy from")
            PropertyOperation.TRANSFER -> page.i18n("transfer from")
            PropertyOperation.ADD -> page.i18n("add value of")
            PropertyOperation.SUB -> page.i18n("sub value from")
        }
}
