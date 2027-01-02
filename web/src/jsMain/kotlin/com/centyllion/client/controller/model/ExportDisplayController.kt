package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.Export
import com.centyllion.model.ExportSeparator
import com.centyllion.model.EntityModel
import kotlinx.browser.document
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLLabelElement
import org.w3c.dom.events.Event
import kotlin.properties.Delegates.observable

/**
 * Ligne d'un export dans l'explorateur, sous le cadre bleu des courbes : témoin d'activité,
 * étiquette `Nom (X,id)`, résumé (colonnes, séparateur, fichier), bouton d'écriture du CSV,
 * duplication et suppression. Même anatomie que la ligne d'une mesure ou d'une géométrie.
 */
class ExportDisplayController(
    val page: BulmaPage,
    export: Export,
    model: EntityModel
) : Controller<Export, EntityModel, Column> {

    var onDelete: () -> Unit = { }

    /** Called when the copy button of the row is clicked (the controller creates the copy). */
    var onDuplicate: () -> Unit = { }

    /** Called when the activity radio of the row is clicked. */
    var onEnabledChange: (Boolean) -> Unit = { }

    /** Called when the CSV button of the row is clicked. */
    var onWriteCsv: () -> Unit = { }

    override var data: Export by observable(export) { _, old, new ->
        if (old != new) refresh()
    }

    override var context: EntityModel by observable(model) { _, old, new ->
        if (old != new) refresh()
    }

    override var readOnly: Boolean by observable(false) { _, _, new ->
        enabledInput.disabled = new
        deleteButton.disabled = new
        duplicateButton.disabled = new
        writeCsvButton.disabled = new
    }

    /** On/Off radio of the export. Native, like the other activation radios. */
    private val enabledInput: HTMLInputElement =
        (document.createElement("input") as HTMLInputElement).apply {
            type = "radio"
            name = "export-enabled-${export.uuid}"
            checked = export.enabled
            setAttribute("data-export-id", "${export.id}")
        }

    private val enabledToggle = HtmlWrapper(
        (document.createElement("label") as HTMLLabelElement).apply {
            classList.add("radio")
            appendChild(enabledInput)
        }
    )

    val titleLabel = Label("${export.name} (X,${export.id})")

    /** « 3 colonnes · ';' · export_0.csv » */
    val summaryLabel = Label(summary(export)).apply {
        root.classList.add("is-size-7", "has-text-grey")
        root.style.marginLeft = "0.75rem"
    }

    val emptyIcon = Icon("exclamation-triangle", color = TextColor.Warning)

    val writeCsvButton = iconButton(Icon("file-csv", Size.Small), ElementColor.Info, true, size = Size.Small) {
        onWriteCsv()
    }.apply { root.title = page.i18n("Write the CSV of this export") }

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
        writeCsvButton.root.addEventListener("click", { event: Event -> event.stopPropagation() })
        duplicateButton.root.addEventListener("click", { event: Event -> event.stopPropagation() })
        deleteButton.root.addEventListener("click", { event: Event -> event.stopPropagation() })
    }

    override val container = Column(
        Box(
            Level(
                left = listOf(enabledToggle, Icon("file-csv"), titleLabel),
                right = listOf(emptyIcon, summaryLabel, writeCsvButton, duplicateButton, deleteButton),
                mobile = true
            )
        )
    )

    private fun separatorLabel(separator: ExportSeparator): String = when (separator) {
        ExportSeparator.Tab -> page.i18n("Tabulation")
        else -> "'${separator.character}'"
    }

    private fun summary(export: Export): String = buildList {
        add(if (export.columns.size == 1) page.i18n("%0 column", export.columns.size)
        else page.i18n("%0 columns", export.columns.size))
        add(separatorLabel(export.separator))
        add(export.csvFileName)
    }.joinToString(" · ")

    override fun refresh() {
        titleLabel.text = "${data.name} (X,${data.id})"
        summaryLabel.text = summary(data)
        emptyIcon.hidden = data.columns.isNotEmpty()
        enabledInput.checked = data.enabled
    }
}
