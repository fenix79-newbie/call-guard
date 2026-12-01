package com.callguard.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.callguard.R
import com.callguard.domain.RuleUrls
import com.callguard.domain.Subscription
import com.callguard.domain.UpdateSchedule

private enum class RulesPage { Overview, Filters, Sync, Prefix }

@Composable
fun RulesHost(state: UiState, vm: AppViewModel) {
    var page by rememberSaveable { mutableStateOf(RulesPage.Overview.name) }
    when (page) {
        RulesPage.Filters.name -> FiltersScreen(state, vm) { page = RulesPage.Overview.name }
        RulesPage.Sync.name -> SyncCommunityScreen(state, vm) { page = RulesPage.Overview.name }
        RulesPage.Prefix.name -> PrefixScreen(state, vm) { page = RulesPage.Overview.name }
        else -> RulesOverview(state, vm) { page = it.name }
    }
}

@Composable
private fun RulesOverview(state: UiState, vm: AppViewModel, open: (RulesPage) -> Unit) {
    val enabledFilters = state.subscriptions.count { it.enabled }
    val enabledRules = state.subscriptions.filter { it.enabled }.sumOf { it.ruleCount }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            CenteredHeader(
                title = stringResource(R.string.rules_overview_title),
                subtitle = stringResource(R.string.rules_overview_sub),
                icon = {
                    Icon(
                        Icons.Filled.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(42.dp),
                    )
                },
            )
        }
        item {
            ToggleRow(
                icon = Icons.Filled.VerifiedUser,
                title = stringResource(R.string.toggle_remote),
                subtitle = stringResource(R.string.toggle_remote_sub),
                checked = state.remoteRulesEnabled,
                onCheckedChange = vm::setRemoteRules,
            )
        }
        item {
            ToggleRow(
                icon = Icons.Filled.VisibilityOff,
                title = stringResource(R.string.toggle_hidden),
                subtitle = stringResource(R.string.toggle_hidden_sub),
                checked = state.blockHidden,
                onCheckedChange = vm::setBlockHidden,
            )
        }
        item {
            ToggleRow(
                icon = Icons.Filled.Public,
                title = stringResource(R.string.toggle_international),
                subtitle = stringResource(R.string.toggle_international_sub),
                checked = state.blockInternational,
                onCheckedChange = vm::setBlockInternational,
            )
        }
        item {
            ToggleRow(
                icon = Icons.Filled.Tag,
                title = stringResource(R.string.toggle_prefix),
                subtitle = stringResource(
                    R.string.toggle_prefix_sub,
                    state.prefixes.size + state.regexes.size,
                ),
                checked = state.prefixRegexEnabled,
                onCheckedChange = vm::setPrefixRegex,
                onClick = { open(RulesPage.Prefix) },
            )
        }
        item {
            NavRow(
                icon = Icons.Filled.FilterAlt,
                title = stringResource(R.string.filters_nav),
                subtitle = stringResource(R.string.filters_summary, enabledFilters, enabledRules),
                onClick = { open(RulesPage.Filters) },
            )
        }
        item {
            NavRow(
                icon = Icons.Filled.CloudSync,
                title = stringResource(R.string.sync_nav),
                subtitle = syncNavStatus(state),
                onClick = { open(RulesPage.Sync) },
            )
        }
    }
}

