package com.centyllion.nisma

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** `nisma.json`, posé à côté de `version.json` : URL absolue http(s) de NISMA ; vide/invalide = fonctionnalité inactive. */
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

/**
 * Règles pures du protocole NISMA ↔ NetBioDyn : origine, encodage de la source, validation des
 * messages et des réponses de jeton. Aucune dépendance au navigateur : testable sur JVM, et
 * partagée telle quelle par NismaSession (web).
 */
object NismaProtocol {

    const val PAYLOAD_TYPE = "nisma:model"
    const val PAYLOAD_VERSION = 1
    const val MAX_NBD2 = 5_000_000
    const val MAX_SOURCE = 1_000_000
    const val HASH_PREFIX = "nisma-handoff="
    const val MAX_HASH_HANDOFF_CHARS = 1_000_000

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    /**
     * Origine exacte `scheme://hôte[:port]` d'une URL, en minuscules, sans chemin, sans barre
     * finale ni port par défaut. Chaîne vide si l'URL n'est pas http(s) ou porte des identifiants
     * (`user@hôte`), ce qui n'a aucune raison d'être accepté par la session liée.
     */
    fun originOf(url: String): String {
        val trimmed = url.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return ""
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return ""
        val rest = trimmed.substring(schemeEnd + 3)
        val end = rest.indexOfAny(charArrayOf('/', '?', '#'))
        val authority = if (end < 0) rest else rest.substring(0, end)
        if (authority.isEmpty() || authority.contains('@')) return ""
        var hostPort = authority.lowercase()
        if (scheme == "http" && hostPort.endsWith(":80")) hostPort = hostPort.dropLast(3)
        if (scheme == "https" && hostPort.endsWith(":443")) hostPort = hostPort.dropLast(4)
        if (hostPort.isEmpty()) return ""
        return "$scheme://$hostPort"
    }

    fun normalizeOrigin(origin: String): String = origin.trim().trimEnd('/').lowercase()

    fun isAllowedOrigin(origin: String, allowed: List<String>): Boolean {
        val candidate = normalizeOrigin(origin)
        if (candidate.isEmpty()) return false
        return allowed.any { normalizeOrigin(it) == candidate }
    }

    /**
     * Vérifie un message `postMessage` reçu : type et version du protocole, nonce de l'onglet,
     * origine exacte de l'expéditeur, tailles du modèle et de la source.
     */
    fun acceptsModelPayload(
        payload: NismaModelPayload,
        expectedSession: String,
        eventOrigin: String,
        expectedOrigin: String,
    ): Boolean {
        if (payload.type != PAYLOAD_TYPE || payload.version != PAYLOAD_VERSION) return false
        if (expectedSession.isEmpty() || payload.session != expectedSession) return false
        val expected = normalizeOrigin(expectedOrigin)
        if (expected.isEmpty() || normalizeOrigin(eventOrigin) != expected) return false
        if (payload.nbd2.isEmpty() || payload.nbd2.length > MAX_NBD2) return false
        if (payload.source.length > MAX_SOURCE) return false
        return true
    }

    /** Vérifie la réponse d'un jeton : succès, tailles, et session égale à celle demandée. */
    fun acceptsHandoffResponse(handoff: NismaHandoff, expectedSession: String): Boolean {
        if (!handoff.ok) return false
        if (handoff.nbd2.isEmpty() || handoff.nbd2.length > MAX_NBD2) return false
        if (handoff.source.length > MAX_SOURCE) return false
        if (expectedSession.isNotEmpty() && handoff.session != expectedSession) return false
        return true
    }

    /**
     * Décode un texte base64url sans remplissage en UTF-8 ; null si l'entrée est invalide ou
     * trop longue. Sert au repli de transfert par fragment d'URL (`#nisma-handoff=…`).
     */
    fun base64UrlDecode(text: String): String? {
        if (text.length > MAX_HASH_HANDOFF_CHARS) return null
        val clean = text.trim()
        if (clean.isEmpty()) return ""
        val out = ByteArray((clean.length * 3) / 4 + 3)
        var outLen = 0
        var buffer = 0
        var bits = 0
        for (c in clean) {
            val value = when (c) {
                in 'A'..'Z' -> c - 'A'
                in 'a'..'z' -> c - 'a' + 26
                in '0'..'9' -> c - '0' + 52
                '-' -> 62
                '_' -> 63
                else -> return null
            }
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[outLen++] = ((buffer shr bits) and 0xFF).toByte()
            }
        }
        if (bits >= 6) return null
        return out.decodeToString(0, outLen)
    }

    /** Base64url sans remplissage d'un texte UTF-8 (fragment `#source=` de l'URL NISMA). */
    fun base64UrlEncode(text: String): String {
        val bytes = text.encodeToByteArray()
        val out = StringBuilder((bytes.size * 4 + 2) / 3)
        var i = 0
        while (i + 2 < bytes.size) {
            val n = ((bytes[i].toInt() and 0xFF) shl 16) or
                ((bytes[i + 1].toInt() and 0xFF) shl 8) or
                (bytes[i + 2].toInt() and 0xFF)
            out.append(ALPHABET[(n ushr 18) and 63])
            out.append(ALPHABET[(n ushr 12) and 63])
            out.append(ALPHABET[(n ushr 6) and 63])
            out.append(ALPHABET[n and 63])
            i += 3
        }
        val remaining = bytes.size - i
        if (remaining == 1) {
            val n = (bytes[i].toInt() and 0xFF) shl 16
            out.append(ALPHABET[(n ushr 18) and 63])
            out.append(ALPHABET[(n ushr 12) and 63])
        } else if (remaining == 2) {
            val n = ((bytes[i].toInt() and 0xFF) shl 16) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
            out.append(ALPHABET[(n ushr 18) and 63])
            out.append(ALPHABET[(n ushr 12) and 63])
            out.append(ALPHABET[(n ushr 6) and 63])
        }
        return out.toString()
    }
}
