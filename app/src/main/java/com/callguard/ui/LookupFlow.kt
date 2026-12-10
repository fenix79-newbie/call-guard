package com.callguard.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.callguard.R
import com.callguard.domain.CallLogTypes
import com.callguard.domain.PhoneNormalizer

/** Look up any number on Semak Mule, and see recent missed or unknown callers from the call log. */
@Composable
internal fun LookupScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var number by rememberSaveable { mutableStateOf("") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.refresh()
        vm.loadRecentCallers()
    }
    LaunchedEffect(state.callLogGranted) {
        if (state.callLogGranted) vm.loadRecentCallers()
    }
    val blocked = state.blocklist.map { it.number }.toSet()
    Column(Modifier.fillMaxSize()) {
        SubTopBar(title = stringResource(R.string.lookup_title), onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.lookup_help), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = number,
                        onValueChange = { number = it },
                        label = { Text(stringResource(R.string.lookup_number_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Button(
                        onClick = {
                            val trimmed = number.trim()
                            if (trimmed.isNotEmpty()) {
                                ExternalLinks.openSemakMule(context, PhoneNormalizer.normalize(trimmed).e164OrNull ?: trimmed)
                            }
                        },
                        enabled = number.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.lookup_check)) }
                    TextButton(
                        onClick = { vm.blockCaller(number) },
                        enabled = number.isNotBlank(),
                    ) { Text(stringResource(R.string.lookup_block)) }
                }
            }
            item {
                Text(stringResource(R.string.lookup_recent_title), style = MaterialTheme.typography.titleMedium)
            }
            if (!state.callLogGranted) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.lookup_perm_help))
                            Button(onClick = { permission.launch(Manifest.permission.READ_CALL_LOG) }) {
                                Text(stringResource(R.string.lookup_perm_button))
                            }
                        }
                    }
                }
            } else if (state.recentCallers.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.lookup_recent_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.recentCallers, key = { it.number }) { caller ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(caller.number, style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(
                                    R.string.lookup_calls,
                                    caller.count,
                                    callTypeLabel(caller.lastType),
                                    formatTime(caller.lastAtMillis),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row {
                                TextButton(onClick = { ExternalLinks.openSemakMule(context, caller.number) }) {
                                    Text(stringResource(R.string.semak_mule))
                                }
                                if (caller.number in blocked) {
                                    Text(
                                        stringResource(R.string.lookup_in_blocklist),
                                        modifier = Modifier.padding(start = 8.dp, top = 12.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                } else {
                                    TextButton(onClick = { vm.blockCaller(caller.number) }) {
                                        Text(stringResource(R.string.lookup_block))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun callTypeLabel(type: Int): String = when (type) {
    CallLogTypes.MISSED -> stringResource(R.string.call_type_missed)
    CallLogTypes.REJECTED -> stringResource(R.string.call_type_rejected)
    CallLogTypes.BLOCKED -> stringResource(R.string.call_type_blocked)
    else -> stringResource(R.string.call_type_incoming)
}
