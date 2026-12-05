package com.personalmusic.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

data class LocalImportProgress(
    val total: Int,
    val added: Int = 0,
    val alreadyAdded: Int = 0,
    val failures: List<String> = emptyList(),
    val running: Boolean = true,
    val stopped: Boolean = false,
) {
    val completed get() = added + alreadyAdded + failures.size
    val pending get() = total - completed
    val fraction get() = completed.toFloat() / total
}

data class DriveImportFeedback(
    val summary: String,
    val issues: List<String> = emptyList(),
)

@Composable
fun LocalImportCard(progress: LocalImportProgress, onDismiss: () -> Unit) {
    var showIssues by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when {
                    progress.running -> "Adding songs"
                    progress.stopped -> "Import stopped"
                    else -> "Import finished"
                },
                style = MaterialTheme.typography.titleSmall,
            )
            LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
            val percent = progress.completed * 100L / progress.total
            val counts = buildList {
                add("${progress.added} added")
                add("${progress.pending} pending")
                if (progress.alreadyAdded > 0) add("${progress.alreadyAdded} already in library")
                if (progress.failures.isNotEmpty()) add("${progress.failures.size} failed")
            }
            Text("$percent% · ${counts.joinToString(" · ")}")
            if (progress.stopped) Text("Songs added before the error are still in your library.",
                color = MaterialTheme.colorScheme.error)
            if (progress.failures.isNotEmpty()) {
                TextButton(onClick = { showIssues = true }) { IconLabel(Icons.Filled.Info, "View failed files") }
            }
            if (!progress.running) {
                TextButton(onClick = onDismiss) { IconLabel(Icons.Filled.Close, "Dismiss") }
            }
        }
    }
    if (showIssues) IssueDialog("Files that could not be added", progress.failures) { showIssues = false }
}

@Composable
fun DriveImportStatus(feedback: DriveImportFeedback, onDismiss: () -> Unit) {
    var showIssues by remember(feedback) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(feedback.summary, color = if (feedback.issues.isEmpty()) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.error)
        if (feedback.issues.isNotEmpty()) {
            TextButton(onClick = { showIssues = true }) {
                IconLabel(Icons.Filled.Info, if (feedback.issues.size == 1) "Show error" else "Show ${feedback.issues.size} errors")
            }
        }
        TextButton(onClick = onDismiss) { IconLabel(Icons.Filled.Close, "Dismiss") }
    }
    if (showIssues) IssueDialog("Google Drive import details", feedback.issues) { showIssues = false }
}

@Composable
private fun IssueDialog(title: String, issues: List<String>, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                issues.forEach { issue -> Text(issue) }
            }
        },
        confirmButton = { TextButton(onClick = close) { IconLabel(Icons.Filled.Check, "Done") } },
    )
}
