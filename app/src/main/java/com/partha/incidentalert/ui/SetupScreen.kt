package com.partha.incidentalert.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.partha.incidentalert.buzzer.Buzzer
import com.partha.incidentalert.data.BuzzerSound
import com.partha.incidentalert.data.SheetMode
import com.partha.incidentalert.data.Store
import com.partha.incidentalert.sheets.SheetWorker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SetupScreen(store: Store) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Re-check permissions every time the screen comes back from Settings.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { tick++ } }
    val hasListener = remember(tick) { Permissions.hasNotificationAccess(ctx) }
    val hasVolume = remember(tick) { Permissions.hasVolumeKeyService(ctx) }
    var canNotify by remember(tick) { mutableStateOf(Permissions.canPostNotifications(ctx)) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canNotify = it }

    val maxVolume by store.maxVolume.collectAsStateWithLifecycle()
    val paused by store.paused.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Permissions", style = MaterialTheme.typography.titleMedium)
        PermissionRow(
            "Notification access", "Needed to read incoming messages.", hasListener,
        ) { ctx.startActivity(Permissions.notificationAccessIntent()) }
        PermissionRow(
            "Volume keys stop the buzzer",
            "Turn on \"Incident Alert volume-key stop\" under Accessibility. Optional: without it, use the power button or the Stop button.",
            hasVolume,
        ) { ctx.startActivity(Permissions.accessibilityIntent()) }
        PermissionRow("Show notifications", "For the buzzer's Stop button.", canNotify) {
            if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        HorizontalDivider()
        Text("Buzzer", style = MaterialTheme.typography.titleMedium)
        SwitchRow("Turn alarm volume to max while ringing", maxVolume, store::setMaxVolume)
        SwitchRow("Pause all rules", paused, store::setPaused)
        Row {
            Button(onClick = { Buzzer.start(ctx, BuzzerSound.DEFAULT_ID, "Test", "Test buzzer. Press power or a volume key to stop.", 30) }) {
                Text("Test buzzer")
            }
        }
        Text(
            "Stops on: a volume key (needs the accessibility switch above), the power button " +
                "(detected as the screen turning on or off), the Stop button, or the rule's timer.",
            style = MaterialTheme.typography.bodySmall,
        )

        HorizontalDivider()
        SheetSection(store)
    }
}

@Composable
private fun SheetSection(store: Store) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val saved by store.sheet.collectAsStateWithLifecycle()
    var s by remember(saved) { mutableStateOf(saved) }
    val lastWork by WorkManager.getInstance(ctx)
        .getWorkInfosByTagFlow(SheetWorker.WORK_TAG)
        .collectAsStateWithLifecycle(emptyList())

    Text("Google Sheet", style = MaterialTheme.typography.titleMedium)
    Text(
        "Each matched message adds a row: Time, App, Sender, Message, Rule.",
        style = MaterialTheme.typography.bodySmall,
    )
    listOf(
        SheetMode.APPS_SCRIPT to "Apps Script link (easiest, no Cloud project)",
        SheetMode.SERVICE_ACCOUNT to "Sheets API with a service account key",
    ).forEach { (m, label) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = s.mode == m, onClick = { s = s.copy(mode = m) })
            Text(label)
        }
    }
    if (s.mode == SheetMode.APPS_SCRIPT) {
        Text(
            "In your sheet: Extensions › Apps Script, paste the script, Deploy › New deployment › " +
                "Web app, Execute as: Me, Who has access: Anyone. Paste the /exec link here.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(onClick = { clipboard.setText(AnnotatedString(APPS_SCRIPT_CODE)) }) { Text("Copy the script") }
        OutlinedTextField(s.scriptUrl, { s = s.copy(scriptUrl = it) }, label = { Text("Web app URL (…/exec)") }, modifier = Modifier.fillMaxWidth())
    } else {
        Text(
            "Create a service account in Google Cloud, enable the Sheets API, download a JSON key, " +
                "and share the sheet with the service account's email as Editor.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(s.spreadsheetId, { s = s.copy(spreadsheetId = it) }, label = { Text("Spreadsheet ID (from its URL)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(s.tabName, { s = s.copy(tabName = it) }, label = { Text("Tab name") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            s.serviceAccountJson, { s = s.copy(serviceAccountJson = it) },
            label = { Text("Service account JSON key") }, minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth(),
        )
    }
    Row {
        Button(onClick = { store.saveSheet(s) }) { Text("Save") }
        androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
        OutlinedButton(onClick = {
            store.saveSheet(s)
            val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            SheetWorker.enqueueRow(ctx, listOf(now, "Incident Alert", "Test", "Test row from the app", "Test"))
        }) { Text("Send test row") }
    }
    lastWork.maxByOrNull { it.runAttemptCount + (if (it.state.isFinished) 0 else 1000) }?.let { w ->
        val msg = when (w.state) {
            WorkInfo.State.SUCCEEDED -> "Last row: sent"
            WorkInfo.State.FAILED -> "Last row failed: ${w.outputData.getString(SheetWorker.KEY_ERROR) ?: "unknown error"}"
            WorkInfo.State.ENQUEUED -> if (w.runAttemptCount > 0) "Last row: retrying (attempt ${w.runAttemptCount})" else "Last row: waiting for network"
            WorkInfo.State.RUNNING -> "Last row: sending…"
            else -> "Last row: ${w.state.name.lowercase()}"
        }
        Text(msg, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PermissionRow(title: String, detail: String, granted: Boolean, onFix: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text((if (granted) "✓ " else "✗ ") + title, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
            if (!granted) Button(onClick = onFix) { Text("Allow") }
        }
    }
}

@Composable
private fun SwitchRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}

/** Paste into Extensions › Apps Script of the target sheet. */
const val APPS_SCRIPT_CODE = """function doPost(e) {
  var data = JSON.parse(e.postData.contents);
  var row = (data.row || []).map(function (v) {
    v = String(v);
    // Stop message text like "=..." from being run as a formula.
    return /^[=+\-@]/.test(v) ? "'" + v : v;
  });
  SpreadsheetApp.getActiveSpreadsheet().getSheets()[0].appendRow(row);
  return ContentService.createTextOutput("ok");
}
"""
