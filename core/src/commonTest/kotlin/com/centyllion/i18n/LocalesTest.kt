package com.centyllion.i18n

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LocalesTest {

    @Test
    fun allSupportedLocalesAreListedAndResolved() {
        assertEquals(10, Locales.locales.size)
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
        assertTrue(!French.isRtl)
        assertTrue(!Chinese.isRtl)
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
}
