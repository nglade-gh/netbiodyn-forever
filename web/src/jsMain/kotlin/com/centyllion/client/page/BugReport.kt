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
import com.centyllion.client.netbiodynJson
import com.centyllion.model.ModelAndSimulation
import kotlinx.browser.window
import kotlinx.serialization.Serializable
import org.w3c.xhr.XMLHttpRequest

/** Public endpoints of the bug-report service, read from `bugreport.json`. */
@Serializable
data class BugReportConfig(
    val reportUrl: String = "",
    val adminUrl: String = "",
)

/** Payload sent to the bug-report service; every field is optional except [description]. */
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
 * The user only sees the description fields, the optional model and the Send/Cancel buttons:
 * the report is posted to the URL configured in `bugreport.json` (a service independent of
 * the static app, e.g. on VirtuLab). Without that file, the historical relative endpoints
 * `report.php` / `admin.php` next to the page are used (local `serve.py`). The administration
 * page is opened by the separate Admin button.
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
                    } else if (request.status.toInt() == 0) {
                        // statut 0 : requête bloquée (CORS, réseau) sans réponse HTTP
                        setStatus(
                            page.i18n("Sending failed. Please check your connection and try again."),
                            danger = true
                        )
                    } else {
                        setStatus(
                            page.i18n("Sending failed (HTTP %0). Please try again later.", request.status.toInt()),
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
                    page.i18n("Sending failed. Please check your connection and try again."),
                    danger = true
                )
            }
        }

        val sendButton = Button(page.i18n("Send"), Icon("paper-plane"), color = ElementColor.Primary) { send() }
        val cancelButton = Button(page.i18n("Cancel"), color = ElementColor.Light) { dialog?.active = false }

        val info = Section(
            p(page.i18n("The report is sent to the NetBioDyn team when you press Send.")),
            p(page.i18n("Technical information sent with the report: version, model name and grid size, page URL, browser and viewport.")),
            if (modelTooLarge) p(page.i18n("The current model is too large to be attached to the report; it will be sent without the model."))
            else p(page.i18n("The current model can be attached to the report so that the problem can be reproduced."))
        )

        val body = listOf<BulmaElement>(
            info,
            Field(Label(page.i18n("Description")), Control(description)),
            Field(Label(page.i18n("Steps to reproduce")), Control(steps)),
            Field(Label(page.i18n("Contact")), Control(contact)),
            Field(includeModel),
            status,
        )

        var card: ModalCard? = null
        card = ModalCard(
            page.i18n("Report a bug"),
            body,
            listOf<Button>(sendButton, cancelButton)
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

        private var configuredReportUrl: String = ""
        private var configuredAdminUrl: String = ""

        /** Reads `bugreport.json`; an absent or empty URL keeps the relative fallback. */
        fun configure(config: BugReportConfig?) {
            configuredReportUrl = config?.reportUrl?.trim().orEmpty()
            configuredAdminUrl = config?.adminUrl?.trim().orEmpty()
        }

        /**
         * Historical public service next to the release directories, used when no external
         * endpoint is configured (local `serve.py`, old deployments): the app is served from
         * `/forever/release-<sha>/` and reached `/forever/report.php` or `/forever/admin.php`.
         */
        private fun serviceBase(): String {
            val path = window.location.pathname
            return if (path.contains("/release-")) {
                path.substringBefore("/release-") + "/"
            } else {
                path.substring(0, path.lastIndexOf('/') + 1)
            }
        }

        fun endpoint(): String =
            if (configuredReportUrl.isNotEmpty()) configuredReportUrl else serviceBase() + "report.php"

        fun adminEndpoint(): String =
            if (configuredAdminUrl.isNotEmpty()) configuredAdminUrl else serviceBase() + "admin.php"
    }
}
