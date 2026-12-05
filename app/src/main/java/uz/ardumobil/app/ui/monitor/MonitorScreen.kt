package uz.ardumobil.app.ui.monitor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import uz.ardumobil.app.R
import uz.ardumobil.app.core.AppContainer
import uz.ardumobil.app.data.LineEnding
import uz.ardumobil.app.ui.common.BackTopBar
import uz.ardumobil.app.ui.theme.LocalCodeColors
import uz.ardumobil.app.usb.MonitorState
import uz.ardumobil.app.usb.PortError

private val BAUDS = listOf(300, 1200, 2400, 4800, 9600, 19200, 38400, 57600, 74880, 115200, 230400, 250000)

@Composable
fun MonitorScreen(container: AppContainer, onBack: () -> Unit) {
    val hub = container.serialHub
    val state by hub.state.collectAsState()
    val text by hub.text.collectAsState()
    val settings by container.settings.state.collectAsState()
    val scope = rememberCoroutineScope()
    val cc = LocalCodeColors.current
    val scroll = rememberScrollState()
    var autoScroll by remember { mutableStateOf(true) }
    var input by remember { mutableStateOf("") }
    var baudMenu by remember { mutableStateOf(false) }
    var eolMenu by remember { mutableStateOf(false) }
    val clearLabel = stringResource(R.string.action_clear_console)
    val sendLabel = stringResource(R.string.action_send)

    LaunchedEffect(text, autoScroll) { if (autoScroll) scroll.scrollTo(scroll.maxValue) }

    fun send() {
        val payload = input + settings.lineEnding.bytes
        input = ""
        scope.launch { hub.send(payload) }
    }

    Scaffold(
        topBar = {
            BackTopBar(stringResource(R.string.screen_monitor), onBack) {
                IconButton(onClick = { hub.clear() }) { Icon(Icons.Filled.Delete, contentDescription = clearLabel) }
            }
        },
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p).imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val open = state is MonitorState.Open
                Button(onClick = {
                    scope.launch { if (open) hub.close() else hub.open(null, settings.monitorBaud) }
                }) { Text(stringResource(if (open) R.string.monitor_disconnect else R.string.monitor_connect)) }
                Box {
                    OutlinedButton(onClick = { baudMenu = true }) { Text(stringResource(R.string.monitor_baud, settings.monitorBaud)) }
                    DropdownMenu(expanded = baudMenu, onDismissRequest = { baudMenu = false }) {
                        for (b in BAUDS) DropdownMenuItem(text = { Text(b.toString()) }, onClick = {
                            baudMenu = false
                            container.settings.update { it.copy(monitorBaud = b) }
                            if (open) scope.launch { hub.open(null, b) }
                        })
                    }
                }
            }
            Text(
                text = when (val s = state) {
                    MonitorState.Closed -> stringResource(R.string.monitor_closed)
                    MonitorState.Connecting -> stringResource(R.string.monitor_connecting)
                    is MonitorState.Open -> stringResource(R.string.monitor_open, s.port.chip, s.baud)
                    is MonitorState.Failed -> when (s.reason) {
                        PortError.NO_DEVICE -> stringResource(R.string.err_no_device)
                        PortError.NO_PERMISSION -> stringResource(R.string.err_no_permission)
                        PortError.OPEN_FAILED -> stringResource(R.string.err_open_failed)
                        PortError.LOST -> stringResource(R.string.err_lost)
                    }
                },
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Box(Modifier.weight(1f).fillMaxWidth().padding(8.dp).background(cc.consoleBg)) {
                SelectionContainer {
                    Text(
                        text = text,
                        color = cc.consoleText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(8.dp),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = autoScroll, onCheckedChange = { autoScroll = it })
                Text(stringResource(R.string.monitor_autoscroll), fontSize = 13.sp)
                Box(Modifier.weight(1f))
                Box {
                    TextButton(onClick = { eolMenu = true }) { Text(eolLabel(settings.lineEnding)) }
                    DropdownMenu(expanded = eolMenu, onDismissRequest = { eolMenu = false }) {
                        for (e in LineEnding.entries) DropdownMenuItem(text = { Text(eolLabel(e)) }, onClick = {
                            eolMenu = false
                            container.settings.update { it.copy(lineEnding = e) }
                        })
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.monitor_input_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { send() }, enabled = state is MonitorState.Open) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = sendLabel, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun eolLabel(e: LineEnding): String = when (e) {
    LineEnding.NONE -> stringResource(R.string.eol_none)
    LineEnding.NL -> stringResource(R.string.eol_nl)
    LineEnding.CR -> stringResource(R.string.eol_cr)
    LineEnding.CRLF -> stringResource(R.string.eol_crlf)
}
