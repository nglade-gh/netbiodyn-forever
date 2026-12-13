package com.centyllion.model

import com.centyllion.expression.EvaluationException
import com.centyllion.expression.Value
import com.centyllion.expression.parseExpression
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Opérations de texte et de booléens : `subStr`/`extract`, `insert`, `add`/`+`, `asNumeric`
 * (avec ses encodages) et `and`/`or`/`xor`/`not`.
 */
class TextFunctionsTest {

    private fun value(expression: String): Value = NetbioDynEvaluator(null).evaluate(expression.parseExpression())

    // ---- extraction

    @Test
    fun substringStartsAtOneLikeR() {
        assertEquals("bcd", value("""subStr("abcdef", 2, 3)""").toString())
        assertEquals("abcdef", value("""subStr("abcdef", 1)""").toString())
        // au-delà de la fin : chaîne vide, pas d'exception
        assertEquals("", value("""subStr("abc", 9, 2)""").toString())
    }

    @Test
    fun extractIsAnAliasOfSubString() {
        assertEquals("bcd", value("""extract("abcdef", 2, 3)""").toString())
    }

    // ---- insertion et concaténation

    @Test
    fun insertPutsTextAtPosition() {
        assertEquals("aXYbc", value("""insert("abc", 2, "XY")""").toString())
        assertEquals("XYabc", value("""insert("abc", 1, "XY")""").toString())
        assertEquals("abcXY", value("""insert("abc", 4, "XY")""").toString())
    }

    @Test
    fun plusConcatenatesStringsAndNumbers() {
        assertEquals("ab", value("\"a\" + \"b\"").toString())
        assertEquals("a1", value("\"a\" + 1").toString())
        assertEquals("a1.5", value("\"a\" + 1.5").toString())
    }

    @Test
    fun addSumsNumbersAndConcatenatesWhenAStringIsInvolved() {
        assertEquals(5f, value("add(2, 3)").float)
        assertEquals("a2", value("""add("a", 2)""").toString())
    }

    // ---- booléens

    @Test
    fun logicalFunctionsCoverXorAndNot() {
        assertEquals(false, value("and(true, false)").boolean)
        assertEquals(true, value("or(true, false)").boolean)
        assertEquals(true, value("xor(true, false)").boolean)
        assertEquals(false, value("xor(true, true)").boolean)
        assertEquals(false, value("not(true)").boolean)
    }

    @Test
    fun xorRefusesNumbersAndStrings() {
        assertFailsWith<EvaluationException> { value("xor(1, 2)") }
        assertFailsWith<EvaluationException> { value("""xor("a", "b")""") }
    }

    // ---- conversion chaîne -> nombre

    @Test
    fun asNumericParsesAWholeNumber() {
        assertEquals(12.5f, value("""asNumeric("12.5")""").float)
        assertEquals(12.5f, value("""as.numeric("12.5")""").float)
    }

    @Test
    fun asNumericReadsTheLeadingNumberInPrefixMode() {
        assertEquals(12f, value("""asNumeric("12abc", "prefix")""").float)
        assertEquals(0f, value("""asNumeric("abc", "prefix")""").float)
    }

    @Test
    fun asNumericHashIsStableAndInRange() {
        val first = value("""asNumeric("A", "hash")""").float
        val again = value("""asNumeric("A", "hash")""").float
        val other = value("""asNumeric("B", "hash")""").float
        assertEquals(first, again)
        assertTrue(first in 0f..1f, "hash must stay in [0, 1], got $first")
        assertTrue(first != other, "two different texts must not share the same hash")
    }

    @Test
    fun asNumericWholeKeepsTheHashAsAnInteger() {
        val a = value("""asNumeric("abc", "whole")""").float
        val again = value("""asNumeric("abc", "whole")""").float
        val b = value("""asNumeric("abd", "whole")""").float
        assertEquals(a, again, "l'empreinte entière doit être stable")
        assertTrue(a > 1f, "l'empreinte entière n'est pas ramenée dans [0, 1] : $a")
        assertTrue(a != b, "deux textes doivent donner deux empreintes différentes")
    }

    @Test
    fun asNumericLengthCountsCharacters() {
        assertEquals(3f, value("""asNumeric("abc", "length")""").float)
    }

    // ---- longueur et accès par indice

    @Test
    fun lengthCountsCharacters() {
        assertEquals(3f, value("""length("abc")""").float)
        assertEquals(0f, value("""length("")""").float)
    }

    @Test
    fun bracketsReadTheCharacterAtOneBasedIndex() {
        assertEquals("b", value(""""abcdef"[2]""").toString())
        assertEquals("f", value(""""abcdef"[6]""").toString())
        // hors bornes : chaîne vide
        assertEquals("", value(""""abcdef"[9]""").toString())
        assertEquals("", value(""""abcdef"[0]""").toString())
    }

    @Test
    fun bracketsWorkOnAComputedString() {
        assertEquals("f", value("""subStr("abcdef", 4, 3)[3]""").toString())
        assertEquals("d", value("""extract("abcdef", 2)[3]""").toString())
    }

    @Test
    fun anUnknownEncodingIsRefused() {
        assertFailsWith<EvaluationException> { value("""asNumeric("x", "nope")""") }
    }

    @Test
    fun parseRefusesTextThatIsNotANumber() {
        assertFailsWith<EvaluationException> { value("""asNumeric("12abc")""") }
    }
}
