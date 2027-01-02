package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.EquationSystem
import com.centyllion.model.EntityModel
import com.centyllion.model.SYSTEM_KIND_FIELD
import com.centyllion.model.SYSTEM_KIND_FORMULA
import com.centyllion.model.SYSTEM_KIND_KERNEL
import com.centyllion.model.SYSTEM_KIND_ODE
import kotlinx.browser.document
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLLabelElement
import org.w3c.dom.events.Event
import kotlin.properties.Delegates.observable

/**
 * Ligne d'un système d'équations dans l'explorateur, sous la section « Systèmes d'équations ».
 *
 * Même anatomie que les lignes d'une mesure, d'une géométrie ou d'un export : témoin d'activité,
 * étiquette `Nom (id)`, résumé (nature et nombre d'équations ou noyau), duplication et suppression.
 * Le témoin radio allume ou éteint le système, exactement comme la case Active de son éditeur.
 */
class EquationSystemDisplayController(
    val page: BulmaPage,
    system: EquationSystem,
    model: EntityModel
) : Controller<EquationSystem, EntityModel, Column> {

    var onDelete: () -> Unit = { }

    /** Called when the copy button of the row is clicked (the controller creates the copy). */
    var onDuplicate: () -> Unit = { }

    /** Called when the activity radio of the row is clicked. */
    var onEnabledChange: (Boolean) -> Unit = { }

    override var data: EquationSystem by observable(system) { _, old, new ->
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
     * On/Off radio of the equation system. Native, like the other activation radios, so a second
     * click can switch it back.
     */
    private val enabledInput: HTMLInputElement =
        (document.createElement("input") as HTMLInputElement).apply {
            type = "radio"
            name = "system-enabled-${system.uuid}"
            checked = system.enabled
            setAttribute("data-system-id", "${system.id}")
        }

    private val enabledToggle = HtmlWrapper(
        (document.createElement("label") as HTMLLabelElement).apply {
            classList.add("radio")
            appendChild(enabledInput)
        }
    )

    val titleLabel = Label("${system.name} (${system.id})")

    val summaryLabel = Label(summary(system)).apply {
        root.classList.add("is-size-7", "has-text-grey")
        root.style.marginLeft = "0.75rem"
    }

    /** Marque des systèmes sans équation (ou sans noyau) : ils ne feront rien. */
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
                left = listOf(enabledToggle, Icon("calculator"), titleLabel),
                right = listOf(emptyIcon, summaryLabel, duplicateButton, deleteButton),
                mobile = true
            )
        )
    )

    private fun kindLabel(kind: String): String = page.i18n(when (kind) {
        SYSTEM_KIND_ODE -> "ODE"
        SYSTEM_KIND_FIELD -> "PDE"
        SYSTEM_KIND_FORMULA -> "Field formula"
        SYSTEM_KIND_KERNEL -> "Kernel"
        else -> kind
    })

    private fun empty(system: EquationSystem): Boolean = when (system.kind) {
        SYSTEM_KIND_KERNEL -> system.kernel == null
        else -> system.equations.isEmpty()
    }

    /** « EDO · 2 équations » / « Champ · 1 équation · dt 0.1 » / « Noyau · lenia ». */
    private fun summary(system: EquationSystem): String = buildList {
        add(kindLabel(system.kind))
        if (system.kind == SYSTEM_KIND_KERNEL) {
            add(system.kernel?.preset ?: page.i18n("no kernel"))
        } else {
            val count = system.equations.size
            add(if (count == 1) page.i18n("%0 equation", count) else page.i18n("%0 equations", count))
        }
        if (system.dt != 1.0) add("dt ${system.dt}")
    }.joinToString(" · ")

    override fun refresh() {
        titleLabel.text = "${data.name} (${data.id})"
        summaryLabel.text = summary(data)
        emptyIcon.hidden = !empty(data)
        enabledInput.checked = data.enabled
    }
}
