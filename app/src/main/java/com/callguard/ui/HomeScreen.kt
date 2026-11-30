package com.callguard.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.callguard.R
import com.callguard.domain.DecisionAction

@Composable
fun HomeScreen(state: UiState, vm: AppViewModel) {
    val blocked = if (isSystemInDarkTheme()) Color(0xFFFF8A65) else Color(0xFFE4572E)
    val rules = if (isSystemInDarkTheme()) GuardGreen else Color(0xFF0E8F5B)
    val recent = if (isSystemInDarkTheme()) Color(0xFFFFB020) else Color(0xFFC47D09)
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                "CallGuard",
                modifier = Modifier.padding(start = 8.dp).weight(1f),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            IconButton(onClick = vm::refreshSubscriptions, enabled = !state.busy) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = stringResource(R.string.home_refresh),
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        if (state.screeningEnabled) {
                            stringResource(R.string.status_on)
                        } else {
                            stringResource(R.string.status_off)
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (state.screeningEnabled) {
                            stringResource(R.string.status_on_detail)
                        } else {
                            stringResource(R.string.status_off_detail)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 36.dp),
                    )
                    Spacer(Modifier.height(28.dp))
                    HeroSwitch(checked = state.screeningEnabled, onCheckedChange = vm::setScreening)
                }
            }
            if (!permissionsReady(state)) {
                item { PermissionCard(state, vm, Modifier.padding(horizontal = 16.dp)) }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatCard(state.blockedTotal.toString(), stringResource(R.string.stat_blocked), blocked)
                    StatCard(state.activeRuleCount.toString(), stringResource(R.string.stat_rules), rules)
                    StatCard(state.blockedRecent.toString(), stringResource(R.string.stat_recent), recent)
                }
            }
            item {
                Text(
                    stringResource(R.string.recent_title),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            val blockedHistory = state.history.filter { it.action == DecisionAction.BLOCK }
            if (blockedHistory.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.recent_empty),
                        modifier = Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(blockedHistory, key = { "${it.atMillis}-${it.reason}-${it.number}" }) { entry ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(
                            entry.number ?: stringResource(R.string.number_hidden),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        val action = if (entry.action == DecisionAction.BLOCK) {
                            stringResource(R.string.action_block)
                        } else {
                            stringResource(R.string.action_allow)
                        }
                        Text(
                            "$action · ${reasonLabel(entry.reason)}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            formatTime(entry.atMillis),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
}

@Composable
private fun StatCard(value: String, label: String, accent: Color) {
    Card(
        modifier = Modifier.width(148.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall,
                color = accent,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
