package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.i18n.Locale
import com.centyllion.model.Field
import com.centyllion.model.Predicate
import kotlin.properties.Delegates.observable

typealias FieldPredicate = Pair<Int, Predicate<Float>>

class FieldPredicateController(
    locale: Locale, value: FieldPredicate, fields: List<Field>,
    var onUpdate: (old: FieldPredicate, new: FieldPredicate, controller: FieldPredicateController) -> Unit = { _, _, _ -> },
    var onDelete: (FieldPredicate, controller: FieldPredicateController) -> Unit = { _, _ -> }
) : Controller<FieldPredicate, List<Field>, Column> {

    override var data: FieldPredicate by observable(value) { _, old, new ->
        if (old != new) {
            fieldController.data = field
            predicateController.data = new.second
            onUpdate(old, new, this@FieldPredicateController)
            refresh()
        }
    }

    /**
     * Champ visé par le prédicat. Un modèle peut n'avoir aucun champ (ou le champ visé avoir été
     * supprimé) : on rend alors un champ de remplacement au lieu de lever sur [List.first].
     */
    val field: Field
        get() = context.find { it.id == data.first } ?: context.firstOrNull()
            ?: Field(id = data.first, name = "—")

    override var context: List<Field> by observable(fields) { _, old, new ->
        if (old != new) {
            fieldController.context = new
            fieldController.data = field
            refresh()
        }
    }

    override var readOnly: Boolean by observable(false) { _, old, new ->
        if (old != new) {
            fieldController.readOnly = new
            predicateController.readOnly = new
        }
    }

    val fieldController = FieldSelectController(field, context) { old, new, _ ->
        if (old != new) data = new.id to data.second
    }

    val predicateController = FloatPredicateController(locale, value.second, locale.i18n("Field"),0f, 1f) { old, new, _ ->
        if (old != new) data = data.first to new
    }

    val delete = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small)
    {
        onDelete(this.data, this@FieldPredicateController)
    }


    override val container = Column(
        Level(
            left = listOf(fieldController),
            center = listOf(predicateController),
            right = listOf(delete)
        ),
        size = ColumnSize.Full
    )

    override fun refresh() {
        fieldController.refresh()
        predicateController.refresh()
    }

}
