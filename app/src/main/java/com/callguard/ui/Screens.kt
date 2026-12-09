package com.callguard.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.callguard.R
import com.callguard.domain.AppLanguage
import com.callguard.domain.BlockMode
import com.callguard.domain.DecisionAction
import com.callguard.domain.DecisionReason
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CallGuardScaffold(state: UiState, vm: AppViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val navColors = NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.primary,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.background) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    colors = navColors,
                    icon = { Icon(Icons.Filled.Home, contentDescription = stringResource(R.string.tab_home)) },
                    label = { Text(stringResource(R.string.tab_home)) },
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    colors = navColors,
                    icon = { Icon(Icons.Filled.Block, contentDescription = stringResource(R.string.tab_local)) },
                    label = { Text(stringResource(R.string.tab_local)) },
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    colors = navColors,
                    icon = { Icon(Icons.Filled.FilterAlt, contentDescription = stringResource(R.string.tab_sync)) },
                    label = { Text(stringResource(R.string.tab_sync)) },
                )
                NavigationBarItem(
                    selected = tab == 3,
                    onClick = { tab = 3 },
                    colors = navColors,
                    icon = { Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.tab_settings)) },
                    label = { Text(stringResource(R.string.tab_settings)) },
                )
            }
        },
    ) { padding ->
        val offer = state.updateOffer
        if (offer != null) {
            AlertDialog(
                onDismissRequest = vm::dismissUpdate,
                title = { Text(stringResource(R.string.update_title, offer.tag)) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(offer.notes.ifBlank { stringResource(R.string.update_notes_empty) })
                        if (offer.sizeBytes > 0L) {
                            Text(
                                stringResource(R.string.update_size, String.format(Locale.US, "%.1f", offer.sizeBytes / 1048576.0)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            stringResource(R.string.update_play_protect),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = vm::downloadUpdate, enabled = !state.busy) {
                        Text(stringResource(R.string.update_download))
                    }
                },
                dismissButton = {
                    TextButton(onClick = vm::dismissUpdate) { Text(stringResource(R.string.update_later)) }
                },
            )
        }
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            BannerCard(state, vm)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> HomeScreen(state, vm)
                    1 -> RulesScreen(state, vm)
                    2 -> RulesHost(state, vm)
                    else -> SettingsHost(state, vm)
                }
            }
        }
    }
}

@Composable
private fun BannerCard(state: UiState, vm: AppViewModel) {
    val banner = state.banner ?: return
    val text = when (banner.kind) {
        BannerKind.SKIPPED -> stringResource(R.string.banner_skipped)
        BannerKind.UPLOADED -> stringResource(R.string.banner_uploaded, banner.arg)
        BannerKind.PULLED -> stringResource(R.string.banner_pulled, banner.arg)
        BannerKind.AUTH -> stringResource(R.string.banner_auth)
        BannerKind.NETWORK -> stringResource(R.string.banner_network)
        BannerKind.CONFIG -> stringResource(R.string.banner_config, banner.detail)
        BannerKind.FAILED -> stringResource(R.string.banner_failed, banner.detail)
        BannerKind.SAVED -> stringResource(R.string.banner_saved)
        BannerKind.SUBS -> stringResource(R.string.banner_subs, banner.arg, banner.extra)
        BannerKind.BAD_NUMBER -> stringResource(R.string.banner_bad_number)
        BannerKind.BAD_URL -> stringResource(R.string.banner_bad_url)
        BannerKind.BAD_PREFIX -> stringResource(R.string.banner_bad_prefix)
        BannerKind.BAD_REGEX -> stringResource(R.string.banner_bad_regex)
        BannerKind.EMERGENCY -> stringResource(R.string.banner_emergency)
        BannerKind.COMMUNITY -> stringResource(R.string.banner_community, banner.arg)
        BannerKind.UP_TO_DATE -> stringResource(R.string.banner_up_to_date)
        BannerKind.NO_UPDATE -> stringResource(R.string.banner_no_update)
        BannerKind.UPDATE_PERMISSION -> stringResource(R.string.banner_update_permission)
        BannerKind.UPDATE_REFUSED -> stringResource(R.string.banner_update_refused, banner.detail)
        BannerKind.INSTALL_FAILED -> stringResource(R.string.banner_install_failed, banner.detail)
        BannerKind.FEEDBACK_QUEUED -> if (banner.arg == 1) {
            stringResource(R.string.banner_feedback_queued_ready)
        } else {
            stringResource(R.string.banner_feedback_queued_local)
        }
        BannerKind.FEEDBACK_SHORT -> stringResource(R.string.banner_feedback_short, banner.arg)
        BannerKind.FEEDBACK_FULL -> stringResource(R.string.banner_feedback_full, banner.arg)
        BannerKind.FEEDBACK_DUP -> stringResource(R.string.banner_feedback_dup)
        BannerKind.FEEDBACK_EMPTY -> stringResource(R.string.banner_feedback_empty)
        BannerKind.FEEDBACK_SENT -> stringResource(R.string.banner_feedback_sent, banner.arg, banner.extra)
        BannerKind.FEEDBACK_NOT_READY -> stringResource(R.string.banner_feedback_not_ready)
        BannerKind.FEEDBACK_RATE -> stringResource(R.string.banner_feedback_rate, banner.arg)
        BannerKind.FEEDBACK_FAILED -> stringResource(R.string.banner_feedback_failed, banner.detail)
        BannerKind.MERGED -> stringResource(R.string.banner_merged, banner.arg)
        BannerKind.RESTORED -> stringResource(R.string.banner_restored)
    }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f).padding(vertical = 12.dp))
            TextButton(onClick = vm::dismissBanner) { Text(stringResource(R.string.action_ignore)) }
        }
    }
}

