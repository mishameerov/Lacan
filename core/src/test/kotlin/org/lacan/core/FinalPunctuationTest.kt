package org.lacan.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FinalPunctuationTest {
    @Test fun onlyChangesTheFinalPeriod() {
        assertEquals("Первое. Второе", FinalPunctuation.apply("Первое. Второе.", false))
        assertEquals("Первое. Второе.", FinalPunctuation.apply("Первое. Второе", true))
        assertEquals("Готово.", FinalPunctuation.apply("Готово.", true))
    }
    @Test fun preservesQuestionsExclamationsAndEllipses() {
        for (text in listOf("Да?", "Да!", "Да?!", "Да...", "Да…")) {
            assertEquals(text, FinalPunctuation.apply(text, false))
            assertEquals(text, FinalPunctuation.apply(text, true))
        }
    }
    @Test fun handlesClosingQuotesAndEmptyText() {
        assertEquals("«Готово»", FinalPunctuation.apply("«Готово.»", false))
        assertEquals("«Готово»", FinalPunctuation.apply("«Готово».", false))
        assertEquals("«Готово?»", FinalPunctuation.apply("«Готово?»", true))
        assertEquals("«Готово».", FinalPunctuation.apply("«Готово»", true))
        assertEquals("", FinalPunctuation.apply("  ", true))
        assertEquals("", FinalPunctuation.apply(".", false))
    }
}
