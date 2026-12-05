package uz.ardumobil.app.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import uz.ardumobil.app.R
import uz.ardumobil.app.core.UpdateState
import uz.ardumobil.app.core.Updater

/** Yangilanish oynalari: mavjud -> yuklanmoqda -> o'rnatish. */
@Composable
fun UpdateDialog(updater: Updater) {
    val state by updater.state.collectAsState()
    var needPermission by remember { mutableStateOf(false) }
    when (val s = state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = { updater.dismiss() },
            title = { Text(stringResource(R.string.upd_available_title, s.info.tag)) },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.upd_available_text, s.info.sizeBytes / 1024 / 1024))
                    if (s.info.notes.isNotBlank()) Text(s.info.notes, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { updater.download(s.info) }) { Text(stringResource(R.string.upd_update)) } },
            dismissButton = { TextButton(onClick = { updater.dismiss() }) { Text(stringResource(R.string.upd_later)) } },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text(stringResource(R.string.upd_downloading)) },
            text = {
                Column {
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.upd_percent, (s.progress * 100).toInt()), modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {},
        )
        is UpdateState.Ready -> AlertDialog(
            onDismissRequest = { updater.reset() },
            title = { Text(stringResource(R.string.upd_ready_title)) },
            text = { Text(stringResource(if (needPermission) R.string.upd_need_permission else R.string.upd_ready_text)) },
            confirmButton = {
                TextButton(onClick = {
                    if (updater.canInstall()) { needPermission = false; updater.install(s.file) }
                    else { needPermission = true; updater.openInstallPermissionSettings() }
                }) { Text(stringResource(R.string.upd_install)) }
            },
            dismissButton = { TextButton(onClick = { updater.reset() }) { Text(stringResource(R.string.upd_later)) } },
        )
        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = { updater.reset() },
            title = { Text(stringResource(R.string.upd_failed_title)) },
            text = { Text(stringResource(R.string.upd_failed_text, s.detail)) },
            confirmButton = { TextButton(onClick = { updater.reset() }) { Text(stringResource(R.string.action_ok)) } },
        )
        UpdateState.Idle, UpdateState.Checking, UpdateState.UpToDate -> Unit
    }
}
