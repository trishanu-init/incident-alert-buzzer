package com.partha.incidentalert.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.partha.incidentalert.buzzer.Buzzer
import com.partha.incidentalert.data.BuzzerSound
import com.partha.incidentalert.data.Rule
import com.partha.incidentalert.data.RuleAction
import com.partha.incidentalert.data.Store

/** A rule waiting to be opened in the editor (set from the Recent tab). */
object RuleDraft {
    var pending by mutableStateOf<Rule?>(null)
}

@Composable
fun RulesScreen(store: Store) {
    val rules by store.rules.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Rule?>(null) }
    val draft = RuleDraft.pending
    LaunchedEffect(draft) {
        if (draft != null) { editing = draft; RuleDraft.pending = null }
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Button(onClick = { editing = Rule() }, modifier = Modifier.fillMaxWidth()) { Text("Add rule") }
        Spacer(Modifier.padding(4.dp))
        if (rules.isEmpty()) {
            Text(
                "No rules yet. A rule says which messages to catch (app, sender, keywords) " +
                    "and what to do: add a row to your Google Sheet, sound the buzzer, or both.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rules, key = { it.id }) { rule ->
                RuleCard(rule, onToggle = { store.upsertRule(rule.copy(enabled = it)) }, onEdit = { editing = rule })
            }
        }
    }

    editing?.let { r ->
        RuleEditor(
            initial = r,
            isNew = rules.none { it.id == r.id },
            onSave = { store.upsertRule(it); editing = null },
            onDelete = { store.deleteRule(r.id); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun RuleCard(rule: Rule, onToggle: (Boolean) -> Unit, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    Card(onClick = onEdit, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(rule.name.ifBlank { "Untitled rule" }, style = MaterialTheme.typography.titleMedium)
                val filters = buildList {
                    add(if (rule.appPackage.isBlank()) "any app" else appLabel(ctx.packageManager, rule.appPackage))
                    if (rule.senderContains.isNotBlank()) add("from \"${rule.senderContains}\"")
                    if (rule.keywords.isNotBlank()) add("has: ${rule.keywords}")
                }
                Text(filters.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                val action = when (rule.action) {
                    RuleAction.SHEET -> "Add row to Google Sheet"
                    RuleAction.BUZZER -> "Buzzer: ${BuzzerSound.label(rule.soundId) { soundTitle(ctx, it) }}"
                    RuleAction.BOTH -> "Sheet + buzzer: ${BuzzerSound.label(rule.soundId) { soundTitle(ctx, it) }}"
                }
                Text(action, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Switch(checked = rule.enabled, onCheckedChange = onToggle)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuleEditor(
    initial: Rule,
    isNew: Boolean,
    onSave: (Rule) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    var r by remember { mutableStateOf(initial) }
    val apps = remember { installedApps(ctx.packageManager) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= 33)
                res.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            else @Suppress("DEPRECATION") res.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) r = r.copy(soundId = BuzzerSound.URI_PREFIX + uri)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New rule" else "Edit rule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(r.name, { r = r.copy(name = it) }, label = { Text("Rule name") }, singleLine = true)

                // App picker
                var appOpen by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = appOpen, onExpandedChange = { appOpen = it }) {
                    OutlinedTextField(
                        value = if (r.appPackage.isBlank()) "Any app" else appLabel(ctx.packageManager, r.appPackage),
                        onValueChange = {}, readOnly = true, label = { Text("App") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(appOpen) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(expanded = appOpen, onDismissRequest = { appOpen = false }) {
                        DropdownMenuItem(text = { Text("Any app") }, onClick = { r = r.copy(appPackage = ""); appOpen = false })
                        apps.forEach { (pkg, label) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { r = r.copy(appPackage = pkg); appOpen = false })
                        }
                    }
                }

                OutlinedTextField(
                    r.senderContains, { r = r.copy(senderContains = it) },
                    label = { Text("Sender or chat name contains") },
                    supportingText = { Text("Leave empty for anyone") }, singleLine = true,
                )
                OutlinedTextField(
                    r.keywords, { r = r.copy(keywords = it) },
                    label = { Text("Message contains any of") },
                    supportingText = { Text("Comma separated, e.g. down, outage, P1. Empty = any message") },
                )

                Text("Action", style = MaterialTheme.typography.titleSmall)
                listOf(
                    RuleAction.SHEET to "Add a row to Google Sheet",
                    RuleAction.BUZZER to "Sound the buzzer",
                    RuleAction.BOTH to "Both",
                ).forEach { (a, label) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(r.action == a) { r = r.copy(action = a) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = r.action == a, onClick = { r = r.copy(action = a) })
                        Text(label)
                    }
                }

                if (r.action != RuleAction.SHEET) {
                    var soundOpen by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(expanded = soundOpen, onExpandedChange = { soundOpen = it }) {
                        OutlinedTextField(
                            value = BuzzerSound.label(r.soundId) { soundTitle(ctx, it) },
                            onValueChange = {}, readOnly = true, label = { Text("Buzzer sound") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(soundOpen) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable),
                        )
                        ExposedDropdownMenu(expanded = soundOpen, onDismissRequest = { soundOpen = false }) {
                            BuzzerSound.builtIn.forEach { t ->
                                DropdownMenuItem(text = { Text(t.label) }, onClick = { r = r.copy(soundId = t.id); soundOpen = false })
                            }
                            DropdownMenuItem(text = { Text("Choose from phone sounds…") }, onClick = {
                                soundOpen = false
                                picker.launch(
                                    Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Buzzer sound")
                                )
                            })
                        }
                    }
                    Row {
                        OutlinedButton(onClick = {
                            Buzzer.start(ctx, r.soundId, "Preview", "Sound preview. Press a volume key to stop.", 5)
                        }) { Text("Preview 5 s") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { Buzzer.stop("preview") }) { Text("Stop") }
                    }
                    OutlinedTextField(
                        value = r.autoStopSeconds.toString(),
                        onValueChange = { v -> r = r.copy(autoStopSeconds = v.filter(Char::isDigit).take(4).toIntOrNull() ?: 0) },
                        label = { Text("Stop by itself after (seconds, 0 = never)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                    )
                }
                if (!isNew) TextButton(onClick = onDelete) { Text("Delete rule", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(r) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

internal fun appLabel(pm: PackageManager, pkg: String): String =
    runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)

private fun installedApps(pm: PackageManager): List<Pair<String, String>> {
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(launcher, 0)
        .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        .distinctBy { it.first }
        .sortedBy { it.second.lowercase() }
}

private fun soundTitle(ctx: android.content.Context, uri: String): String? =
    runCatching { RingtoneManager.getRingtone(ctx, Uri.parse(uri))?.getTitle(ctx) }.getOrNull()
