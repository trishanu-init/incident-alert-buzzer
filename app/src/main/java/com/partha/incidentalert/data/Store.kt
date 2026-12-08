package com.partha.incidentalert.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** How rows reach Google Sheets. */
enum class SheetMode { APPS_SCRIPT, SERVICE_ACCOUNT }

data class SheetSettings(
    val mode: SheetMode = SheetMode.APPS_SCRIPT,
    /** Web app URL of the Apps Script deployment (APPS_SCRIPT mode). */
    val scriptUrl: String = "",
    /** Spreadsheet id from the sheet URL (SERVICE_ACCOUNT mode). */
    val spreadsheetId: String = "",
    /** Tab name, e.g. Sheet1 (SERVICE_ACCOUNT mode). */
    val tabName: String = "Sheet1",
    /** Full JSON key of the service account (SERVICE_ACCOUNT mode). */
    val serviceAccountJson: String = "",
) {
    val isConfigured: Boolean
        get() = when (mode) {
            SheetMode.APPS_SCRIPT -> scriptUrl.startsWith("https://")
            SheetMode.SERVICE_ACCOUNT -> spreadsheetId.isNotBlank() && serviceAccountJson.isNotBlank()
        }
}

data class LogEntry(
    val time: Long,
    val appPackage: String,
    val appLabel: String,
    val sender: String,
    val text: String,
    val outcome: String,
)

/**
 * Small SharedPreferences-backed store. Everything lives on the phone;
 * nothing is sent anywhere except the Sheets rows you configure.
 */
class Store private constructor(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("incident_alert", Context.MODE_PRIVATE)

    private val _rules = MutableStateFlow(Rule.listFromJson(prefs.getString(KEY_RULES, null)))
    val rules: StateFlow<List<Rule>> = _rules.asStateFlow()

    private val _sheet = MutableStateFlow(readSheet())
    val sheet: StateFlow<SheetSettings> = _sheet.asStateFlow()

    private val _log = MutableStateFlow(readLog())
    val log: StateFlow<List<LogEntry>> = _log.asStateFlow()

    private val _maxVolume = MutableStateFlow(prefs.getBoolean(KEY_MAX_VOLUME, true))
    val maxVolume: StateFlow<Boolean> = _maxVolume.asStateFlow()

    private val _paused = MutableStateFlow(prefs.getBoolean(KEY_PAUSED, false))
    /** When true, incoming messages are logged but no rule runs. */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    @Synchronized
    fun upsertRule(rule: Rule) {
        val list = _rules.value.toMutableList()
        val i = list.indexOfFirst { it.id == rule.id }
        if (i >= 0) list[i] = rule else list.add(rule)
        saveRules(list)
    }

    @Synchronized
    fun deleteRule(id: String) = saveRules(_rules.value.filterNot { it.id == id })

    private fun saveRules(list: List<Rule>) {
        prefs.edit().putString(KEY_RULES, Rule.listToJson(list)).apply()
        _rules.value = list
    }

    fun saveSheet(s: SheetSettings) {
        prefs.edit()
            .putString("sheet_mode", s.mode.name)
            .putString("sheet_script_url", s.scriptUrl.trim())
            .putString("sheet_id", s.spreadsheetId.trim())
            .putString("sheet_tab", s.tabName.trim())
            .putString("sheet_sa_json", s.serviceAccountJson.trim())
            .apply()
        _sheet.value = readSheet()
    }

    private fun readSheet() = SheetSettings(
        mode = runCatching { SheetMode.valueOf(prefs.getString("sheet_mode", "")!!) }
            .getOrDefault(SheetMode.APPS_SCRIPT),
        scriptUrl = prefs.getString("sheet_script_url", "") ?: "",
        spreadsheetId = prefs.getString("sheet_id", "") ?: "",
        tabName = prefs.getString("sheet_tab", "Sheet1") ?: "Sheet1",
        serviceAccountJson = prefs.getString("sheet_sa_json", "") ?: "",
    )

    fun setMaxVolume(v: Boolean) {
        prefs.edit().putBoolean(KEY_MAX_VOLUME, v).apply(); _maxVolume.value = v
    }

    fun setPaused(v: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSED, v).apply(); _paused.value = v
    }

    @Synchronized
    fun addLog(e: LogEntry) {
        val list = (listOf(e) + _log.value).take(MAX_LOG)
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject().put("t", it.time).put("p", it.appPackage).put("l", it.appLabel)
                    .put("s", it.sender).put("x", it.text).put("o", it.outcome)
            )
        }
        prefs.edit().putString(KEY_LOG, arr.toString()).apply()
        _log.value = list
    }

    fun clearLog() {
        prefs.edit().remove(KEY_LOG).apply(); _log.value = emptyList()
    }

    private fun readLog(): List<LogEntry> {
        val arr = runCatching { JSONArray(prefs.getString(KEY_LOG, "[]")) }.getOrNull()
            ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let {
                LogEntry(
                    it.optLong("t"), it.optString("p"), it.optString("l"),
                    it.optString("s"), it.optString("x"), it.optString("o"),
                )
            }
        }
    }

    companion object {
        private const val KEY_RULES = "rules"
        private const val KEY_LOG = "log"
        private const val KEY_MAX_VOLUME = "max_volume"
        private const val KEY_PAUSED = "paused"
        private const val MAX_LOG = 50

        @Volatile private var instance: Store? = null
        fun get(context: Context): Store =
            instance ?: synchronized(this) {
                instance ?: Store(context).also { instance = it }
            }
    }
}
