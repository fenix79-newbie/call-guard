package com.callguard.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.callguard.BuildConfig
import com.callguard.R
import com.callguard.domain.AppLanguage
import com.callguard.domain.BlockMode
import com.callguard.domain.DecisionAction

private enum class SettingsPage { Menu, General, Penipu, Simulator, Developer, Feedback, About }

@Composable
fun SettingsHost(state: UiState, vm: AppViewModel) {
    var page by rememberSaveable { mutableStateOf(SettingsPage.Menu.name) }
    when (page) {
        SettingsPage.General.name -> GeneralScreen(state, vm) { page = SettingsPage.Menu.name }
        SettingsPage.Penipu.name -> PenipuScreen(state, vm) { page = SettingsPage.Menu.name }
        SettingsPage.Simulator.name -> SimulatorScreen(state, vm) { page = SettingsPage.Menu.name }
        SettingsPage.Developer.name -> DeveloperScreen(state, vm) { page = SettingsPage.Menu.name }
        SettingsPage.Feedback.name -> FeedbackScreen(state, vm) { page = SettingsPage.Menu.name }
        SettingsPage.About.name -> AboutScreen(state, vm) { page = SettingsPage.Menu.name }
        else -> SettingsMenu { page = it.name }
    }
}

@Composable
private fun SettingsMenu(open: (SettingsPage) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            CenteredHeader(
                title = stringResource(R.string.settings_title),
                subtitle = stringResource(R.string.settings_menu_sub),
                icon = {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(42.dp),
                    )
                },
            )
        }
        item {
            NavRow(
                icon = Icons.Filled.Tune,
                title = stringResource(R.string.settings_general),
                subtitle = stringResource(R.string.settings_general_sub),
                onClick = { open(SettingsPage.General) },
            )
        }
        item {
            NavRow(
                icon = Icons.Filled.Cloud,
                title = stringResource(R.string.settings_penipu_menu),
                subtitle = stringResource(R.string.settings_penipu_menu_sub),
                onClick = { open(SettingsPage.Penipu) },
            )
        }
        item {
            NavRow(
                icon = Icons.Filled.Science,
                title = stringResource(R.string.settings_simulator_menu),
                subtitle = stringResource(R.string.settings_simulator_menu_sub),
                onClick = { open(SettingsPage.Simulator) },
            )
        }
        item {
            NavRow(
                icon = Icons.Filled.Shield,
                title = stringResource(R.string.settings_dev_menu),
                subtitle = stringResource(R.string.settings_dev_menu_sub),
                onClick = { open(SettingsPage.Developer) },
            )
        }
        item {
            NavRow(
                icon = Icons.Filled.Feedback,
                title = stringResource(R.string.settings_feedback),
                subtitle = stringResource(R.string.settings_feedback_sub),
                onClick = { open(SettingsPage.Feedback) },
            )
        }
        item {
            NavRow(
                icon = Icons.Filled.Info,
                title = stringResource(R.string.settings_about_menu),
                subtitle = stringResource(R.string.settings_about_menu_sub, BuildConfig.VERSION_NAME),
                onClick = { open(SettingsPage.About) },
            )
        }
    }
}

