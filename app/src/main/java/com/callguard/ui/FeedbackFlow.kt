package com.callguard.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.callguard.R
import com.callguard.domain.FeedbackItem
import com.callguard.domain.FeedbackKind
import com.callguard.domain.FeedbackRules

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedbackScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(FeedbackKind.BUG.name) }
    Column(Modifier.fillMaxSize()) {
        SubTopBar(title = stringResource(R.string.feedback_title), onBack = onBack)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.feedback_intro), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.feedback_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FeedbackKind.entries.forEach { option ->
                    FilterChip(
                        selected = kind == option.name,
                        onClick = { kind = option.name },
                        label = { Text(kindLabel(option)) },
                    )
                }
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(FeedbackRules.MAX_MESSAGE) },
                label = { Text(stringResource(R.string.feedback_hint)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                minLines = 5,
                supportingText = {
                    Text(stringResource(R.string.feedback_counter, text.length, FeedbackRules.MAX_MESSAGE))
                },
            )
            Button(
                onClick = {
                    if (vm.submitFeedback(FeedbackKind.valueOf(kind), text)) text = ""
                },
                enabled = text.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.feedback_submit)) }
            HorizontalDivider()
            Text(
                stringResource(R.string.feedback_queue_title, state.feedback.size),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                if (state.feedbackEndpointReady) {
                    stringResource(R.string.feedback_ready_note)
                } else {
                    stringResource(R.string.feedback_not_ready_note)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.lastFeedbackSentAt > 0L) {
                Text(
                    stringResource(R.string.feedback_last_sent, formatTime(state.lastFeedbackSentAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.feedback.isEmpty()) {
                Text(stringResource(R.string.feedback_queue_empty))
            } else {
                state.feedback.forEach { item ->
                    FeedbackRow(
                        item = item,
                        onManual = {
                            val first = item.message.lineSequence().firstOrNull().orEmpty().take(60)
                            val body = item.message.take(600) + if (item.message.length > 600) "…" else ""
                            ExternalLinks.openIssueDraft(
                                context,
                                "[${item.kind.wire}] $first",
                                body + "\n\n— CallGuard ${item.appVersion}",
                            )
                        },
                        onDelete = { vm.deleteFeedback(item.id) },
                    )
                }
            }
            if (state.feedbackEndpointReady) {
                Button(
                    onClick = vm::sendFeedbackNow,
                    enabled = state.feedback.isNotEmpty() && !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.feedback_send_now)) }
            }
            TextButton(onClick = { ExternalLinks.openFeedback(context) }) {
                Text(stringResource(R.string.feedback_open_issues))
            }
        }
    }
}

@Composable
private fun FeedbackRow(item: FeedbackItem, onManual: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.feedback_item_meta, kindLabel(item.kind), formatTime(item.createdAt)),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                )
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                }
            }
            Text(item.message, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (item.lastError.isNotBlank()) {
                Text(
                    stringResource(R.string.feedback_item_error, item.lastError),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (item.attempts >= FeedbackRules.MAX_REJECTIONS) {
                Text(
                    stringResource(R.string.feedback_item_stuck),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            TextButton(onClick = onManual) { Text(stringResource(R.string.feedback_manual)) }
        }
    }
}

@Composable
private fun kindLabel(kind: FeedbackKind): String = when (kind) {
    FeedbackKind.BUG -> stringResource(R.string.feedback_kind_bug)
    FeedbackKind.IDEA -> stringResource(R.string.feedback_kind_idea)
    FeedbackKind.OTHER -> stringResource(R.string.feedback_kind_other)
}
