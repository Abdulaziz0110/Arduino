package uz.ardumobil.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uz.ardumobil.app.BuildConfig
import uz.ardumobil.app.R
import uz.ardumobil.app.core.AppContainer
import uz.ardumobil.app.core.ToolchainInstaller
import uz.ardumobil.app.core.UpdateState
import uz.ardumobil.app.ui.common.BackTopBar
import uz.ardumobil.engine.compile.Boards
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val s by container.settings.state.collectAsState()
    val tc by container.toolchain.collectAsState()
    var gccVersion by remember { mutableStateOf<String?>(null) }
    var cacheCleared by remember { mutableStateOf(false) }
    LaunchedEffect(tc) {
        gccVersion = if (tc is ToolchainInstaller.State.Ready) withContext(Dispatchers.IO) { container.installer.gccVersionText() } else null
    }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.screen_settings), onBack) }) { p ->
        Column(
            Modifier.fillMaxSize().padding(p).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section(stringResource(R.string.set_board))
            for (b in Boards.ALL) {
                Row(
                    Modifier.fillMaxWidth().clickable { container.settings.update { it.copy(boardId = b.id) } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = s.boardId == b.id, onClick = { container.settings.update { it.copy(boardId = b.id) } })
                    Text(b.title)
                }
            }
            HorizontalDivider()
            Section(stringResource(R.string.set_editor))
            Text(stringResource(R.string.set_font, s.fontSize))
            Slider(
                value = s.fontSize.toFloat(),
                onValueChange = { v -> container.settings.update { it.copy(fontSize = v.roundToInt()) } },
                valueRange = 10f..24f,
                steps = 13,
            )
            HorizontalDivider()
            Section(stringResource(R.string.set_build))
            ToggleRow(stringResource(R.string.set_verify), s.verifyAfterUpload) { v -> container.settings.update { it.copy(verifyAfterUpload = v) } }
            ToggleRow(stringResource(R.string.set_automonitor), s.autoMonitor) { v -> container.settings.update { it.copy(autoMonitor = v) } }
            Text(stringResource(R.string.set_jobs, s.jobs))
            Slider(
                value = s.jobs.toFloat(),
                onValueChange = { v -> container.settings.update { it.copy(jobs = v.roundToInt().coerceIn(1, 8)) } },
                valueRange = 1f..8f,
                steps = 6,
            )
            OutlinedButton(onClick = { container.compiler.clearCache(); cacheCleared = true }) {
                Text(stringResource(if (cacheCleared) R.string.set_cache_cleared else R.string.set_clear_cache))
            }
            HorizontalDivider()
            Section(stringResource(R.string.set_toolchain))
            Text(
                when (val t = tc) {
                    is ToolchainInstaller.State.Ready -> gccVersion ?: stringResource(R.string.tc_ready)
                    is ToolchainInstaller.State.Installing -> stringResource(R.string.tc_installing)
                    ToolchainInstaller.State.NotInstalled -> stringResource(R.string.tc_not_installed)
                    is ToolchainInstaller.State.Failed -> stringResource(R.string.tc_err_io, t.detail)
                },
                fontSize = 13.sp,
            )
            Button(onClick = { container.ensureToolchain(force = true) }) { Text(stringResource(R.string.set_reinstall)) }
            HorizontalDivider()
            Section(stringResource(R.string.set_updates))
            val upd by container.updater.state.collectAsState()
            Text(stringResource(R.string.upd_current, BuildConfig.VERSION_NAME), fontSize = 13.sp)
            Text(
                when (upd) {
                    UpdateState.Checking -> stringResource(R.string.upd_checking)
                    UpdateState.UpToDate -> stringResource(R.string.upd_up_to_date)
                    else -> ""
                },
                fontSize = 13.sp,
            )
            OutlinedButton(onClick = { container.updater.check(manual = true) }) { Text(stringResource(R.string.upd_check)) }
            HorizontalDivider()
            Section(stringResource(R.string.set_about))
            Text(stringResource(R.string.about_text, BuildConfig.VERSION_NAME), fontSize = 13.sp)
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
