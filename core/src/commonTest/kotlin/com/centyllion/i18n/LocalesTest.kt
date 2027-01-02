package com.centyllion.i18n

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LocalesTest {

    @Test
    fun allSupportedLocalesAreListedAndResolved() {
        assertEquals(28, Locales.locales.size)
        assertEquals(Locales.locales.size, Locales.locales.map { it.name }.distinct().size)
        assertEquals(English, Locales.resolve("en-US"))
        assertEquals(French, Locales.resolve("fr-FR"))
        assertEquals(Italian, Locales.resolve("it-IT"))
        assertEquals(German, Locales.resolve("de-DE"))
        assertEquals(Spanish, Locales.resolve("es-ES"))
        assertEquals(Portuguese, Locales.resolve("pt-PT"))
        assertEquals(Arabic, Locales.resolve("ar-SA"))
        assertEquals(Chinese, Locales.resolve("zh-CN"))
        assertEquals(Japanese, Locales.resolve("ja-JP"))
        assertEquals(Korean, Locales.resolve("ko-KR"))
        assertEquals(Vietnamese, Locales.resolve("vi-VN"))
        assertEquals(Indonesian, Locales.resolve("id-ID"))
        assertEquals(Swahili, Locales.resolve("sw-KE"))
        assertEquals(Hindi, Locales.resolve("hi-IN"))
        assertEquals(Bengali, Locales.resolve("bn-BD"))
        assertEquals(Thai, Locales.resolve("th-TH"))
        assertEquals(Urdu, Locales.resolve("ur-PK"))
        assertEquals(Hausa, Locales.resolve("ha-NG"))
        assertEquals(Amharic, Locales.resolve("am-ET"))
        assertEquals(Turkish, Locales.resolve("tr-TR"))
        assertEquals(Persian, Locales.resolve("fa-IR"))
        assertEquals(Polish, Locales.resolve("pl-PL"))
        assertEquals(Ukrainian, Locales.resolve("uk-UA"))
        assertEquals(Romanian, Locales.resolve("ro-RO"))
        assertEquals(Wolof, Locales.resolve("wo-SN"))
        assertEquals(Kinyarwanda, Locales.resolve("rw-RW"))
        assertEquals(Quechua, Locales.resolve("qu-PE"))
        assertEquals(Guarani, Locales.resolve("gn-PY"))
        assertEquals(Portuguese, Locales.resolve("pt-BR"))
        assertEquals(English, Locales.resolve("xx-YY"))
    }

    @Test
    fun flagsAndDirectionFollowTheLanguage() {
        assertEquals("🇫🇷", French.flag)
        assertEquals("🇬🇧", English.flag)
        assertEquals("🇮🇹", Italian.flag)
        assertEquals("🇩🇪", German.flag)
        assertEquals("🇪🇸", Spanish.flag)
        assertEquals("🇵🇹", Portuguese.flag)
        assertEquals("🇸🇦", Arabic.flag)
        assertEquals("🇨🇳", Chinese.flag)
        assertEquals("🇯🇵", Japanese.flag)
        assertEquals("🇰🇷", Korean.flag)
        assertTrue(Arabic.isRtl)
        assertTrue(Urdu.isRtl)
        assertTrue(Persian.isRtl)
        assertEquals("🇻🇳", Vietnamese.flag)
        assertEquals("🇮🇷", Persian.flag)
        assertEquals("🇵🇪", Quechua.flag)
        assertTrue(!French.isRtl)
        assertTrue(!Chinese.isRtl)
        assertTrue(!Quechua.isRtl)
    }

    @Test
    fun everyLocaleTranslatesCoreUiKeysAndKeepsPlaceholders() {
        val keys = listOf(
            "Agent with id %0 doesn't exist",
            "New", "Load", "Model", "Simulation", "Language", "About", "Help",
            "Cancel", "Save", "Report a bug", "Copy (Ctrl+C)",
        )
        for (locale in Locales.locales) {
            for (key in keys) {
                val translated = locale.value(key)
                assertNotNull(translated, "${locale.name} misses '$key'")
                assertTrue(translated.isNotBlank(), "${locale.name} returns an empty value for '$key'")
                if ("%0" in key) assertTrue("%0" in translated, "${locale.name} drops %0 in '$key'")
            }
            if (locale !== English) {
                assertTrue(locale.value("Language") != "Language", "${locale.name} did not translate Language")
            }
        }
    }

    @Test
    fun everyLocaleTranslatesTutorialTextsAndButton() {
        val keys = listOf(
            "Tutorial",
            "Create a simple bacterias simulation",
            "A small model is created for you: one agent, one field and one behaviour.",
            "The tour starts from a fresh model and replaces the one you have open; the Undo button brings it back.",
        )
        for (locale in Locales.locales) {
            for (key in keys) {
                val translated = locale.value(key)
                assertNotNull(translated, "${locale.name} misses tutorial key '$key'")
                assertTrue(translated.isNotBlank(), "${locale.name} returns an empty tutorial value for '$key'")
                if (locale !== English && key != "Tutorial") {
                    assertTrue(translated != key, "${locale.name} did not translate tutorial key '$key'")
                }
            }
        }
    }
}
