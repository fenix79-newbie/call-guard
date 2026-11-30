package com.callguard.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.callguard.R
import com.callguard.call.PostCallNotifications
import com.callguard.callGuardGraph
import com.callguard.domain.BlocklistCsv
import com.callguard.domain.BlocklistEntry
import com.callguard.domain.IsoTimes
import com.callguard.domain.PhoneNormalizer
import com.callguard.ui.theme.CallGuardTheme

class PostCallPromptActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val number = intent.getStringExtra(PostCallNotifications.EXTRA_NUMBER)
        if (number.isNullOrBlank()) {
            finish()
            return
        }
        setContent {
            CallGuardTheme {
                PromptSheet(
                    number = number,
                    onTelemarketer = { block(number, "telemarketer") },
                    onScam = { block(number, "scam") },
                    onIgnore = { finish() },
                    onDismiss = { finish() },
                )
            }
        }
    }

    private fun block(number: String, category: String) {
        val normalized = PhoneNormalizer.normalize(number).e164OrNull
        if (normalized != null) {
            callGuardGraph().blocklist.upsert(
                BlocklistEntry(
                    number = normalized,
                    category = BlocklistCsv.slug(category),
                    note = "post-call",
                    addedAt = IsoTimes.format(System.currentTimeMillis()),
                ),
            )
        }
        NotificationManagerCompat.from(this).cancel(PostCallNotifications.notificationId(number))
        finish()
    }
}

@Composable
private fun PromptSheet(
    number: String,
    onTelemarketer: () -> Unit,
    onScam: () -> Unit,
    onIgnore: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .clickable(onClick = onDismiss),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Surface(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = false) {},
            shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.prompt_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.prompt_body, number))
                Spacer(Modifier.height(4.dp))
                Button(onClick = onTelemarketer, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_block_telemarketer))
                }
                Button(onClick = onScam, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_block_scam))
                }
                TextButton(onClick = onIgnore, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_ignore))
                }
            }
        }
    }
}
