package com.partha.incidentalert

import com.partha.incidentalert.data.IncomingMessage
import com.partha.incidentalert.data.Rule
import com.partha.incidentalert.data.RuleAction
import com.partha.incidentalert.data.RuleMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleMatcherTest {
    private val msg = IncomingMessage("com.whatsapp", "WhatsApp", "Ops Team: Rahul", "Server DOWN in prod", 0)

    @Test fun emptyRuleMatchesEverything() = assertTrue(RuleMatcher.matches(Rule(), msg))

    @Test fun disabledNeverMatches() = assertFalse(RuleMatcher.matches(Rule(enabled = false), msg))

    @Test fun appMustMatch() {
        assertTrue(RuleMatcher.matches(Rule(appPackage = "com.whatsapp"), msg))
        assertFalse(RuleMatcher.matches(Rule(appPackage = "org.telegram.messenger"), msg))
    }

    @Test fun senderIsCaseInsensitiveSubstring() {
        assertTrue(RuleMatcher.matches(Rule(senderContains = "ops team"), msg))
        assertTrue(RuleMatcher.matches(Rule(senderContains = "rahul"), msg))
        assertFalse(RuleMatcher.matches(Rule(senderContains = "Mom"), msg))
    }

    @Test fun anyKeywordIsEnough() {
        assertTrue(RuleMatcher.matches(Rule(keywords = "outage, down ,p1"), msg))
        assertFalse(RuleMatcher.matches(Rule(keywords = "outage,p1"), msg))
    }

    @Test fun allFiltersCombine() {
        assertFalse(RuleMatcher.matches(Rule(appPackage = "com.whatsapp", keywords = "outage"), msg))
        assertTrue(RuleMatcher.matches(Rule(appPackage = "com.whatsapp", senderContains = "ops", keywords = "down"), msg))
    }

    @Test fun jsonRoundTrip() {
        val rules = listOf(Rule(name = "a", keywords = "x,y", action = RuleAction.BOTH, soundId = "uri:content://x", autoStopSeconds = 0))
        assertEquals(rules, Rule.listFromJson(Rule.listToJson(rules)))
        assertEquals(emptyList<Rule>(), Rule.listFromJson("not json"))
    }
}
