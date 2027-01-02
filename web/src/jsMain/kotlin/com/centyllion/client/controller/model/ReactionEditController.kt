package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.controller.utils.createHr
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.Behaviour
import com.centyllion.model.EntityModel
import com.centyllion.model.Reaction
import kotlin.properties.Delegates.observable

/**
 * Gabarit des lignes de réaction, partagé par l'en-tête, la ligne du réactif principal et chaque
 * ligne de réaction. Une seule définition : les six colonnes ne peuvent plus glisser les unes par
 * rapport aux autres, et le total fait exactement douze (au-delà, Bulma renvoie la dernière
 * colonne à la ligne suivante — c'était la cause des collisions).
 *
 * Les trois premières colonnes sont resserrées (S3, S1, S2) au profit des propriétés (S4), qui
 * portent trois menus et une croix sur la même ligne.
 */
object ReactionRow {
    val sizes = listOf(
        ColumnSize.S2,  // réactifs
        ColumnSize.S1,  // directions (en-tête réduit, voir BehaviourEditController)
        ColumnSize.S2,  // produits
        ColumnSize.S5,  // propriétés : trois menus + croix, resserrés, tiennent sur une ligne
        ColumnSize.S1,  // réactif source
        ColumnSize.S1   // suppression
    )

    /** Bulma réserve 0,75 rem de chaque côté : 0,4 rem rend la ligne plus dense sans coller. */
    const val PADDING = "0 0.4rem"

    fun column(element: BulmaElement, index: Int): Column =
        Column(element, size = sizes[index]).apply { root.style.padding = PADDING }
}

class ReactionEditController(
    reaction: Reaction, behaviour: Behaviour, model: EntityModel, page: BulmaPage,
    var onUpdate: (old: Reaction, new: Reaction, controller: ReactionEditController) -> Unit = { _, _, _ -> },
    var onDelete: (Reaction, controller: ReactionEditController) -> Unit = { _, _ -> }
) : Controller<Reaction, Pair<Behaviour, EntityModel>, Column> {

    override var data: Reaction by observable(reaction) { _, old, new ->
        if (old != new) {
            reactiveController.data = data.reactiveId
            directionController.data = data.allowedDirection
            productController.data = context.second.entityForId(data.productId)
            sourceReactiveController.data = data.sourceReactive
            transferRowsController.update(
                context.second.entityForId(data.productId)?.indexedProperties ?: emptyList(),
                data.transfers,
                context.first
            )
            onUpdate(old, new, this@ReactionEditController)
        }
        refresh()
    }

    override var context: Pair<Behaviour, EntityModel> by observable(behaviour to model)
    { _, old, new ->
        if (old.second != new.second) {
            reactiveController.data = data.reactiveId
            reactiveController.context = new.second.entities
            productController.data = context.second.entityForId(data.productId)
            productController.context = new.second.entities
            refresh()
        }

        if (old != new) {
            directionController.context = directionColors()
            sourceReactiveController.context = context
        }
    }

    override var readOnly: Boolean by observable(false) { _, old, new ->
        if (old != new) {
            reactiveController.readOnly = new
            productController.readOnly = new
            sourceReactiveController.readOnly = new
            transferRowsController.readOnly = new
            delete.hidden = new
        }
    }

    val separator = HtmlWrapper(createHr()).apply { root.style.margin = "0.2rem" }

    // the reactive column offers "no agent" (empty neighbour), "any agent" and then the entities;
    // the product column below stays a entity list: "any agent" never applies to a product
    /** Position de cette ligne : le réactif principal est le 1, la première ligne est le 2. */
    private val reactiveNumber: Int? =
        behaviour.reaction.indexOf(reaction).takeIf { it >= 0 }?.plus(2)

    val reactiveController = ReactiveSelectController(
        data.reactiveId, context.second.entities, page, reactiveNumber = reactiveNumber
    )
    { _, new, _ ->
        this.data = this.data.copy(reactiveId = new)
    }

    val directionController = DirectionController(
        initial = data.allowedDirection,
        initialContext = directionColors(),
        errorIfEmpty = true,
        onUpdate = { _, new, _ -> this.data = this.data.copy(allowedDirection = new) }
    )

    // a wildcard reactive has no colour of its own: only the main reactive colours the row
    fun directionColors(): Pair<String?, String?> =
        context.second.entityForId(data.reactiveId)?.color to
            context.second.entityForId(context.first.mainReactiveId)?.color

    /**
     * Produit de la ligne. Son numéro est le même que celui du réactif — 1 pour l'agent
     * principal, 2, 3… pour les lignes de réaction — parce que c'est lui qu'emploient
     * `product(n)` et la cible d'une copie.
     */
    val productController = EntitySelectController(
        entity = context.second.entityForId(data.productId),
        entities = context.second.entities,
        page = page,
        numberLabel = reactiveNumber ?: 1,
        onUpdate =  { _, new, _ ->
            this.data = this.data.copy(productId = new?.id ?: -1)
        }
    )


    val sourceReactiveController = SourceReactiveSelectController(
        index = data.sourceReactive,
        behaviour = context.first,
        model = context.second,
        page = page,
        onUpdate = { _, new, _ ->
            // le réactif source de la ligne « Propriétés » suit le menu du même nom
            this.data = this.data.copy(
                sourceReactive = new,
                transfers = data.transfers.map { it.copy(sourceReactive = new + 1) }
            )
        }
    )


    /** Lignes « Propriétés » de ce produit : plusieurs héritages possibles, comme ailleurs. */
    val transferRowsController = PropertyTransferRowsController(
        page = page,
        initialBehaviour = behaviour,
        model = model,
        ownProduct = (reactiveNumber ?: 2),
        initial = data.transfers,
        initialProperties = context.second.entityForId(data.productId)?.indexedProperties ?: emptyList()
    ) { transfers ->
        this.data = this.data.copy(transfers = transfers)
    }

    val delete = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small)
    {
        onDelete(this.data, this@ReactionEditController)
    }

    override val container = Column(
        // le séparateur est au-dessus de la ligne, pas dans la ligne : sinon il occupe une
        // colonne pleine largeur et les colonnes de la ligne glissent par rapport à l'en-tête
        Column(separator).apply { root.style.padding = "0rem" },
        Columns(
            // mêmes tailles et même padding que l'en-tête et la ligne principale : ReactionRow
            ReactionRow.column(reactiveController, 0),
            ReactionRow.column(directionController, 1).apply { root.classList.add("has-text-centered") },
            ReactionRow.column(productController, 2),
            ReactionRow.column(transferRowsController.container, 3),
            // plus de liste « réactif » ici : chaque ligne « Propriétés » porte la sienne
            ReactionRow.column(Div(), 4),
            ReactionRow.column(delete, 5).apply { root.classList.add("has-text-right") }
        ).apply {
            // Bulma donne aux colonnes une marge verticale négative (−0,5 rem) : la ligne mordait
            // sur le filet séparateur. On la remplace par un vrai espace.
            root.style.marginTop = "0.5rem"
            root.style.marginBottom = "0.35rem"
        },
        size = ColumnSize.Full
    )

    override fun refresh() {
        reactiveController.refresh()
        directionController.refresh()
        productController.refresh()
        transferRowsController.refresh()
    }

}
