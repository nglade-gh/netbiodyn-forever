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

/** Réponse de la sonde `report.php?health=1` : le service de signalement est configuré et opérationnel. */
@Serializable
data class BugReportHealth(
    val ok: Boolean = false,
    val service: String = "",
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
 * the static app, e.g. on VirtuLab). Without a complete file, or when the health probe fails,
 * the feature is shown as inactive; there is no relative fallback. The administration page is
 * opened by the separate Admin button after the same probe.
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

        /** Vrai seulement si `bugreport.json` fournit deux URLs absolues http(s). */
        val isConfigured: Boolean
            get() = configuredReportUrl.isNotEmpty() && configuredAdminUrl.isNotEmpty()

        /** Lit `bugreport.json` ; absent ou incomplet = fonctionnalité inactive (pas de repli relatif). */
        fun configure(config: BugReportConfig?) {
            configuredReportUrl = validEndpoint(config?.reportUrl)
            configuredAdminUrl = validEndpoint(config?.adminUrl)
        }

        private fun validEndpoint(raw: String?): String {
            val value = raw?.trim().orEmpty()
            if (value.isEmpty()) return ""
            val lower = value.lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return ""
            return value
        }

        /**
         * Vérifie le backend de signalement avant d'ouvrir la fenêtre ou la console :
         * GET reportUrl?health=1 doit répondre 200 avec {ok:true, service:"netbiodyn-bugreport"}.
         * Le contrôle CORS est celui de la requête réelle : une origine absente de
         * `allowed_origins` fait échouer la sonde et affiche la fenêtre « fonctionnalité inactive ».
         */
        fun verifyBackend(onResult: (Boolean) -> Unit) {
            if (!isConfigured) {
                onResult(false)
                return
            }
            val base = configuredReportUrl
            val url = base + (if (base.contains("?")) "&" else "?") + "health=1"
            val request = XMLHttpRequest()
            var done = false
            var timer = -1
            fun finish(ok: Boolean) {
                if (done) return
                done = true
                if (timer >= 0) window.clearTimeout(timer)
                onResult(ok)
            }
            request.open("GET", url, true)
            request.setRequestHeader("Accept", "application/json")
            request.onreadystatechange = {
                if (request.readyState.toInt() == 4) {
                    val ok = if (request.status.toInt() in 200..299) {
                        try {
                            val health = netbiodynJson.decodeFromString<BugReportHealth>(request.responseText)
                            health.ok && health.service == "netbiodyn-bugreport"
                        } catch (_: Throwable) {
                            false
                        }
                    } else false
                    finish(ok)
                }
            }
            timer = window.setTimeout({
                finish(false)
                try { request.abort() } catch (_: Throwable) { /* déjà terminée */ }
            }, 5000)
            try {
                request.send()
            } catch (_: Throwable) {
                finish(false)
            }
        }

        fun endpoint(): String = configuredReportUrl

        fun adminEndpoint(): String = configuredAdminUrl
    }
}
