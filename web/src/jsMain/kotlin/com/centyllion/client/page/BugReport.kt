package com.centyllion.client.page

import bulma.BulmaElement
import bulma.Button
import bulma.Control
import bulma.ElementColor
import bulma.Field
import bulma.Icon
import bulma.Input
import bulma.Label
import bulma.ModalCard
import bulma.Section
import bulma.Size
import bulma.TextArea
import bulma.extension.Switch
import bulma.p
import com.centyllion.client.download
import com.centyllion.client.netbiodynJson
import com.centyllion.client.stringHref
import com.centyllion.model.ModelAndSimulation
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.serialization.Serializable
import org.w3c.dom.HTMLTextAreaElement
import org.w3c.xhr.XMLHttpRequest

/** Payload sent to `report.php`; every field is optional except [description]. */
@Serializable
data class BugReport(
    val description: String,
    val steps: String = "",
    val contact: String = "",
    val modelName: String = "",
    val modelIncluded: Boolean = false,
    val model: String = "",
    val versionSha: String = "",
    val versionDate: String = "",
    val distribution: String = "",
    val url: String = "",
    val userAgent: String = "",
    val language: String = "",
    val screen: String = "",
)

/**
 * "Report a bug" window of the main page.
 *
 * The app has no backend of its own: the report is posted to the static `report.php` placed
 * next to the release directories on the web server (`/forever/report.php`). The user always
 * keeps a fallback — copy or download the report, and download the current model — so a missing
 * endpoint or an offline copy of the page never loses a report.
 */