@Composable
private fun FiltersScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var addOpen by rememberSaveable { mutableStateOf(false) }
    var draftUrl by rememberSaveable { mutableStateOf("") }
    var draftName by rememberSaveable { mutableStateOf("") }
    var selectedUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = state.subscriptions.firstOrNull { it.url == selectedUrl }
    val visible = state.subscriptions.filter { sub ->
        val needle = query.trim()
        needle.isEmpty() ||
            sub.displayName().contains(needle, ignoreCase = true) ||
            sub.url.contains(needle, ignoreCase = true)
    }
    val official = visible.filter { it.builtin }
    val custom = visible.filter { !it.builtin }

    if (addOpen) {
        AlertDialog(
            onDismissRequest = { addOpen = false },
            title = { Text(stringResource(R.string.filter_add)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.filter_add_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = draftUrl,
                        onValueChange = { draftUrl = it },
                        label = { Text(stringResource(R.string.filter_add_url)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        label = { Text(stringResource(R.string.filter_add_name)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (RuleUrls.isAllowed(draftUrl.trim())) {
                        vm.addSubscription(draftUrl, draftName)
                        draftUrl = ""
                        draftName = ""
                        addOpen = false
                    } else {
                        vm.addSubscription(draftUrl, draftName)
                    }
                }) { Text(stringResource(R.string.filter_add_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { addOpen = false }) { Text(stringResource(R.string.filter_close)) }
            },
        )
    }
    if (selected != null) {
        FilterDetailDialog(
            sub = selected,
            busy = state.busy,
            onUpdate = { vm.refreshSubscription(selected.url) },
            onDelete = {
                vm.removeSubscription(selected.url)
                selectedUrl = null
            },
            onClose = { selectedUrl = null },
        )
    }

    Column(Modifier.fillMaxSize()) {
        SubTopBar(title = "", onBack = onBack) {
            IconButton(onClick = vm::refreshSubscriptions, enabled = !state.busy) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.filter_refresh_all))
            }
            IconButton(onClick = { addOpen = true }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.filter_add))
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                CenteredHeader(
                    title = stringResource(R.string.filters_title),
                    subtitle = stringResource(R.string.filters_sub),
                    icon = {
                        Text(
                            "/*",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                )
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.filter_search)) },
                )
            }
            if (visible.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.filter_search_empty),
                        modifier = Modifier.padding(20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (official.isNotEmpty()) {
                item { SectionLabel(stringResource(R.string.filters_official)) }
                items(official, key = { it.url }) { sub ->
                    FilterRow(sub, { vm.setSubscriptionEnabled(sub.url, it) }) { selectedUrl = sub.url }
                }
            }
            if (custom.isNotEmpty() || query.isBlank()) {
                item { SectionLabel(stringResource(R.string.filters_custom)) }
                if (custom.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.filters_custom_empty),
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(custom, key = { it.url }) { sub ->
                    FilterRow(sub, { vm.setSubscriptionEnabled(sub.url, it) }) { selectedUrl = sub.url }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(sub: Subscription, onChecked: (Boolean) -> Unit, onOpen: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(sub.displayName(), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.filter_count, sub.ruleCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (sub.updatedAt > 0L) {
                        stringResource(R.string.filter_updated, formatUpdated(sub.updatedAt))
                    } else {
                        stringResource(R.string.filter_never)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (sub.truncated) {
                    Text(
                        stringResource(R.string.filter_truncated),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Switch(checked = sub.enabled, onCheckedChange = onChecked)
        }
        Hairline()
    }
}

@Composable
private fun FilterDetailDialog(
    sub: Subscription,
    busy: Boolean,
    onUpdate: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(sub.displayName()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.filter_count, sub.ruleCount),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    if (sub.updatedAt > 0L) {
                        stringResource(R.string.filter_updated, formatUpdated(sub.updatedAt))
                    } else {
                        stringResource(R.string.filter_never)
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (sub.truncated) {
                    Text(
                        stringResource(R.string.filter_truncated),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    stringResource(R.string.filter_view_url),
                    style = MaterialTheme.typography.labelMedium,
                )
                SelectionContainer {
                    Text(sub.url, style = MaterialTheme.typography.bodySmall)
                }
                if (sub.builtin) {
                    Text(
                        stringResource(R.string.filter_builtin_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onUpdate, enabled = !busy) {
                Text(stringResource(R.string.filter_update_one))
            }
        },
        dismissButton = {
            Row {
                if (!sub.builtin) {
                    TextButton(onClick = onDelete) { Text(stringResource(R.string.filter_delete)) }
                }
                TextButton(onClick = onClose) { Text(stringResource(R.string.filter_close)) }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SyncCommunityScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    var advanced by rememberSaveable { mutableStateOf(false) }
    val latest = state.subscriptions.maxOfOrNull { it.updatedAt } ?: 0L
    Column(Modifier.fillMaxSize()) {
        SubTopBar(title = stringResource(R.string.sync_screen_title), onBack = onBack)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        ) {
            ToggleRow(
                title = stringResource(R.string.toggle_auto_update),
                subtitle = stringResource(R.string.toggle_auto_update_sub),
                checked = state.autoUpdateRules,
                onCheckedChange = vm::setAutoUpdateRules,
            )
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UpdateSchedule.hours.forEach { hours ->
                    FilterChip(
                        selected = state.updateIntervalHours == hours,
                        onClick = { vm.setUpdateInterval(hours) },
                        enabled = state.autoUpdateRules,
                        label = { Text(intervalLabel(hours)) },
                    )
                }
            }
            Button(
                onClick = vm::refreshSubscriptions,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            ) { Text(stringResource(R.string.update_all_rules)) }
            Text(
                if (latest > 0L) {
                    stringResource(R.string.rules_last_fetch, formatUpdated(latest))
                } else {
                    stringResource(R.string.rules_last_never)
                },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ToggleRow(
                title = stringResource(R.string.toggle_contrib),
                subtitle = stringResource(R.string.toggle_contrib_sub),
                checked = state.communityContribution,
                onCheckedChange = vm::setCommunityContribution,
            )
            if (state.communityContribution && !state.communityEndpointReady) {
                Text(
                    stringResource(R.string.contrib_pending),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { advanced = !advanced }) {
                    Icon(
                        if (advanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                    )
                    Text(stringResource(R.string.dev_section), modifier = Modifier.padding(start = 4.dp))
                }
            }
            if (!advanced) {
                Text(
                    stringResource(R.string.dev_section_sub),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                DeveloperSyncForm(state, vm)
            }
        }
    }
}

@Composable
private fun PrefixScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    var prefix by rememberSaveable { mutableStateOf("") }
    var regex by rememberSaveable { mutableStateOf("") }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { SubTopBar(title = stringResource(R.string.prefix_title), onBack = onBack) }
        item {
            Text(
                stringResource(R.string.prefix_help),
                modifier = Modifier.padding(horizontal = 20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
        }
        items(state.prefixes, key = { "p-$it" }) { item ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                DeletableRow(item) { vm.removePrefix(item) }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
        }
        items(state.regexes, key = { "r-$it" }) { item ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                DeletableRow(item) { vm.removeRegex(item) }
            }
        }
    }
}

@Composable
internal fun DeveloperSyncForm(state: UiState, vm: AppViewModel) {
    var owner by rememberSaveable(state.githubOwner) { mutableStateOf(state.githubOwner) }
    var repo by rememberSaveable(state.githubRepo) { mutableStateOf(state.githubRepo) }
    var branch by rememberSaveable(state.githubBranch) { mutableStateOf(state.githubBranch) }
    var path by rememberSaveable(state.githubPath) { mutableStateOf(state.githubPath) }
    var token by rememberSaveable { mutableStateOf("") }
    var worker by rememberSaveable(state.workerUrl) { mutableStateOf(state.workerUrl) }
    Column(
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.dev_help),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(R.string.sync_github), style = MaterialTheme.typography.titleMedium)
        Text(
            if (state.dirty) stringResource(R.string.sync_dirty) else stringResource(R.string.sync_clean),
            color = MaterialTheme.colorScheme.primary,
        )
        Text(stringResource(R.string.sync_last, syncStatusText(state.lastSyncStatus)))
        GithubField(owner, { owner = it }, stringResource(R.string.sync_owner))
        GithubField(repo, { repo = it }, stringResource(R.string.sync_repo))
        GithubField(branch, { branch = it }, stringResource(R.string.sync_branch))
        GithubField(path, { path = it }, stringResource(R.string.sync_path))
        Text(
            if (state.githubTokenSet) {
                stringResource(R.string.sync_token_saved)
            } else {
                stringResource(R.string.sync_token_missing)
            },
        )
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
        Text(stringResource(R.string.worker_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.worker_help), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = worker,
            onValueChange = { worker = it },
            label = { Text(stringResource(R.string.worker_url)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Button(onClick = { vm.saveWorkerUrl(worker) }) { Text(stringResource(R.string.action_save)) }
    }
}

@Composable
private fun GithubField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
}

@Composable
private fun syncNavStatus(state: UiState): String {
    val auto = if (state.autoUpdateRules) {
        stringResource(R.string.sync_auto_on, intervalLabel(state.updateIntervalHours))
    } else {
        stringResource(R.string.sync_auto_off)
    }
    val contrib = when {
        !state.communityContribution -> stringResource(R.string.sync_contrib_off)
        state.communityEndpointReady -> stringResource(R.string.sync_contrib_on)
        else -> stringResource(R.string.sync_contrib_pending)
    }
    return stringResource(R.string.sync_nav_status, auto, contrib)
}

@Composable
private fun intervalLabel(hours: Int): String = when (hours) {
    6 -> stringResource(R.string.interval_6h)
    12 -> stringResource(R.string.interval_12h)
    168 -> stringResource(R.string.interval_week)
    else -> stringResource(R.string.interval_day)
}

@Composable
internal fun syncStatusText(code: String?): String {
    if (code.isNullOrBlank()) return stringResource(R.string.sync_never)
    return when {
        code == "skipped" -> stringResource(R.string.sync_status_skipped)
        code.startsWith("uploaded:") -> stringResource(R.string.sync_status_uploaded, code.substringAfter(":"))
        code.startsWith("pulled:") -> stringResource(R.string.sync_status_pulled, code.substringAfter(":"))
        code.startsWith("config:") -> stringResource(R.string.sync_status_config)
        code.startsWith("failed:") -> stringResource(R.string.sync_status_failed, code.substringAfter(":"))
        else -> code
    }
}
