package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.Geometry
import com.centyllion.model.GrainModel
import kotlin.properties.Delegates.observable

/**
 * Ligne d'une géométrie dans l'explorateur, sous la section « Géométries » : nom, résumé
 * (boundaries, cibles), croix de suppression. Même anatomie que la ligne d'une mesure.
 */
class GeometryDisplayController(
    val page: BulmaPage,
    geometry: Geometry,
    model: GrainModel
) : Controller<Geometry, GrainModel, Column> {

    var onDelete: () -> Unit = { }

    override var data: Geometry by observable(geometry) { _, old, new ->
        if (old != new) refresh()
    }

    override var context: GrainModel by observable(model) { _, old, new ->
        if (old != new) refresh()
    }

    override var readOnly: Boolean by observable(false) { _, _, new ->
        deleteButton.disabled = new
    }

    val titleLabel = Label("${geometry.name} (${geometry.id})")

    val summaryLabel = Label(summary(geometry)).apply {
        root.classList.add("is-size-7", "has-text-grey")
        root.style.marginLeft = "0.75rem"
    }

    val deleteButton = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
        onDelete()
    }

    init {
        deleteButton.root.addEventListener("click", { event -> event.stopPropagation() })
    }

    override val container = Column(
        Box(
            Level(
                left = listOf(Icon("vector-square"), titleLabel),
                right = listOf(summaryLabel, deleteButton),
                mobile = true
            )
        )
    )

    private fun summary(geometry: Geometry): String = buildList {
        add(if (geometry.boundaries.size == 1) page.i18n("%0 boundary", geometry.boundaries.size)
        else page.i18n("%0 boundaries", geometry.boundaries.size))
        val targets = geometry.boundaries.sumOf { it.targets.size }
        add(if (targets == 1) page.i18n("%0 target", targets) else page.i18n("%0 targets", targets))
    }.joinToString(" · ")

    override fun refresh() {
        titleLabel.text = "${data.name} (${data.id})"
        summaryLabel.text = summary(data)
    }
}
