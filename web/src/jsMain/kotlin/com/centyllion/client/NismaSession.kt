package com.centyllion.client

import kotlinx.browser.window
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import org.w3c.dom.url.URLSearchParams

/** `nisma.json`, posé à côté de `version.json` : URL de l'application NISMA, vide = bouton masqué. */
@Serializable
data class NismaConfig(val url: String = "")

/** Message `postMessage` envoyé par NISMA à l'onglet NetBioDyn qui l'a ouvert. */
@Serializable
data class NismaModelPayload(
    val type: String = "",
    val version: Int = 0,
    val session: String = "",
    val nbd2: String = "",
    val source: String = "",
    val summary: JsonElement? = null,
    val notes: JsonElement? = null,
)

/** Réponse de `GET /api/handoff/<id>` (repli quand l'ouvrant n'est plus joignable). */
@Serializable
data class NismaHandoff(
    val ok: Boolean = false,
    val nbd2: String = "",
    val source: String = "",
    val session: String = "",
    val error: String = "",
)

/** Jeton de transfert à consommer au chargement de la page. */
class PendingHandoff(val origin: String, val id: String)

/**
 * Session liée à l'éditeur NISMA, sans authentification :
 *  - un nonce par onglet (sessionStorage) est transmis dans l'URL et exigé en retour ;
 *  - la source `.ni` voyage dans le fragment (`#source=`), jamais envoyée au serveur ;
 *  - le modèle compilé revient par `postMessage` (source = fenêtre ouverte par nous, origine
 *    exacte), ou par jeton éphémère à usage unique quand l'ouvrant n'est plus joignable.
 */
class NismaSession {

    var url: String = ""
        private set

    /** Origine de l'éditeur NISMA (`https://hôte[:port]`), calculée à partir de [url]. */
    var origin: String = ""
        private set

    private var nonce: String = ""
    private var nismaWindow: dynamic = null
    private var listener: ((dynamic) -> Unit)? = null

    val isConfigured: Boolean get() = url.isNotEmpty()

    fun configure(rawUrl: String) {
        url = rawUrl.trim()
        origin = if (url.isEmpty()) "" else originOf(url)
    }

    /** Ouvre NISMA dans un onglet lié, avec la source éventuelle en fragment. */
    fun open(source: String?) {
        if (!isConfigured) return
        nonce = newNonce()
        try { window.sessionStorage.setItem(SESSION_KEY, nonce) } catch (_: Throwable) { /* stockage indisponible */ }
        val params = URLSearchParams()
        params.append("from", "netbiodyn")
        params.append("nf_origin", originOf(window.location.href))
        params.append("nf_url", window.location.origin + window.location.pathname)
        params.append("session", nonce)
        val hash = if (source != null) "#source=" + base64UrlEncode(source) else ""
        val target = url.trimEnd('/') + "/?" + params.toString() + hash
        nismaWindow = js("window.open(target, 'nisma')")
    }

    /** Installe l'écouteur `message` une seule fois ; la validation est refaite à chaque message. */
    fun listen(onModel: (source: String, nbd2: String) -> Unit) {
        if (listener != null || !isConfigured) return
        val handler: (dynamic) -> Unit = { event -> handleMessage(event, onModel) }
        listener = handler
        window.asDynamic().addEventListener("message", handler)
    }

    private fun handleMessage(event: dynamic, onModel: (String, String) -> Unit) {
        val eventOrigin = event.origin as? String ?: return
        if (eventOrigin != origin) return
        val sourceWindow = event.source
        if (nismaWindow != null && sourceWindow != null &&
            (sourceWindow as Any?) !== (nismaWindow as Any?)
        ) return
        val rawData = event.data ?: return
        val text = try { js("JSON.stringify(rawData)") as String } catch (_: Throwable) { return }
        val payload = try {
            netbiodynJson.decodeFromString(NismaModelPayload.serializer(), text)
        } catch (_: Throwable) { return }
        if (payload.type != "nisma:model" || payload.version != 1) return
        if (payload.session.isEmpty() || payload.session != nonce) return
        if (payload.nbd2.isEmpty() || payload.nbd2.length > MAX_NBD2) return
        if (payload.source.length > MAX_SOURCE) return
        onModel(payload.source, payload.nbd2)
    }

    /**
     * Lit `from=nisma&handoff=…&nisma=…&session=…`, vérifie l'origine et le nonce de l'onglet,
     * puis efface ces paramètres de l'URL. Renvoie null si rien à consommer ou si c'est invalide.
     */
    fun pendingHandoff(): PendingHandoff? {
        if (!isConfigured) return null
        val params = try { URLSearchParams(window.location.search) } catch (_: Throwable) { return null }
        if (params.get("from") != "nisma") return null
        val id = params.get("handoff") ?: return null
        val paramsOrigin = originOf(params.get("nisma") ?: "")
        if (paramsOrigin.isEmpty() || paramsOrigin != origin) {
            clearSessionParams(params)
            return null
        }
        val sessionParam = params.get("session") ?: ""
        val stored = try { window.sessionStorage.getItem(SESSION_KEY) } catch (_: Throwable) { null }
        if (!stored.isNullOrEmpty() && sessionParam.isNotEmpty() && stored != sessionParam) {
            clearSessionParams(params)
            return null
        }
        clearSessionParams(params)
        return PendingHandoff(paramsOrigin, id)
    }

    private fun clearSessionParams(params: URLSearchParams) {
        for (key in SESSION_PARAMS) params.delete(key)
        val query = params.toString()
        val cleaned = window.location.pathname + (if (query.isNotEmpty()) "?" + query else "")
        try { window.history.replaceState(null, "", cleaned) } catch (_: Throwable) { /* historique indisponible */ }
    }

    private fun originOf(value: String): String {
        val candidate = value.trim()
        if (candidate.isEmpty()) return ""
        return js("(function () { try { return new URL(candidate).origin; } catch (e) { return ''; } })()") as String
    }

    private fun newNonce(): String =
        js("(function () { var bytes = new Uint8Array(16); crypto.getRandomValues(bytes); return Array.from(bytes, function (b) { return b.toString(16).padStart(2, '0'); }).join(''); })()") as String

    private fun base64UrlEncode(text: String): String =
        js("(function () { var bytes = new TextEncoder().encode(text); var binary = ''; for (var i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]); return btoa(binary).replace(/\\+/g, '-').replace(/\\//g, '_').replace(/=+$/, ''); })()") as String

    private companion object {
        const val SESSION_KEY = "nisma.session"
        val SESSION_PARAMS = listOf("from", "handoff", "nisma", "session")
        const val MAX_NBD2 = 5_000_000
        const val MAX_SOURCE = 1_000_000
    }
}
