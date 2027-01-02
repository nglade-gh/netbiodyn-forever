package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.EntityModel
import com.centyllion.model.Measure
import kotlinx.browser.document
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLLabelElement
import org.w3c.dom.events.Event
import kotlin.properties.Delegates.observable

/**
 * Ligne d'une mesure dans l'explorateur, sous la section « Mesures ».
 *
 * Même architecture que les agents, les champs, les comportements et les modificateurs : la racine
 * est une [Column], si bien que la marque de sélection posée par l'éditeur (`is-selected`) tombe
 * exactement comme pour les autres objets.
 *
 * La ligne résume ce qui compte pour la lire d'un coup d'œil : combien de formes, combien de
 * propriétés, et la cadence quand elle n'est pas celle de chaque pas. Le témoin d'activité
 * allume ou éteint la mesure, exactement comme la case Active de son éditeur.
 */
class MeasureDisplayController(
    val page: BulmaPage,
    measure: Measure,
    model: EntityModel
) : Controller<Measure, EntityModel, Column> {

    var onDelete: () -> Unit = { }

    /** Called when the copy button of the row is clicked (the controller creates the copy). */
    var onDuplicate: () -> Unit = { }

    /** Called when the activity radio of the row is clicked. */
    var onEnabledChange: (Boolean) -> Unit = { }

    override var data: Measure by observable(measure) { _, old, new ->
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
     * On/Off radio of the measure. Native, because Bulma's Radio cannot be switched back by
     * clicking it, and because the run loop finds these inputs by their data attribute.
     */
    private val enabledInput: HTMLInputElement =
        (document.createElement("input") as HTMLInputElement).apply {
            type = "radio"
            name = "measure-enabled-${measure.uuid}"
            checked = measure.enabled
            setAttribute("data-measure-id", "${measure.id}")
        }

    private val enabledToggle = HtmlWrapper(
        (document.createElement("label") as HTMLLabelElement).apply {
            classList.add("radio")
            appendChild(enabledInput)
        }
    )

    val titleLabel = Label("${measure.name} (S,${measure.id})")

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
                left = listOf(enabledToggle, Icon("crosshairs"), titleLabel),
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
        titleLabel.text = "${data.name} (S,${data.id})"
        summaryLabel.text = summary(data)
        emptyIcon.hidden = data.shapes.isNotEmpty()
        enabledInput.checked = data.enabled
    }
}
