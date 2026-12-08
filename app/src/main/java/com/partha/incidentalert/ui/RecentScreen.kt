package com.partha.incidentalert.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.partha.incidentalert.data.Rule
import com.partha.incidentalert.data.Store
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The last 50 messages the app saw, so you can check what it reads and build rules from them. */
@Composable
fun RecentScreen(store: Store, onMakeRule: () -> Unit) {
    val log by store.log.collectAsStateWithLifecycle()
    val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Messages seen", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = store::clearLog) { Text("Clear") }
        }
        if (log.isEmpty()) Text("Nothing yet. Grant notification access in Setup, then send yourself a message.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(log) { e ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text("${e.appLabel} · ${e.sender}", style = MaterialTheme.typography.titleSmall)
                        Text(e.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${fmt.format(Date(e.time))} · ${e.outcome}",
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                RuleDraft.pending = Rule(
                                    name = e.sender.take(30),
                                    appPackage = e.appPackage,
                                    senderContains = e.sender,
                                )
                                onMakeRule()
                            }) { Text("Make rule") }
                        }
                    }
                }
            }
        }
    }
}