@Composable
private fun GeneralScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SubTopBar(title = stringResource(R.string.settings_general), onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                stringResource(R.string.settings_permissions),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            PermissionCard(state, vm, Modifier.padding(horizontal = 16.dp))
            ToggleRow(
                title = stringResource(R.string.settings_contacts),
                subtitle = stringResource(R.string.settings_contacts_sub),
                checked = state.contactsWhitelist,
                onCheckedChange = vm::setContactsWhitelist,
            )
            ToggleRow(
                title = stringResource(R.string.settings_repeated),
                subtitle = stringResource(R.string.settings_repeated_sub),
                checked = state.repeatedBypass,
                onCheckedChange = vm::setRepeated,
            )
            ToggleRow(
                title = stringResource(R.string.settings_post_call),
                subtitle = stringResource(R.string.settings_post_call_sub),
                checked = state.postCallPrompt,
                onCheckedChange = vm::setPostCall,
            )
            Text(
                stringResource(R.string.settings_block_mode),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            ChoiceRow(stringResource(R.string.mode_reject), state.blockMode == BlockMode.REJECT_AND_SILENCE) {
                vm.setBlockMode(BlockMode.REJECT_AND_SILENCE)
            }
            ChoiceRow(stringResource(R.string.mode_silence), state.blockMode == BlockMode.SILENCE_ONLY) {
                vm.setBlockMode(BlockMode.SILENCE_ONLY)
            }
            Text(
                stringResource(R.string.settings_language),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            ChoiceRow(stringResource(R.string.lang_zh), state.language == AppLanguage.ZH) {
                vm.setLanguage(AppLanguage.ZH)
            }
            ChoiceRow(stringResource(R.string.lang_en), state.language == AppLanguage.EN) {
                vm.setLanguage(AppLanguage.EN)
            }
            ChoiceRow(stringResource(R.string.lang_system), state.language == AppLanguage.SYSTEM) {
                vm.setLanguage(AppLanguage.SYSTEM)
            }
        }
    }
}

@Composable
private fun PenipuScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    var penipuKey by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        SubTopBar(title = stringResource(R.string.settings_penipu_menu), onBack = onBack)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.settings_penipu_help),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ToggleRow(
                title = stringResource(R.string.settings_penipu),
                checked = state.penipuEnabled,
                onCheckedChange = vm::setPenipuEnabled,
            )
            Text(
                stringResource(R.string.penipu_quota),
                modifier = Modifier.padding(horizontal = 20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                if (state.penipuKeySet) {
                    stringResource(R.string.sync_token_saved)
                } else {
                    stringResource(R.string.sync_token_missing)
                },
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            OutlinedTextField(
                value = penipuKey,
                onValueChange = { penipuKey = it },
                label = { Text(stringResource(R.string.settings_penipu_key)) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    vm.savePenipuKey(penipuKey)
                    penipuKey = ""
                }) { Text(stringResource(R.string.settings_save_key)) }
                TextButton(onClick = vm::clearPenipuKey) { Text(stringResource(R.string.sync_clear_token)) }
            }
            Text(
                stringResource(R.string.settings_threshold, state.penipuThreshold),
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Slider(
                value = state.penipuThreshold.toFloat(),
                onValueChange = { vm.setThreshold(it.toInt()) },
                valueRange = 0f..100f,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
}

@Composable
private fun SimulatorScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    var raw by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        SubTopBar(title = stringResource(R.string.settings_simulator_menu), onBack = onBack)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.simulator_help), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    }
}

@Composable
private fun DeveloperScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SubTopBar(title = stringResource(R.string.settings_dev_menu), onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            DeveloperSyncForm(state, vm)
        }
    }
}

@Composable
private fun AboutScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        SubTopBar(title = stringResource(R.string.settings_about_menu), onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                stringResource(R.string.about_privacy),
                modifier = Modifier.padding(horizontal = 20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.about_lists),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ToggleRow(
                title = stringResource(R.string.about_auto),
                subtitle = stringResource(R.string.about_auto_sub),
                checked = state.autoCheckUpdates,
                onCheckedChange = vm::setAutoCheckUpdates,
            )
            ToggleRow(
                title = stringResource(R.string.about_beta),
                subtitle = stringResource(R.string.about_beta_sub),
                checked = state.includeBeta,
                onCheckedChange = vm::setIncludeBeta,
            )
            val signer = remember { UpdateInstaller.installedFingerprint(context) }
            Text(
                if (signer != null) stringResource(R.string.about_signer, signer) else stringResource(R.string.about_signer_none),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = vm::checkForUpdate,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            ) { Text(stringResource(R.string.check_update)) }
            TextButton(
                onClick = {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/fenix79-newbie/call-guard"))
                runCatching { context.startActivity(intent) }
            }) { Text(stringResource(R.string.about_source)) }
        }
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