class BugReportDialog(
    private val page: ShowPage,
    private val model: ModelAndSimulation,
    private val versionSha: String,
    private val versionDate: String,
    private val distributionName: String,
) {

    private var dialog: ModalCard? = null

    /** Serialised model, kept only when it is small enough to travel in a report. */
    private val modelJson: String? = run {
        val encoded = runCatching {
            netbiodynJson.encodeToString(ModelAndSimulation.serializer(), model)
        }.getOrNull() ?: return@run null
        if (encoded.length <= MAX_MODEL_CHARS) encoded else null
    }

    private val modelTooLarge: Boolean = modelJson == null

    fun show() {
        val description = TextArea(
            "", placeholder = page.i18n("Describe the problem you met..."), rows = "5"
        ).apply {
            root.style.width = "100%"
            root.style.minWidth = "420px"
        }
        val steps = TextArea(
            "", placeholder = page.i18n("What were you doing? (steps to reproduce, expected/actual result)"), rows = "4"
        ).apply { root.style.width = "100%" }
        val contact = Input(
            "", placeholder = page.i18n("Your name or e-mail (optional)"), rounded = true
        ).apply { root.style.width = "100%" }
        val includeModel = Switch(
            text = page.i18n("Include the current model"),
            checked = modelJson != null,
            rounded = true,
            size = Size.Small
        ).apply {
            if (modelTooLarge) {
                checked = false
                disabled = true
            }
        }
        val status = p(classes = "help")
        status.hidden = true
        val preview = TextArea("", rows = "10").apply {
            root.style.width = "100%"
            root.style.fontFamily = "monospace"
            root.style.fontSize = "11px"
            root.hidden = true
        }

        fun setStatus(text: String, danger: Boolean = false) {
            status.text = text
            status.hidden = false
            if (danger) status.root.classList.add("has-text-danger")
            else status.root.classList.remove("has-text-danger")
        }

        fun build(): BugReport {
            val withModel = includeModel.checked && modelJson != null
            return BugReport(
                description = description.value.trim(),
                steps = steps.value.trim(),
                contact = contact.value.trim(),
                modelName = model.model.name,
                modelIncluded = withModel,
                model = if (withModel) modelJson ?: "" else "",
                versionSha = versionSha,
                versionDate = versionDate,
                distribution = distributionName,
                url = window.location.href,
                userAgent = window.navigator.asDynamic().userAgent as? String ?: "",
                language = window.navigator.asDynamic().language as? String ?: "",
                screen = "${window.asDynamic().innerWidth}x${window.asDynamic().innerHeight}",
            )
        }

        fun reportText(report: BugReport): String = buildString {
            appendLine("NetBioDyn — ${page.i18n("Bug report")}")
            appendLine("-----------------------------")
            appendLine("Distribution: ${report.distribution}")
            appendLine("Version: ${report.versionSha.ifBlank { "?" }} (${report.versionDate.ifBlank { "?" }})")
            appendLine()
            appendLine("Description:")
            appendLine(report.description)
            if (report.steps.isNotBlank()) {
                appendLine()
                appendLine("Steps / expected / actual:")
                appendLine(report.steps)
            }
            if (report.contact.isNotBlank()) {
                appendLine()
                appendLine("Contact: ${report.contact}")
            }
            appendLine()
            appendLine("Model: ${report.modelName.ifBlank { "(unnamed)" }}")
            appendLine("Grid: ${model.simulation.width} × ${model.simulation.height}")
            appendLine("Model included: ${if (report.modelIncluded) "yes" else "no"}")
            appendLine("URL: ${report.url}")
            appendLine("Browser: ${report.userAgent}")
            appendLine("Language: ${report.language}")
            appendLine("Viewport: ${report.screen}")
            appendLine()
            appendLine("JSON:")
            appendLine(netbiodynJson.encodeToString(BugReport.serializer(), report))
        }

        fun copy(text: String, onDone: (Boolean) -> Unit) {
            val clipboard = window.navigator.asDynamic().clipboard
            if (clipboard != null && clipboard != undefined) {
                val promise = clipboard.writeText(text)
                if (promise != null) {
                    promise.then({ _: dynamic -> onDone(true) }, { _: dynamic -> onDone(false) })
                    return
                }
            }
            val area = document.createElement("textarea") as HTMLTextAreaElement
            area.value = text
            area.style.position = "fixed"
            area.style.opacity = "0"
            document.body?.appendChild(area)
            area.focus()
            area.select()
            val ok = runCatching { document.asDynamic().execCommand("copy") as? Boolean ?: false }.getOrDefault(false)
            document.body?.removeChild(area)
            onDone(ok)
        }

        fun send() {
            val report = build()
            if (report.description.isBlank()) {
                setStatus(page.i18n("Please describe the problem first."), danger = true)
                return
            }
            val request = XMLHttpRequest()
            request.open("POST", endpoint(), true)
            request.setRequestHeader("Content-Type", "application/json")
            request.onreadystatechange = {
                if (request.readyState.toInt() == 4) {
                    if (request.status.toInt() in 200..299) {
                        dialog?.active = false
                        notification(page.i18n("Bug report sent. Thank you!"), ElementColor.Success, 4000)
                    } else {
                        setStatus(
                            page.i18n("Sending failed (HTTP %0). Copy or download the report and send it by e-mail.", request.status.toInt()),
                            danger = true
                        )
                    }
                }
            }
            try {
                request.send(netbiodynJson.encodeToString(BugReport.serializer(), report))
                setStatus(page.i18n("Sending..."))
            } catch (error: Throwable) {
                setStatus(
                    page.i18n("Sending failed. Copy or download the report and send it to nicolas.glade@gmail.com."),
                    danger = true
                )
            }
        }

        val copyButton = Button(page.i18n("Copy report")) {
            copy(reportText(build())) { ok ->
                if (ok) setStatus(page.i18n("Report copied to clipboard."))
                else {
                    preview.value = reportText(build())
                    preview.root.hidden = false
                    setStatus(page.i18n("Copy failed: select the text below and copy it with Ctrl+C."), danger = true)
                }
            }
        }
        val downloadButton = Button(page.i18n("Download report")) {
            download("netbiodyn-bug-report.txt", stringHref(reportText(build())))
            setStatus(page.i18n("Report downloaded."))
        }
        val modelButton = Button(page.i18n("Download model")) {
            val content = modelJson ?: runCatching {
                netbiodynJson.encodeToString(ModelAndSimulation.serializer(), model)
            }.getOrNull()
            if (content != null) {
                val stem = model.model.name.ifBlank { "model" }.replace(Regex("[^A-Za-z0-9_.-]+"), "_")
                download("$stem.nbd2", stringHref(content))
                setStatus(page.i18n("Model downloaded."))
            }
        }
        val sendButton = Button(page.i18n("Send"), Icon("paper-plane"), color = ElementColor.Primary) { send() }
        val closeButton = Button(page.i18n("Close")) { dialog?.active = false }

        val info = Section(
            p(page.i18n("The report is sent to the NetBioDyn team. Nothing is sent without your action: you can also copy or download it and send it by e-mail.")),
            p(page.i18n("Technical information sent with the report: version, model name and grid size, page URL, browser and viewport.")),
            if (modelTooLarge) p(page.i18n("The current model is too large to be attached automatically; use Download model and send the file by e-mail."))
            else p(page.i18n("The current model can be attached to the report so that the problem can be reproduced."))
        )

        val body = listOf<BulmaElement>(
            info,
            Field(Label(page.i18n("Description")), Control(description)),
            Field(Label(page.i18n("Steps to reproduce")), Control(steps)),
            Field(Label(page.i18n("Contact")), Control(contact)),
            Field(includeModel),
            status,
            preview,
        )

        var card: ModalCard? = null
        card = ModalCard(
            page.i18n("Report a bug"),
            body,
            listOf<Button>(copyButton, downloadButton, modelButton, sendButton, closeButton)
        ) { closed ->
            closed.root.parentNode?.removeChild(closed.root)
            if (dialog === closed) dialog = null
        }
        dialog = card
        page.root.appendChild(card.root)
        card.active = true
    }

    companion object {
        /** Above this size the model is not attached to the JSON payload. */
        const val MAX_MODEL_CHARS = 250_000

        /**
         * Public endpoint next to the release directories: the app is served from
         * `/forever/release-<sha>/` and posts to `/forever/report.php`.
         */
        fun endpoint(): String {
            val path = window.location.pathname
            val base = if (path.contains("/release-")) {
                path.substringBefore("/release-") + "/"
            } else {
                path.substring(0, path.lastIndexOf('/') + 1)
            }
            return base + "report.php"
        }
    }
}
