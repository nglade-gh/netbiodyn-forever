package com.centyllion.i18n

import com.centyllion.expression.IdentifierRules
import com.centyllion.expression.ParsingException
import com.centyllion.expression.parseExpression
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InclusionTest {

    @Test
    fun interfaceAndTerminologyCanBeDisabledIndependently() {
        val oldCore = Locales.interfacePedagogy
        val oldTerms = Locales.terminology
        val oldCommands = Locales.commands
        try {
            Locales.interfacePedagogy = false
            Locales.terminology = false
            assertNull(Italian.value("New"), "interface levels off => fallback to source keys")
            assertNull(Italian.commandValue("AddAgent"), "commands off by default")
            Locales.commands = true
            assertNotNull(Italian.commandValue("AddAgent"))
            Locales.terminology = true
            val species = Italian.terminology["species"]
            assertNotNull(species)
            assertEquals(species, Italian.value("species"))
            Locales.interfacePedagogy = true
            val newLabel = Italian.value("New")
            assertNotNull(newLabel)
            assertTrue(newLabel != "New")
        } finally {
            Locales.interfacePedagogy = oldCore
            Locales.terminology = oldTerms
            Locales.commands = oldCommands
        }
    }

    @Test
    fun unicodeIdentifiersAreAcceptedOnlyInLocaleAlphabetMode() {
        val old = IdentifierRules.allowUnicode
        try {
            IdentifierRules.allowUnicode = false
            assertFailsWith<ParsingException> { "سيارة + 1".parseExpression() }
            IdentifierRules.allowUnicode = true
            "سيارة + 1".parseExpression()
        } finally {
            IdentifierRules.allowUnicode = old
        }
    }
}
