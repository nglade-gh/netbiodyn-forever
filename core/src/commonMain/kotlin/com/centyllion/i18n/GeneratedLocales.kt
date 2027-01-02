package com.centyllion.i18n

/** Généré par tools/generate_langues.py depuis les modules JSON de web/webroot/langues — ne pas éditer à la main. */
class MapLocale(
    override val name: String,
    override val label: String,
    override val flag: String,
    private val rtl: Boolean,
    private val values: Map<String, String>,
    override val terminology: Map<String, String>,
    override val commands: Map<String, String>,
) : Locale {
    override val isRtl: Boolean get() = rtl
    override fun value(key: String): String? {
        if (Locales.terminology) terminology[key]?.let { return it }
        if (Locales.interfacePedagogy) return values[key]
        return null
    }
}

object GeneratedLocales {
    val locales: List<Locale> = listOf(English, French, Italian, German, Spanish, Portuguese, Arabic, Chinese, Japanese, Korean, Vietnamese, Indonesian, Swahili, Hindi, Bengali, Thai, Urdu, Hausa, Amharic, Turkish, Persian, Polish, Ukrainian, Romanian, Wolof, Kinyarwanda, Quechua, Guarani)
}
