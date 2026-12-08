package com.partha.incidentalert.data

/** Pure matching logic, kept free of Android types so it can be unit tested. */
object RuleMatcher {

    fun matches(rule: Rule, msg: IncomingMessage): Boolean {
        if (!rule.enabled) return false
        if (rule.appPackage.isNotBlank() &&
            !rule.appPackage.trim().equals(msg.appPackage, ignoreCase = true)
        ) return false
        if (rule.senderContains.isNotBlank() &&
            !msg.sender.contains(rule.senderContains.trim(), ignoreCase = true)
        ) return false
        val keywords = rule.keywordList()
        if (keywords.isNotEmpty()) {
            val haystack = msg.text
            if (keywords.none { haystack.contains(it, ignoreCase = true) }) return false
        }
        return true
    }

    /** All enabled rules that match, in the order they appear in the list. */
    fun matching(rules: List<Rule>, msg: IncomingMessage): List<Rule> =
        rules.filter { matches(it, msg) }
}
