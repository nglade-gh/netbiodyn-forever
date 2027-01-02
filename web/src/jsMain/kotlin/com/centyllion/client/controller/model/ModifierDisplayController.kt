package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.*
import kotlinx.browser.document
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLLabelElement
import org.w3c.dom.events.Event
import kotlin.properties.Delegates.observable

/**
 * Row of a simulation modifier in the explorer. Same architecture as the entities, the fields
 * and the behaviours: the controller root is a [Column], so the selection mark applied by the
 * editor (`is-selected`) works exactly as it does for the other objects.
 */
class ModifierDisplayController(
    val page: BulmaPage,
    modifier: SimulationModifier,
    model: EntityModel
) : Controller<SimulationModifier, EntityModel, Column> {

    var onDelete: () -> Unit = { }

    /** Called when the copy button of the row is clicked (the controller creates the copy). */
    var onDuplicate: () -> Unit = { }

    var onEnabledChange: (Boolean) -> Unit = { }

    override var data: SimulationModifier by observable(modifier) { _, old, new ->
        if (old != new) {
            titleLabel.text = "${new.name} (M,${new.id})"
            probabilityButton.text = new.probability.toString()
            enabledInput.checked = new.enabled
            refresh()
        }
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
     * On/Off radio of the modifier. Native, because Bulma's Radio cannot be switched back by
     * clicking it, and because the run loop finds these inputs by their data attribute.
     */
    private val enabledInput: HTMLInputElement =
        (document.createElement("input") as HTMLInputElement).apply {
            type = "radio"
            name = "modifier-enabled-${modifier.uuid}"
            checked = modifier.enabled
            setAttribute("data-modifier-id", "${modifier.id}")
        }

    private val enabledToggle = HtmlWrapper(
        (document.createElement("label") as HTMLLabelElement).apply {
            classList.add("radio")
            appendChild(enabledInput)
        }
    )

    val titleLabel = Label("${modifier.name} (M,${modifier.id})")

    /** Probability, displayed like the behaviour probabilities. */
    val probabilityButton: Button = textButton(
        modifier.probability.toString(), rounded = true,
        color = ElementColor.Success, size = Size.Small
    )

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
                left = listOf(enabledToggle, titleLabel),
                right = listOf(probabilityButton, duplicateButton, deleteButton),
                mobile = true
            )
        )
    )

    override fun refresh() {
        titleLabel.text = "${data.name} (M,${data.id})"
        probabilityButton.text = data.probability.toString()
        enabledInput.checked = data.enabled
    }
}
