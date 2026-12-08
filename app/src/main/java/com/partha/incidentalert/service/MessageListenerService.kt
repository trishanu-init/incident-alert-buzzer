package com.partha.incidentalert.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.partha.incidentalert.buzzer.Buzzer
import com.partha.incidentalert.data.IncomingMessage
import com.partha.incidentalert.data.LogEntry
import com.partha.incidentalert.data.RuleAction
import com.partha.incidentalert.data.RuleMatcher
import com.partha.incidentalert.data.Store
import com.partha.incidentalert.sheets.SheetWorker

/**
 * Android binds this service once you grant "Notification access" to the app.
 * Every new notification lands in [onNotificationPosted].
 */
class MessageListenerService : NotificationListenerService() {

    /** Recently handled messages, so a re-posted conversation does not fire twice. */
    private val seen = LinkedHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val messages = runCatching { MessageExtractor.extract(sbn, packageManager) }
            .onFailure { Log.w(TAG, "Could not read notification from ${sbn.packageName}", it) }
            .getOrDefault(emptyList())
        messages.filter(::firstTime).forEach(::handle)
    }

    private fun firstTime(m: IncomingMessage): Boolean {
        val key = "${m.appPackage}|${m.sender}|${m.text}|${m.postedAt / 1000}"
        val now = System.currentTimeMillis()
        synchronized(seen) {
            seen.entries.removeAll { now - it.value > 10 * 60_000L }
            if (seen.containsKey(key)) return false
            seen[key] = now
        }
        return true
    }

    private fun handle(m: IncomingMessage) {
        val store = Store.get(this)
        if (store.paused.value) {
            store.addLog(LogEntry(m.postedAt, m.appPackage, m.appLabel, m.sender, m.text, "paused"))
            return
        }
        val hits = RuleMatcher.matching(store.rules.value, m)
        val outcomes = mutableListOf<String>()

        hits.filter { it.action == RuleAction.SHEET || it.action == RuleAction.BOTH }
            .forEach { rule ->
                SheetWorker.enqueue(this, m, rule.name)
                outcomes += "sheet (${rule.name})"
            }

        hits.firstOrNull { it.action == RuleAction.BUZZER || it.action == RuleAction.BOTH }
            ?.let { rule ->
                Buzzer.start(
                    this, rule.soundId, rule.name,
                    "${m.appLabel} · ${m.sender}\n${m.text}", rule.autoStopSeconds,
                )
                outcomes += "buzzer (${rule.name})"
            }

        store.addLog(
            LogEntry(
                m.postedAt, m.appPackage, m.appLabel, m.sender, m.text,
                outcomes.joinToString().ifEmpty { "no rule matched" },
            )
        )
    }

    companion object {
        private const val TAG = "MessageListener"
    }
}
