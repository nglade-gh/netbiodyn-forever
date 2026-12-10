package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.controller.utils.createHr
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.Behaviour
import com.centyllion.model.GrainModel
import com.centyllion.model.Reaction
import kotlin.properties.Delegates.observable

class ReactionEditController(
    reaction: Reaction, behaviour: Behaviour, model: GrainModel, page: BulmaPage,
    var onUpdate: (old: Reaction, new: Reaction, controller: ReactionEditController) -> Unit = { _, _, _ -> },
    var onDelete: (Reaction, controller: ReactionEditController) -> Unit = { _, _ -> }
) : Controller<Reaction, Pair<Behaviour, GrainModel>, Column> {

    override var data: Reaction by observable(reaction) { _, old, new ->
        if (old != new) {
            reactiveController.data = data.reactiveId
            directionController.data = data.allowedDirection
            productController.data = context.second.grainForId(data.productId)
            sourceReactiveController.data = data.sourceReactive
            transferRowsController.update(
                context.second.grainForId(data.productId)?.indexedProperties ?: emptyList(),
                data.transfers
            )
            onUpdate(old, new, this@ReactionEditController)
        }
        refresh()
    }

    override var context: Pair<Behaviour, GrainModel> by observable(behaviour to model)
    { _, old, new ->
        if (old.second != new.second) {
            reactiveController.data = data.reactiveId
            reactiveController.context = new.second.grains
            productController.data = context.second.grainForId(data.productId)
            productController.context = new.second.grains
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

    // the reactive column offers "no agent" (empty neighbour), "any agent" and then the grains;
    // the product column below stays a grain list: "any agent" never applies to a product
    val reactiveController = ReactiveSelectController(data.reactiveId, context.second.grains, page)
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
        context.second.grainForId(data.reactiveId)?.color to
            context.second.grainForId(context.first.mainReactiveId)?.color

    val productController = GrainSelectController(
        grain = context.second.grainForId(data.productId),
        grains = context.second.grains,
        page = page,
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
        initial = data.transfers,
        initialProperties = context.second.grainForId(data.productId)?.indexedProperties ?: emptyList()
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
            // mêmes tailles que l'en-tête et que la ligne principale (S3, S1, S3, S3, S1, S1) :
            // c'est ce qui aligne réactifs, directions, produits, propriétés et boutons
            Column(reactiveController, size = ColumnSize.S3),
            Column(directionController, size = ColumnSize.S1).apply { root.classList.add("has-text-centered") },
            Column(productController, size = ColumnSize.S3),
            Column(transferRowsController.container, size = ColumnSize.S3),
            Column(sourceReactiveController, size = ColumnSize.S1),
            Column(delete, size = ColumnSize.S1).apply { root.classList.add("has-text-right") }
        ),
        size = ColumnSize.Full
    )

    override fun refresh() {
        reactiveController.refresh()
        directionController.refresh()
        productController.refresh()
        transferRowsController.refresh()
    }

}
