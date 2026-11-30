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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Filled.Home, contentDescription = stringResource(R.string.tab_home)) },
                    label = { Text(stringResource(R.string.tab_home)) },
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Filled.Block, contentDescription = stringResource(R.string.tab_local)) },
                    label = { Text(stringResource(R.string.tab_local)) },
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Filled.CloudSync, contentDescription = stringResource(R.string.tab_sync)) },
                    label = { Text(stringResource(R.string.tab_sync)) },
                )
                NavigationBarItem(
                    selected = tab == 3,
                    onClick = { tab = 3 },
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
                text = { Text(offer.notes.ifBlank { stringResource(R.string.update_notes_empty) }) },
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
                    2 -> SyncScreen(state, vm)
                    else -> SettingsScreen(state, vm)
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
    }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f).padding(vertical = 12.dp))
            TextButton(onClick = vm::dismissBanner) { Text(stringResource(R.string.action_ignore)) }
        }
    }
}

@Composable
fun HomeScreen(state: UiState, vm: AppViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Switch(
                    checked = state.screeningEnabled,
                    onCheckedChange = vm::setScreening,
                    modifier = Modifier.scale(1.8f),
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    if (state.screeningEnabled) stringResource(R.string.status_on) else stringResource(R.string.status_off),
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
        }
        if (!permissionsReady(state)) {
            item { PermissionCard(state, vm) }
        }
        item { Text(stringResource(R.string.recent_title), style = MaterialTheme.typography.titleMedium) }
        if (state.history.isEmpty()) {
            item { Text(stringResource(R.string.recent_empty)) }
        }
        items(state.history, key = { "${it.atMillis}-${it.reason}-${it.number}" }) { entry ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(entry.number ?: stringResource(R.string.number_hidden), style = MaterialTheme.typography.titleMedium)
                    val action = if (entry.action == DecisionAction.BLOCK) {
                        stringResource(R.string.action_block)
                    } else {
                        stringResource(R.string.action_allow)
                    }
                    Text("$action · ${reasonLabel(entry.reason)}")
                    Text(formatTime(entry.atMillis), style = MaterialTheme.typography.bodySmall)
                    val number = entry.number
                    if (entry.action == DecisionAction.BLOCK && number != null) {
                        TextButton(onClick = { vm.allowBlocked(number) }) {
                            Text(stringResource(R.string.false_positive))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(state: UiState, vm: AppViewModel) {
    val context = LocalContext.current
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refresh()
    }
    val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.refresh()
        val missing = missingPermissions(context)
        if (missing.isNotEmpty()) permissions.launch(missing)
    }
    Card(Modifier.fillMaxWidth()) {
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
                    }
                    IconButton(onClick = { vm.removeNumber(entry.number) }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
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
private fun DeletableRow(label: String, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
        }
    }
}

@Composable
fun SyncScreen(state: UiState, vm: AppViewModel) {
    var url by rememberSaveable { mutableStateOf("") }
    var prefix by rememberSaveable { mutableStateOf("") }
    var regex by rememberSaveable { mutableStateOf("") }
    var worker by rememberSaveable(state.workerUrl) { mutableStateOf(state.workerUrl) }
    var owner by rememberSaveable(state.githubOwner) { mutableStateOf(state.githubOwner) }
    var repo by rememberSaveable(state.githubRepo) { mutableStateOf(state.githubRepo) }
    var branch by rememberSaveable(state.githubBranch) { mutableStateOf(state.githubBranch) }
    var path by rememberSaveable(state.githubPath) { mutableStateOf(state.githubPath) }
    var token by rememberSaveable { mutableStateOf("") }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(stringResource(R.string.rules_prefix), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = prefix,
                onValueChange = { prefix = it },
                label = { Text(stringResource(R.string.rules_prefix_hint)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Button(onClick = {
                vm.addPrefix(prefix)
                prefix = ""
            }) { Text(stringResource(R.string.rules_add_short)) }
        }
        items(state.prefixes, key = { "p-$it" }) { item ->
            DeletableRow(item) { vm.removePrefix(item) }
        }
        item {
            Text(stringResource(R.string.rules_regex), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = regex,
                onValueChange = { regex = it },
                label = { Text(stringResource(R.string.rules_regex_hint)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Button(onClick = {
                vm.addRegex(regex)
                regex = ""
            }) { Text(stringResource(R.string.rules_add_short)) }
        }
        items(state.regexes, key = { "r-$it" }) { item ->
            DeletableRow(item) { vm.removeRegex(item) }
        }
        item {
            SwitchRow(stringResource(R.string.toggle_hidden), state.blockHidden, vm::setBlockHidden)
            SwitchRow(stringResource(R.string.toggle_international), state.blockInternational, vm::setBlockInternational)
        }
        item {
            Text(stringResource(R.string.sync_subscriptions), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.sync_subscriptions_help))
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(stringResource(R.string.sync_url_hint)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Button(onClick = {
                vm.addSubscription(url)
                url = ""
            }) { Text(stringResource(R.string.sync_add_url)) }
        }
        if (state.subscriptions.isEmpty()) {
            item { Text(stringResource(R.string.sync_empty)) }
        }
        items(state.subscriptions, key = { it.url }) { sub ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sub.url, Modifier.weight(1f))
                    Switch(checked = sub.enabled, onCheckedChange = { vm.setSubscriptionEnabled(sub.url, it) })
                    IconButton(onClick = { vm.removeSubscription(sub.url) }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                    }
                }
            }
        }
        item {
            Button(onClick = vm::refreshSubscriptions, enabled = !state.busy) {
                Text(stringResource(R.string.sync_refresh))
            }
        }
        item {
            Text(stringResource(R.string.sync_github), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.sync_github_help))
            Text(
                if (state.dirty) stringResource(R.string.sync_dirty) else stringResource(R.string.sync_clean),
                color = MaterialTheme.colorScheme.primary,
            )
            Text(stringResource(R.string.sync_last, state.lastSyncStatus ?: stringResource(R.string.sync_never)))
        }
        item { Field(owner, { owner = it }, stringResource(R.string.sync_owner)) }
        item { Field(repo, { repo = it }, stringResource(R.string.sync_repo)) }
        item { Field(branch, { branch = it }, stringResource(R.string.sync_branch)) }
        item { Field(path, { path = it }, stringResource(R.string.sync_path)) }
        item {
            Text(if (state.githubTokenSet) stringResource(R.string.sync_token_saved) else stringResource(R.string.sync_token_missing))
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text(stringResource(R.string.sync_token)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    vm.saveGithubToken(token)
                    token = ""
                }) { Text(stringResource(R.string.sync_save_token)) }
                TextButton(onClick = vm::clearGithubToken) { Text(stringResource(R.string.sync_clear_token)) }
            }
        }
        item {
            Button(
                onClick = { vm.syncUp(owner, repo, branch, path) },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.sync_now)) }
            Button(
                onClick = { vm.pull(owner, repo, branch, path) },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.sync_pull)) }
        }
        item {
            Text(stringResource(R.string.worker_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.worker_help))
            OutlinedTextField(
                value = worker,
                onValueChange = { worker = it },
                label = { Text(stringResource(R.string.worker_url)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Button(onClick = { vm.saveWorkerUrl(worker) }) { Text(stringResource(R.string.sync_save_token)) }
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
}

@Composable
fun SettingsScreen(state: UiState, vm: AppViewModel) {
    var penipuKey by rememberSaveable { mutableStateOf("") }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Text(stringResource(R.string.settings_block_mode), style = MaterialTheme.typography.titleLarge) }
        item {
            ModeRow(stringResource(R.string.mode_reject), state.blockMode == BlockMode.REJECT_AND_SILENCE) {
                vm.setBlockMode(BlockMode.REJECT_AND_SILENCE)
            }
            ModeRow(stringResource(R.string.mode_silence), state.blockMode == BlockMode.SILENCE_ONLY) {
                vm.setBlockMode(BlockMode.SILENCE_ONLY)
            }
        }
        item { SwitchRow(stringResource(R.string.settings_repeated), state.repeatedBypass, vm::setRepeated) }
        item { SwitchRow(stringResource(R.string.settings_post_call), state.postCallPrompt, vm::setPostCall) }
        item { SwitchRow(stringResource(R.string.settings_contacts), state.contactsWhitelist, vm::setContactsWhitelist) }
        item {
            Text(stringResource(R.string.settings_penipu), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.settings_penipu_help))
            SwitchRow(stringResource(R.string.settings_penipu), state.penipuEnabled, vm::setPenipuEnabled)
            Text(
                if (state.penipuKeySet) stringResource(R.string.sync_token_saved) else stringResource(R.string.sync_token_missing),
            )
            OutlinedTextField(
                value = penipuKey,
                onValueChange = { penipuKey = it },
                label = { Text(stringResource(R.string.settings_penipu_key)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    vm.savePenipuKey(penipuKey)
                    penipuKey = ""
                }) { Text(stringResource(R.string.sync_save_token)) }
                TextButton(onClick = vm::clearPenipuKey) { Text(stringResource(R.string.sync_clear_token)) }
            }
            Text(stringResource(R.string.settings_threshold, state.penipuThreshold))
            androidx.compose.material3.Slider(
                value = state.penipuThreshold.toFloat(),
                onValueChange = { vm.setThreshold(it.toInt()) },
                valueRange = 0f..100f,
            )
        }
        item {
            Text(stringResource(R.string.settings_permissions), style = MaterialTheme.typography.titleLarge)
            PermissionCard(state, vm)
        }
        item { SimulatorCard(state, vm) }
        item {
            Button(onClick = vm::checkForUpdate, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.check_update))
            }
        }
        item {
            Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.titleLarge)
            ModeRow(stringResource(R.string.lang_zh), state.language == AppLanguage.ZH) { vm.setLanguage(AppLanguage.ZH) }
            ModeRow(stringResource(R.string.lang_en), state.language == AppLanguage.EN) { vm.setLanguage(AppLanguage.EN) }
            ModeRow(stringResource(R.string.lang_system), state.language == AppLanguage.SYSTEM) {
                vm.setLanguage(AppLanguage.SYSTEM)
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ModeRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

@Composable
private fun SimulatorCard(state: UiState, vm: AppViewModel) {
    var raw by rememberSaveable { mutableStateOf("") }
    Text(stringResource(R.string.simulator_title), style = MaterialTheme.typography.titleLarge)
    OutlinedTextField(
        value = raw,
        onValueChange = { raw = it },
        label = { Text(stringResource(R.string.simulator_hint)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
    Button(onClick = { vm.simulate(raw) }, enabled = !state.busy) {
        Text(stringResource(R.string.simulator_run))
    }
    val result = state.simulation
    if (result != null) {
        val action = if (result.action == DecisionAction.BLOCK) {
            stringResource(R.string.action_block)
        } else {
            stringResource(R.string.action_allow)
        }
        Text(stringResource(R.string.simulator_result, action, reasonLabel(result.reason)))
        val matched = result.matched
        if (!matched.isNullOrBlank()) Text(matched, style = MaterialTheme.typography.bodySmall)
        result.number?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun reasonLabel(reason: DecisionReason): String = when (reason) {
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

private fun formatTime(millis: Long): String {
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
}

private fun permissionsReady(state: UiState): Boolean {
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
