package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import kotlinx.browser.document
import com.centyllion.model.AgentProperty
import com.centyllion.model.PropertyOperation
import com.centyllion.model.PropertyTransfer

/**
 * Les lignes « Propriétés » d'un produit, en nombre variable.
 *
 * Le modèle porte déjà une liste (`Reaction.transfers`, `Behaviour.transfers`) et le moteur les
 * applique une par une ; l'interface n'en montrait qu'une, ce qui interdisait d'hériter de
 * plusieurs propriétés précises (hors « toutes les propriétés »). Chaque ligne garde son menu
 * propriété / opération / sens, et se supprime par la croix ; le « + » en ajoute une, initialisée
 * sur la première propriété du produit avec l'opération `copy`.
 */
class PropertyTransferRowsController(
    private val page: BulmaPage,
    initialBehaviour: com.centyllion.model.Behaviour,
    private val model: com.centyllion.model.GrainModel,
    /** Numéro du produit de cette ligne, pour que chaque ligne sache sa cible par défaut. */
    private val ownProduct: Int = 1,
    initial: List<PropertyTransfer>,
    initialProperties: List<Pair<Int, AgentProperty>> = emptyList(),
    private var onUpdate: (List<PropertyTransfer>) -> Unit = { }
) {

    /**
     * Comportement dont on lit les réactifs disponibles. Il est **suivi** : le comportement est
     * immuable, chaque modification en produit une nouvelle instance, et une copie figée à la
     * construction ne verrait jamais les lignes de réaction ajoutées depuis.
     */
    private var behaviour: com.centyllion.model.Behaviour = initialBehaviour

    private var transfers: List<PropertyTransfer> = initial
    private var properties: List<Pair<Int, AgentProperty>> = initialProperties

    var readOnly: Boolean = false
        set(value) {
            field = value
            rebuild()
        }

    private val addButton = iconButton(Icon("plus", Size.Small), ElementColor.Primary, true, size = Size.Small) {
        val name = properties.firstOrNull()?.second?.name ?: return@iconButton
        val source = 0
        apply(transfers + PropertyTransfer(name, PropertyOperation.COPY, source))
    }

    /** Colonne qui empile les lignes ; sa largeur est décidée par l'appelant. */
    val container = Column(size = ColumnSize.Full)

    init {
        // le premier rendu ne dépend pas encore des propriétés du produit : les lignes déjà
        // présentes s'affichent, et le « + » est là dès l'ouverture
        rebuild()
    }

    /** Nouveau contexte : propriétés du produit, lignes courantes et comportement à jour. */
    fun update(
        properties: List<Pair<Int, AgentProperty>>,
        transfers: List<PropertyTransfer>,
        behaviour: com.centyllion.model.Behaviour = this.behaviour
    ) {
        this.behaviour = behaviour
        this.properties = properties
        if (this.transfers != transfers) this.transfers = transfers
        rebuild()
    }

    fun refresh() = rebuild()

    private fun apply(next: List<PropertyTransfer>) {
        transfers = next
        rebuild()
        onUpdate(next)
    }

    private fun rebuild() {
        val root = container.root
        root.innerHTML = ""
        if (transfers.isEmpty()) {
            if (!readOnly) root.appendChild(addButton.root)
            return
        }
        transfers.forEachIndexed { index, transfer ->
            val row = PropertyTransferController(transfer, page, behaviour, model, ownProduct) { updated ->
                val next = transfers.toMutableList()
                if (updated == null) next.removeAt(index) else next[index] = updated
                apply(next)
            }
            row.readOnly = readOnly
            row.update(properties, transfer)
            if (readOnly) {
                root.appendChild(row.container.root)
            } else {
                val remove = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
                    apply(transfers.filterIndexed { i, _ -> i != index })
                }
                // la croix entre dans le champ « addons » de la ligne, comme un contrôle de plus
                val control = document.createElement("div")
                control.className = "control"
                control.appendChild(remove.root)
                row.container.root.appendChild(control)
                root.appendChild(row.container.root)
            }
        }
        if (!readOnly) root.appendChild(addButton.root)
    }
}
