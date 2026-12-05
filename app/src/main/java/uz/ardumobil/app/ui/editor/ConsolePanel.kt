package uz.ardumobil.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uz.ardumobil.app.R
import uz.ardumobil.app.ui.theme.LocalCodeColors
import uz.ardumobil.engine.compile.Diagnostic
import uz.ardumobil.engine.compile.Severity

@Composable
fun ConsolePanel(
    ui: EditorUi,
    expanded: Boolean,
    flashMax: Int,
    ramMax: Int,
    onToggle: () -> Unit,
    onClear: () -> Unit,
    onDiagnostic: (Diagnostic) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cc = LocalCodeColors.current
    val listState = rememberLazyListState()
    val errors = ui.diagnostics.filter { it.severity == Severity.ERROR && it.file != null }
    val total = errors.size + ui.console.size
    LaunchedEffect(total) { if (total > 0) listState.scrollToItem(total - 1) }

    val clearLabel = stringResource(R.string.action_clear_console)
    val toggleLabel = stringResource(if (expanded) R.string.action_collapse else R.string.action_expand)

    Column(modifier.background(cc.consoleBg)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val statusColor = when (ui.lastOk) { true -> cc.ok; false -> cc.err; null -> cc.consoleText }
            Text(
                text = ui.stage.ifEmpty { stringResource(R.string.console_ready) },
                color = statusColor,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (ui.flashUsed > 0 && flashMax > 0) {
                Text(
                    text = stringResource(R.string.console_memory, ui.flashUsed * 100 / flashMax, ui.ramUsed * 100 / ramMax.coerceAtLeast(1)),
                    color = cc.consoleText, fontSize = 12.sp,
                )
            }
            IconButton(onClick = onClear) { Icon(Icons.Filled.Clear, contentDescription = clearLabel, tint = cc.consoleText) }
            IconButton(onClick = onToggle) {
                Icon(if (expanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp, contentDescription = toggleLabel, tint = cc.consoleText)
            }
        }
        if (ui.busy != Busy.NONE) {
            if (ui.progress in 0f..1f) {
                LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        if (expanded) {
            SelectionContainer {
                LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().height(200.dp).padding(horizontal = 8.dp)) {
                    items(ui.console, key = { "c" + it.id }) { line ->
                        val color = when (line.kind) {
                            LineKind.ERROR -> cc.err
                            LineKind.WARN -> cc.warn
                            LineKind.OK -> cc.ok
                            LineKind.STAGE -> cc.keyword
                            LineKind.INFO -> cc.consoleText
                        }
                        Text(line.text, color = color, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    }
                    items(errors.size, key = { "d$it" }) { idx ->
                        val d = errors[idx]
                        DiagnosticRow(d, onClick = { onDiagnostic(d) })
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(d: Diagnostic, onClick: () -> Unit) {
    val cc = LocalCodeColors.current
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).background(cc.errorLine).clickable(onClick = onClick).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row {
            Text(stringResource(R.string.console_error_at, d.file ?: "", d.line), color = cc.err, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.console_tap_to_go), color = cc.consoleText, fontSize = 11.sp)
        }
        Text(d.message, color = cc.consoleText, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        d.hint?.let { Text(it, color = cc.warn, fontSize = 12.sp) }
    }
}
