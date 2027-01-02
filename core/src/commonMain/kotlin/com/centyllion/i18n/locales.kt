package com.centyllion.i18n

object Locales {

    val default: Locale = English
    val locales: List<Locale> = GeneratedLocales.locales

    fun resolve(locale: String): Locale {
        val normalized = locale.lowercase()
        return locales.find { it.name.equals(locale, ignoreCase = true) }
            ?: locales.find { it.name.substringBefore("-").lowercase() == normalized.substringBefore("-") }
            ?: default
    }
}


private val parameterRegex = Regex("%([0-9]+)")

interface Locale {
    val name: String
    val label: String

    /** Flag shown in the language selector. */
    val flag: String get() = when {
        name.lowercase().startsWith("fr") -> "🇫🇷"
        name.lowercase().startsWith("it") -> "🇮🇹"
        name.lowercase().startsWith("de") -> "🇩🇪"
        name.lowercase().startsWith("es") -> "🇪🇸"
        name.lowercase().startsWith("pt") -> "🇵🇹"
        name.lowercase().startsWith("ar") -> "🇸🇦"
        name.lowercase().startsWith("zh") -> "🇨🇳"
        name.lowercase().startsWith("ja") -> "🇯🇵"
        name.lowercase().startsWith("ko") -> "🇰🇷"
        else -> "🇬🇧"
    }

    /** True for right-to-left scripts (Arabic). */
    val isRtl: Boolean get() = name.lowercase().startsWith("ar")

    fun value(key: String): String?

    fun i18n(key: String, vararg parameters: Any): String {
        val result = value(key)
        if (key.isNotBlank() && result == null) println("Translation missing for '$key' in $name")
        return parameterRegex.replace(result ?: key) {
            it.groups[1]?.value?.toIntOrNull()?.let { parameters.getOrNull(it)?.toString() } ?: "%$it"
        }
    }
}
