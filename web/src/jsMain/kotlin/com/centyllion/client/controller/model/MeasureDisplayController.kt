package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.GrainModel
import com.centyllion.model.Measure
import kotlin.properties.Delegates.observable

/**
 * Ligne d'une mesure dans l'explorateur, sous la section « Mesures ».
 *
 * Même architecture que les agents, les champs, les comportements et les modificateurs : la racine
 * est une [Column], si bien que la marque de sélection posée par l'éditeur (`is-selected`) tombe
 * exactement comme pour les autres objets.
 *
 * La ligne résume ce qui compte pour la lire d'un coup d'œil : combien de formes, combien de
 * propriétés, et la cadence quand elle n'est pas celle de chaque pas.
 */
class MeasureDisplayController(
    val page: BulmaPage,
    measure: Measure,
    model: GrainModel
) : Controller<Measure, GrainModel, Column> {

    var onDelete: () -> Unit = { }

    /** Called when the copy button of the row is clicked (the controller creates the copy). */
    var onDuplicate: () -> Unit = { }

    override var data: Measure by observable(measure) { _, old, new ->
        if (old != new) refresh()
    }

    override var context: GrainModel by observable(model) { _, old, new ->
        if (old != new) refresh()
    }

    override var readOnly: Boolean by observable(false) { _, _, new ->
        deleteButton.disabled = new
        duplicateButton.disabled = new
    }

    val titleLabel = Label("${measure.name} (${measure.id})")

    /** « 2 formes · 3 propriétés · tous les 5 pas » — la cadence n'apparaît que si elle compte. */
    val summaryLabel = Label(summary(measure)).apply {
        root.classList.add("is-size-7", "has-text-grey")
        root.style.marginLeft = "0.75rem"
    }

    /** Marque des mesures sans forme : elles n'observent aucune case. */
    val emptyIcon = Icon("exclamation-triangle", color = TextColor.Warning)

    val duplicateButton = iconButton(Icon("copy", Size.Small), ElementColor.Info, true, size = Size.Small) {
        onDuplicate()
    }.apply { root.title = page.i18n("Duplicate") }

    val deleteButton = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
        onDelete()
    }

    init {
        duplicateButton.root.addEventListener("click", { event -> event.stopPropagation() })
        deleteButton.root.addEventListener("click", { event -> event.stopPropagation() })
    }

    override val container = Column(
        Box(
            Level(
                left = listOf(Icon("crosshairs"), titleLabel),
                right = listOf(emptyIcon, summaryLabel, duplicateButton, deleteButton),
                mobile = true
            )
        )
    )

    private fun summary(measure: Measure): String = buildList {
        add(if (measure.shapes.size == 1) page.i18n("%0 shape", measure.shapes.size)
        else page.i18n("%0 shapes", measure.shapes.size))
        add(if (measure.properties.size == 1) page.i18n("%0 property", measure.properties.size)
        else page.i18n("%0 properties", measure.properties.size))
        if (measure.cadence > 1) add(page.i18n("every %0 steps", measure.cadence))
    }.joinToString(" · ")

    override fun refresh() {
        titleLabel.text = "${data.name} (${data.id})"
        summaryLabel.text = summary(data)
        emptyIcon.hidden = data.shapes.isNotEmpty()
    }
}
