package com.expressive.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

// ============================================================================
// «Beta program» (12.0.0): join and leave the test versions like in Google Play. Joined: the updater also offers test versions
// (12.0.0beta and so on). Not joined: only final releases. The choice is BetaPrefs.BETA_UPDATES, the same switch that was called
// «Get beta updates» in the beta versions, so nobody who had turned it on is moved out.
// ============================================================================

@Composable
internal fun BetaProgramPage() {
    val context = LocalContext.current
    BetaPrefs.init(context)
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val version = remember { Updater.currentVersion(context) }
    val onTestBuild = remember(version) { UpdateLogic.isBeta(version) }
    var joined by remember { mutableStateOf(BetaPrefs.enrolled(context, onTestBuild)) }
    var joinedAt by remember { mutableLongStateOf(BetaPrefs.joinedAt(context)) }
    var asking by remember { mutableStateOf(false) }

    // the big card, as on a Play Store page: what you are in now and one wide button
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(if (joined) cs.primaryContainer else cs.surfaceContainer)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconBadge(Icons.Rounded.Bolt)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    tr(if (joined) "You are in the beta program" else "Join the beta program"),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold,
                    color = if (joined) cs.onPrimaryContainer else cs.onSurface
                )
                Text(
                    tr(if (joined) "Test versions are offered to you" else "Be among the first to try new versions"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (joined) cs.onPrimaryContainer else cs.onSurfaceVariant
                )
            }
        }
        Text(
            tr("Test versions arrive before the final release. They can have bugs and may change settings. You can leave at any time."),
            style = MaterialTheme.typography.bodyMedium,
            color = if (joined) cs.onPrimaryContainer else cs.onSurfaceVariant
        )
        if (joined) {
            OutlinedButton(onClick = { asking = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(tr("Leave the beta program"), fontWeight = FontWeight.Bold)
            }
        } else {
            Button(onClick = { asking = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(tr("Join the beta program"), fontWeight = FontWeight.Bold)
            }
        }
    }

    SettingsSection("This phone") {
        DiagRow("Installed version", version.ifEmpty { "?" })
        DiagRow("Updates", if (joined) "Test and final versions" else "Final versions only")
        if (joined && joinedAt > 0L) DiagRow("Joined", DateFormat.getDateInstance().format(Date(joinedAt)))
        ActionItem(
            Icons.Rounded.SystemUpdate, "Check for updates",
            when {
                Updater.checking -> tr("Проверяю…")
                Updater.error != null -> Updater.error
                Updater.available != null -> tr("Доступна версия {0}", Updater.available!!.version)
                Updater.upToDate -> tr("У вас последняя версия")
                else -> tr("Новые версии приходят с GitHub")
            },
            onClick = { scope.launch { Updater.check(context) } }
        )
    }

    SettingsSection("Good to know") {
        InfoCard(Icons.Rounded.Info, "Joining or leaving changes only which updates are offered. Your settings and plugins stay as they are.")
        InfoCard(
            Icons.Rounded.Restore,
            "Leaving does not remove a test version you already installed. You stay on it until a newer final version comes out, and then you are offered that one. Android does not install an older version over a newer one, so going back sooner means uninstalling and installing the final app (make a backup first)."
        )
    }

    if (asking) {
        val leaving = joined
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(tr(if (leaving) "Leave the beta program?" else "Join the beta program?")) },
            text = {
                Text(
                    tr(
                        if (leaving) "You will stop getting test versions. This phone stays on version {0} until a newer final version is out."
                        else "You will be offered test versions, like 12.0.0beta, together with final ones. They can have bugs. You can leave at any time.",
                        version
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    asking = false
                    BetaPrefs.setBetaProgram(context, !leaving)
                    joined = !leaving
                    joinedAt = BetaPrefs.joinedAt(context)
                    // the list of offered updates depends on this choice: look again now
                    scope.launch { Updater.check(context) }
                }) { Text(tr(if (leaving) "Leave" else "Join")) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(tr("Cancel")) } }
        )
    }
}
