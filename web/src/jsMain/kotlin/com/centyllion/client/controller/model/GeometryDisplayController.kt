package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.Geometry
import com.centyllion.model.EntityModel
import kotlinx.browser.document
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLLabelElement
import org.w3c.dom.events.Event
import kotlin.properties.Delegates.observable

/**
 * Ligne d'une géométrie dans l'explorateur, sous la section « Géométries » : témoin d'activité,
 * nom, résumé (formes, cibles), boutons de duplication et de suppression. Même anatomie que la
 * ligne d'une mesure.
 *
 * Le témoin d'activité allume ou éteint la géométrie, exactement comme la case Active de son
 * éditeur : une géométrie éteinte rend ses cases au domaine (GEOMETRY.md §4).
 */
class GeometryDisplayController(
    val page: BulmaPage,
    geometry: Geometry,
    model: EntityModel
) : Controller<Geometry, EntityModel, Column> {

    var onDelete: () -> Unit = { }

    /** Called when the copy button of the row is clicked (the controller creates the copy). */
    var onDuplicate: () -> Unit = { }

    /** Called when the activity radio of the row is clicked. */
    var onEnabledChange: (Boolean) -> Unit = { }

    override var data: Geometry by observable(geometry) { _, old, new ->
        if (old != new) refresh()
    }

    override var context: EntityModel by observable(model) { _, old, new ->
        if (old != new) refresh()
    }

    override var readOnly: Boolean by observable(false) { _, _, new ->
        enabledInput.disabled = new
        deleteButton.disabled = new
        duplicateButton.disabled = new
    }

    /**
     * On/Off radio of the geometry. Native, because Bulma's Radio cannot be switched back by
     * clicking it, and because the run loop finds these inputs by their data attribute.
     */
    private val enabledInput: HTMLInputElement =
        (document.createElement("input") as HTMLInputElement).apply {
            type = "radio"
            name = "geometry-enabled-${geometry.uuid}"
            checked = geometry.enabled
            setAttribute("data-geometry-id", "${geometry.id}")
        }

    private val enabledToggle = HtmlWrapper(
        (document.createElement("label") as HTMLLabelElement).apply {
            classList.add("radio")
            appendChild(enabledInput)
        }
    )

    val titleLabel = Label("${geometry.name} (G,${geometry.id})")

    val summaryLabel = Label(summary(geometry)).apply {
        root.classList.add("is-size-7", "has-text-grey")
        root.style.marginLeft = "0.75rem"
    }

    val duplicateButton = iconButton(Icon("copy", Size.Small), ElementColor.Info, true, size = Size.Small) {
        onDuplicate()
    }.apply { root.title = page.i18n("Duplicate") }

    val deleteButton = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
        onDelete()
    }

    init {
        enabledInput.addEventListener("click", { event: Event ->
            event.stopPropagation()
            val target = !data.enabled
            enabledInput.checked = target
            onEnabledChange(target)
        })
        duplicateButton.root.addEventListener("click", { event: Event -> event.stopPropagation() })
        deleteButton.root.addEventListener("click", { event: Event -> event.stopPropagation() })
    }

    override val container = Column(
        Box(
            Level(
                left = listOf(enabledToggle, Icon("vector-square"), titleLabel),
                right = listOf(summaryLabel, duplicateButton, deleteButton),
                mobile = true
            )
        )
    )

    private fun summary(geometry: Geometry): String = buildList {
        add(if (geometry.shapes.size == 1) page.i18n("%0 shape", geometry.shapes.size)
        else page.i18n("%0 shapes", geometry.shapes.size))
        val targets = geometry.targets.size
        add(if (targets == 1) page.i18n("%0 target", targets) else page.i18n("%0 targets", targets))
    }.joinToString(" · ")

    override fun refresh() {
        titleLabel.text = "${data.name} (G,${data.id})"
        summaryLabel.text = summary(data)
        enabledInput.checked = data.enabled
    }
}
