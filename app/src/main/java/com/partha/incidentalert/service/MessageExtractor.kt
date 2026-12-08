package com.partha.incidentalert.service

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.partha.incidentalert.data.IncomingMessage

/**
 * Turns a notification into zero or more messages.
 *
 * Chat apps (WhatsApp, Google Messages, Telegram, Signal...) use
 * MessagingStyle, which carries each message with its sender. Other apps
 * just have a title and text, which we treat as sender and message.
 */
object MessageExtractor {
    /** Messages older than this inside a re-posted conversation are ignored. */
    private const val MAX_AGE_MS = 2 * 60_000L

    fun extract(sbn: StatusBarNotification, pm: PackageManager): List<IncomingMessage> {
        val n = sbn.notification ?: return emptyList()
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return emptyList()

        val pkg = sbn.packageName
        val label = runCatching {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        val now = System.currentTimeMillis()

        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        if (style != null && style.messages.isNotEmpty()) {
            val convo = style.conversationTitle?.toString().orEmpty()
            return style.messages
                .filter { it.timestamp == 0L || now - it.timestamp <= MAX_AGE_MS }
                .mapNotNull { m ->
                    val text = m.text?.toString().orEmpty()
                    if (text.isBlank()) return@mapNotNull null
                    val who = m.person?.name?.toString()
                        ?: style.user.name?.toString().orEmpty()
                    val sender = when {
                        convo.isNotBlank() && who.isNotBlank() && convo != who -> "$convo: $who"
                        convo.isNotBlank() -> convo
                        else -> who
                    }
                    IncomingMessage(pkg, label, sender, text, if (m.timestamp > 0) m.timestamp else sbn.postTime)
                }
        }

        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return emptyList()
        return listOf(IncomingMessage(pkg, label, title, text, sbn.postTime))
    }
}