@Composable
internal fun PermissionCard(state: UiState, vm: AppViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refresh()
    }
    val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.refresh()
        val missing = missingPermissions(context)
        if (missing.isNotEmpty()) permissions.launch(missing)
    }
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (state.roleHeld) stringResource(R.string.role_held) else stringResource(R.string.role_missing))
            PermRow(stringResource(R.string.perm_contacts), state.contactsGranted)
            PermRow(stringResource(R.string.perm_phone), state.phoneGranted)
            PermRow(stringResource(R.string.perm_notifications), state.notificationsGranted)
            Button(onClick = {
                val manager = context.getSystemService(RoleManager::class.java)
                if (manager != null && !manager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
                    role.launch(manager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                } else {
                    val missing = missingPermissions(context)
                    if (missing.isNotEmpty()) permissions.launch(missing)
                }
            }) { Text(stringResource(R.string.request_role)) }
        }
    }
}

@Composable
private fun PermRow(label: String, granted: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label)
        Text(if (granted) stringResource(R.string.perm_granted) else stringResource(R.string.perm_missing))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(state: UiState, vm: AppViewModel) {
    val context = LocalContext.current
    var number by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("telemarketer") }
    var allow by rememberSaveable { mutableStateOf("") }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text(stringResource(R.string.tab_local), style = MaterialTheme.typography.titleLarge) }
        item {
            OutlinedTextField(
                value = number,
                onValueChange = { number = it },
                label = { Text(stringResource(R.string.rules_number)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(stringResource(R.string.rules_note)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CategoryChip("scam", category, stringResource(R.string.category_scam)) { category = "scam" }
                CategoryChip("telemarketer", category, stringResource(R.string.category_telemarketer)) {
                    category = "telemarketer"
                }
                CategoryChip("spam", category, stringResource(R.string.category_spam)) { category = "spam" }
                CategoryChip("other", category, stringResource(R.string.category_other)) { category = "other" }
            }
            Button(onClick = {
                vm.addNumber(number, category, note)
                number = ""
                note = ""
            }) { Text(stringResource(R.string.rules_add)) }
        }
        if (state.blocklist.isEmpty()) {
            item { Text(stringResource(R.string.rules_empty)) }
        }
        items(state.blocklist, key = { it.number }) { entry ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(entry.number, style = MaterialTheme.typography.titleMedium)
                        Text("${categoryLabel(entry.category)} · ${entry.note}")
                        TextButton(
                            onClick = { ExternalLinks.openSemakMule(context, entry.number) },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                        ) { Text(stringResource(R.string.semak_mule)) }
                    }
                    IconButton(onClick = { vm.removeNumber(entry.number) }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                    }
                }
            }
        }
        if (state.mergedRecords.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.merged_title, state.mergedRecords.size),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.merged_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(state.mergedRecords, key = { "m-${it.entry.number}" }) { record ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(record.entry.number, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${categoryLabel(record.entry.category)} · ${record.entry.note}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TextButton(onClick = { vm.restoreMerged(record.entry.number) }) {
                            Text(stringResource(R.string.merged_restore))
                        }
                    }
                }
            }
        }
        item {
            val remaining = ((state.temporaryAllowUntil - System.currentTimeMillis()) / 60000L).toInt()
            if (remaining > 0) {
                Text(stringResource(R.string.temp_allow_active, remaining))
                TextButton(onClick = vm::clearTemporaryAllow) { Text(stringResource(R.string.temp_allow_clear)) }
            } else {
                Button(onClick = vm::temporaryAllowOneHour) { Text(stringResource(R.string.temp_allow)) }
            }
        }
        item { Text(stringResource(R.string.allowlist_title), style = MaterialTheme.typography.titleMedium) }
        item {
            OutlinedTextField(
                value = allow,
                onValueChange = { allow = it },
                label = { Text(stringResource(R.string.rules_number)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Button(onClick = {
                vm.addAllow(allow)
                allow = ""
            }) { Text(stringResource(R.string.allowlist_add)) }
        }
        if (state.allowlist.isEmpty()) {
            item { Text(stringResource(R.string.allowlist_empty)) }
        }
        items(state.allowlist, key = { "a-$it" }) { item ->
            DeletableRow(item) { vm.removeAllow(item) }
        }
    }
}

@Composable
private fun CategoryChip(value: String, selected: String, label: String, onClick: () -> Unit) {
    FilterChip(selected = selected == value, onClick = onClick, label = { Text(label) })
}

@Composable
internal fun DeletableRow(label: String, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
        }
    }
}

