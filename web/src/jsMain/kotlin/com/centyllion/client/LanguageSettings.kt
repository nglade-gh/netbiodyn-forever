package com.centyllion.client

import kotlinx.browser.window

/** Options d'inclusion linguistique, mémorisées par le navigateur. */
data class LanguageInclusionSettings(
    val interfacePedagogy: Boolean = true,
    val terminology: Boolean = false,
    val commands: Boolean = false,
    val alphabet: String = "latin",
)

const val LANGUAGE_CORE_KEY = "netbiodynLanguageCore"
const val LANGUAGE_TERMINOLOGY_KEY = "netbiodynLanguageTerminology"
const val LANGUAGE_COMMANDS_KEY = "netbiodynLanguageCommands"
const val LANGUAGE_ALPHABET_KEY = "netbiodynAlphabet"

private fun readBoolean(key: String, default: Boolean): Boolean = try {
    when (window.localStorage.getItem(key)) {
        "true" -> true
        "false" -> false
        else -> default
    }
} catch (_: Throwable) {
    default
}

fun loadLanguageSettings(): LanguageInclusionSettings {
    val alphabet = try {
        window.localStorage.getItem(LANGUAGE_ALPHABET_KEY) ?: "latin"
    } catch (_: Throwable) {
        "latin"
    }
    return LanguageInclusionSettings(
        interfacePedagogy = readBoolean(LANGUAGE_CORE_KEY, true),
        terminology = readBoolean(LANGUAGE_TERMINOLOGY_KEY, false),
        commands = readBoolean(LANGUAGE_COMMANDS_KEY, false),
        alphabet = if (alphabet == "locale") "locale" else "latin",
    )
}

fun saveLanguageSettings(settings: LanguageInclusionSettings) {
    try {
        window.localStorage.setItem(LANGUAGE_CORE_KEY, settings.interfacePedagogy.toString())
        window.localStorage.setItem(LANGUAGE_TERMINOLOGY_KEY, settings.terminology.toString())
        window.localStorage.setItem(LANGUAGE_COMMANDS_KEY, settings.commands.toString())
        window.localStorage.setItem(LANGUAGE_ALPHABET_KEY, if (settings.alphabet == "locale") "locale" else "latin")
    } catch (_: Throwable) {
        // navigateur en mode privé : les réglages restent ceux de la session
    }
}
