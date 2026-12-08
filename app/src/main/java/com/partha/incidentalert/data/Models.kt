package com.partha.incidentalert.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** What to do when a rule matches. */
enum class RuleAction { SHEET, BUZZER, BOTH }

/**
 * A mapping from "which messages" to "what to do".
 *
 * Every filled-in filter must match (AND). Empty filters are ignored.
 * [keywords] is a comma-separated list; any one of them matching is enough (OR).
 */
data class Rule(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val enabled: Boolean = true,
    /** Package name such as com.whatsapp. Empty = any app. */
    val appPackage: String = "",
    /** Case-insensitive substring of the sender / chat title. Empty = any sender. */
    val senderContains: String = "",
    /** Comma-separated keywords, case-insensitive. Empty = any text. */
    val keywords: String = "",
    val action: RuleAction = RuleAction.BUZZER,
    /** Sound id, see [BuzzerSound]. Only used for BUZZER / BOTH. */
    val soundId: String = BuzzerSound.DEFAULT_ID,
    /** Stop by itself after this many seconds (0 = ring until stopped). */
    val autoStopSeconds: Int = 120,
) {
    fun keywordList(): List<String> =
        keywords.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("enabled", enabled)
        .put("appPackage", appPackage)
        .put("senderContains", senderContains)
        .put("keywords", keywords)
        .put("action", action.name)
        .put("soundId", soundId)
        .put("autoStopSeconds", autoStopSeconds)

    companion object {
        fun fromJson(o: JSONObject) = Rule(
            id = o.optString("id", UUID.randomUUID().toString()),
            name = o.optString("name"),
            enabled = o.optBoolean("enabled", true),
            appPackage = o.optString("appPackage"),
            senderContains = o.optString("senderContains"),
            keywords = o.optString("keywords"),
            action = runCatching { RuleAction.valueOf(o.optString("action")) }
                .getOrDefault(RuleAction.BUZZER),
            soundId = o.optString("soundId", BuzzerSound.DEFAULT_ID),
            autoStopSeconds = o.optInt("autoStopSeconds", 120),
        )

        fun listToJson(rules: List<Rule>): String =
            JSONArray().apply { rules.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(json: String?): List<Rule> {
            if (json.isNullOrBlank()) return emptyList()
            val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { fromJson(it) }
            }
        }
    }
}

/** A message pulled out of a notification. */
data class IncomingMessage(
    val appPackage: String,
    val appLabel: String,
    val sender: String,
    val text: String,
    val postedAt: Long,
)

/**
 * Sounds the buzzer can play. Built-in tones are synthesised on the device
 * (high-pitched by design); "uri:" ids point at a system ringtone/alarm
 * chosen with the Android sound picker.
 */
object BuzzerSound {
    const val DEFAULT_ID = "tone:beep3k"
    const val URI_PREFIX = "uri:"

    data class Tone(val id: String, val label: String)

    val builtIn = listOf(
        Tone("tone:beep3k", "High beep (3 kHz)"),
        Tone("tone:pulse4k", "Fast pulse (4 kHz)"),
        Tone("tone:siren", "Siren sweep (1.5 to 3.5 kHz)"),
        Tone("tone:chirp", "Double chirp (2.5 kHz)"),
        Tone("system:alarm", "Phone's default alarm"),
    )

    fun label(id: String, uriTitle: (String) -> String? = { null }): String =
        builtIn.firstOrNull { it.id == id }?.label
            ?: if (id.startsWith(URI_PREFIX)) uriTitle(id.removePrefix(URI_PREFIX)) ?: "Custom sound"
            else id
}