@Composable
internal fun reasonLabel(reason: DecisionReason): String = when (reason) {
    DecisionReason.SCREENING_DISABLED -> stringResource(R.string.reason_screening_disabled)
    DecisionReason.EMERGENCY -> stringResource(R.string.reason_emergency)
    DecisionReason.ALLOWLIST -> stringResource(R.string.reason_allowlist)
    DecisionReason.TEMPORARY_ALLOW -> stringResource(R.string.reason_temporary)
    DecisionReason.CONTACT_WHITELIST -> stringResource(R.string.reason_contact)
    DecisionReason.REPEATED_CALL -> stringResource(R.string.reason_repeated)
    DecisionReason.LOCAL_BLOCKLIST -> stringResource(R.string.reason_local)
    DecisionReason.HIDDEN_NUMBER -> stringResource(R.string.reason_hidden)
    DecisionReason.NON_MALAYSIA_INTERNATIONAL -> stringResource(R.string.reason_international)
    DecisionReason.PREFIX_RULE -> stringResource(R.string.reason_prefix)
    DecisionReason.REGEX_RULE -> stringResource(R.string.reason_regex)
    DecisionReason.REMOTE_RULE -> stringResource(R.string.reason_remote)
    DecisionReason.PENIPU -> stringResource(R.string.reason_penipu)
    DecisionReason.DEFAULT_ALLOW -> stringResource(R.string.reason_allow)
}

@Composable
private fun categoryLabel(category: String): String = when (category) {
    "scam" -> stringResource(R.string.category_scam)
    "telemarketer" -> stringResource(R.string.category_telemarketer)
    "spam" -> stringResource(R.string.category_spam)
    else -> category
}

internal fun formatTime(millis: Long): String {
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
}

internal fun permissionsReady(state: UiState): Boolean {
    return state.roleHeld && state.contactsGranted && state.phoneGranted && state.notificationsGranted
}

private fun missingPermissions(context: Context): Array<String> {
    val wanted = mutableListOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.READ_PHONE_STATE,
    )
    if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
    return wanted.filter {
        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
    }.toTypedArray()
}
