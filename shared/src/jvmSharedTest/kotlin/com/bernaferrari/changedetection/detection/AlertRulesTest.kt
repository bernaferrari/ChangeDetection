package com.bernaferrari.changedetection.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertRulesTest {
    private val before = "North: Oak Street 5\nSouth: Elm Street 12"
    private val after = "North: Oak Street 5\nEast: Mill Road 48"

    private fun rule(input: AlertInput, phrase: String, contains: Boolean = true) = AlertCondition(input, contains, phrase)
    private fun matches(vararg conditions: AlertCondition, all: Boolean = false) = AlertRules(all, conditions.toList()).matches(before, after)

    @Test fun aPageWithoutConditionsAlertsAboutEveryChange() {
        assertTrue(AlertRules().matches(before, after))
        assertTrue("a blank row is not a condition yet", matches(rule(AlertInput.CURRENT, "  ")))
        assertFalse("a blank row does not satisfy the others", matches(rule(AlertInput.CURRENT, ""), rule(AlertInput.CURRENT, "missing")))
    }

    @Test fun eachInputReadsItsOwnText() {
        assertTrue(matches(rule(AlertInput.CURRENT, "Oak Street")))
        assertFalse(matches(rule(AlertInput.CURRENT, "Elm Street")))
        assertTrue(matches(rule(AlertInput.PREVIOUS, "Elm Street")))
        assertFalse(matches(rule(AlertInput.PREVIOUS, "Mill Road")))
        assertTrue(matches(rule(AlertInput.ADDED, "Mill Road")))
        assertFalse("text that was already there is not added", matches(rule(AlertInput.ADDED, "Oak Street")))
        assertTrue(matches(rule(AlertInput.REMOVED, "Elm Street")))
        assertFalse(matches(rule(AlertInput.REMOVED, "Oak Street")))
    }

    @Test fun absenceIsACondition() {
        assertTrue(matches(rule(AlertInput.CURRENT, "Elm Street", contains = false)))
        assertFalse(matches(rule(AlertInput.CURRENT, "Oak Street", contains = false)))
    }

    @Test fun conditionsCombineWithAnyOrAll() {
        val present = rule(AlertInput.CURRENT, "Mill Road")
        val missing = rule(AlertInput.CURRENT, "Elm Street")
        assertTrue(matches(present, missing))
        assertFalse(matches(present, missing, all = true))
        assertTrue(matches(present, missing.copy(contains = false), all = true))
    }

    @Test fun letterCaseAndSpacingAreIgnoredInEveryScript() {
        assertTrue(AlertRules(conditions = listOf(rule(AlertInput.CURRENT, " главна УЛИЦА "))).matches("", "Центар: Главна\u00A0 улица 7"))
    }

    @Test fun everyKindOfSpaceMatchesAnOrdinarySpace() {
        for (space in listOf("\u00A0", "\u2003", "\u2009", "\u202F", "\u3000", "\t", " \u202F ")) {
            val code = space.map { it.code.toString(16) }.toString()
            assertTrue(code, AlertRules(conditions = listOf(rule(AlertInput.CURRENT, "10 €"))).matches("", "Price: 10$space€"))
            assertTrue(code, AlertRules(conditions = listOf(rule(AlertInput.CURRENT, "10$space€"))).matches("", "Price: 10 €"))
        }
    }

    @Test fun aPhraseNeverMatchesAcrossTwoLines() {
        assertFalse(AlertRules(conditions = listOf(rule(AlertInput.CURRENT, "Street East"))).matches("", "Oak Street\nEast"))
    }

    @Test fun movedLinesAreNotAddedButARepeatedLineIs() {
        val added = AlertRules(conditions = listOf(rule(AlertInput.ADDED, "sold out")))
        assertFalse(added.matches("Sold out\nMonday", "Monday\nSold out"))
        assertTrue(added.matches("Sold out\nMonday", "Sold out\nMonday\nSold out"))
    }

    @Test fun rulesSurviveStorageAndDropBlankRows() {
        val rules = AlertRules(matchAll = true, listOf(rule(AlertInput.REMOVED, " \"In stock\" ", contains = false), rule(AlertInput.ADDED, "Главна")))
        val stored = rules.copy(conditions = rules.conditions + AlertCondition()).encode()
        assertEquals(rules.copy(conditions = listOf(rules.conditions[0].copy(phrase = "\"In stock\""), rules.conditions[1])), AlertRules.decode(stored))
        assertEquals("", AlertRules(conditions = listOf(AlertCondition())).encode())
    }

    @Test fun unreadableRulesAlertInsteadOfSilencingThePage() {
        for (stored in listOf("", "nonsense", "[]", "{\"conditions\":[{\"input\":\"FUTURE\",\"phrase\":\"x\"}]}")) {
            assertTrue(stored, AlertRules.decode(stored).matches(before, after))
        }
    }
}
