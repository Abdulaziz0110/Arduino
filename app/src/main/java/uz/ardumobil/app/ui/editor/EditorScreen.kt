package uz.ardumobil.app.ui.editor

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import uz.ardumobil.app.R
import uz.ardumobil.app.core.AppContainer
import uz.ardumobil.app.core.ToolchainInstaller
import uz.ardumobil.app.ui.theme.LocalCodeColors
import uz.ardumobil.engine.compile.Boards

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    vm: EditorViewModel,
    container: AppContainer,
    onSketches: () -> Unit,
    onExamples: () -> Unit,
    onMonitor: () -> Unit,
    onLibraries: () -> Unit,
    onSettings: () -> Unit,
) {
    val ui by vm.ui.collectAsState()
    val text by vm.text.collectAsState()
    val jump by vm.jump.collectAsState()
    val settings by container.settings.state.collectAsState()
    val toolchain by container.toolchain.collectAsState()
    val ports by container.usbPorts.ports.collectAsState()
    val board = Boards.byId(settings.boardId)
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    var menuOpen by remember { mutableStateOf(false) }
    var consoleExpanded by rememberSaveable { mutableStateOf(true) }
    var showBoards by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showNewTab by remember { mutableStateOf(false) }
    var showDeleteTab by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.saveNow() }

    LaunchedEffect(vm) {
        vm.messages.collect { m ->
            snackbar.showSnackbar(context.getString(m.res, *m.args.toTypedArray()))
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null) vm.exportSketch(uri)
    }
    val hexLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null) vm.exportHex(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) cur.getString(0) else null
            }
            vm.importIno(uri, name)
        }
    }

    val ready = toolchain is ToolchainInstaller.State.Ready
    val busy = ui.busy != uz.ardumobil.app.ui.editor.Busy.NONE
    val verifyLabel = stringResource(R.string.action_verify)
    val uploadLabel = stringResource(R.string.action_upload)
    val moreLabel = stringResource(R.string.action_more)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                title = {
                    Column(Modifier.clickable { showRename = true }) {
                        Text(
                            (ui.sketch ?: "") + if (ui.dirty.isNotEmpty()) " *" else "",
                            maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 18.sp,
                        )
                        Text(board.title, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = {
                    IconButton(onClick = { vm.verify() }, enabled = ready && !busy) {
                        Icon(Icons.Filled.Check, contentDescription = verifyLabel)
                    }
                    IconButton(onClick = { vm.upload() }, enabled = ready && !busy) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = uploadLabel)
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = moreLabel) }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_monitor)) }, onClick = { menuOpen = false; onMonitor() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_board)) }, onClick = { menuOpen = false; showBoards = true })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_new)) }, onClick = { menuOpen = false; vm.newSketch() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_sketches)) }, onClick = { menuOpen = false; vm.saveNow(); onSketches() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_examples)) }, onClick = { menuOpen = false; vm.saveNow(); onExamples() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_save)) }, onClick = { menuOpen = false; vm.saveNow() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_rename)) }, onClick = { menuOpen = false; showRename = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_new_tab)) }, onClick = { menuOpen = false; showNewTab = true })
                            if (ui.current > 0) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.menu_delete_tab)) }, onClick = { menuOpen = false; showDeleteTab = true })
                            }
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_import)) }, onClick = { menuOpen = false; importLauncher.launch(arrayOf("*/*")) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_export)) }, onClick = {
                                menuOpen = false
                                val s = ui.sketch ?: "sketch"
                                exportLauncher.launch(if (vm.isMultiFile()) "$s.zip" else "$s.ino")
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_export_hex)) }, onClick = {
                                menuOpen = false
                                hexLauncher.launch((ui.sketch ?: "sketch") + ".hex")
                            })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_undo)) }, onClick = { menuOpen = false; vm.undo() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_redo)) }, onClick = { menuOpen = false; vm.redo() })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_libraries)) }, onClick = { menuOpen = false; onLibraries() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.menu_settings)) }, onClick = { menuOpen = false; onSettings() })
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            ToolchainBanner(toolchain, onRetry = { container.ensureToolchain(force = true) })
            StatusRow(
                portText = ports.firstOrNull()?.let { stringResource(R.string.port_connected, it.chip, it.title) } ?: stringResource(R.string.port_none),
                onBoard = { showBoards = true },
                boardShort = board.title.substringBefore(" (").removePrefix("Arduino "),
            )
            if (ui.fileNames.size > 1) {
                TabsRow(ui.fileNames, ui.current, onSelect = { vm.selectFile(it) })
            }
            val errorLines = remember(ui.diagnostics, ui.current, ui.fileNames) {
                val f = ui.fileNames.getOrNull(ui.current)
                ui.diagnostics.filter { it.file == f && it.line > 0 }.map { it.line }.toSet()
            }
            CodeEditor(
                value = text,
                onValueChange = { vm.onTextChange(it) },
                fontSize = settings.fontSize,
                errorLines = errorLines,
                jump = jump?.takeIf { it.file == ui.fileNames.getOrNull(ui.current) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            ExtraKeys(onKey = { vm.insert(it) }, onUndo = { vm.undo() })
            ConsolePanel(
                ui = ui,
                expanded = consoleExpanded,
                flashMax = board.flashMax,
                ramMax = board.ramMax,
                onToggle = { consoleExpanded = !consoleExpanded },
                onClear = { vm.clearConsole() },
                onDiagnostic = { vm.jumpTo(it) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showBoards) {
        BoardDialog(
            selected = settings.boardId,
            onSelect = { id -> container.settings.update { it.copy(boardId = id) }; showBoards = false },
            onDismiss = { showBoards = false },
        )
    }
    if (showRename) {
        NameDialog(
            title = stringResource(R.string.dialog_rename_title),
            initial = ui.sketch ?: "",
            hint = stringResource(R.string.dialog_name_rules),
            onConfirm = { name -> if (vm.renameSketch(name)) { showRename = false; true } else false },
            onDismiss = { showRename = false },
        )
    }
    if (showNewTab) {
        NameDialog(
            title = stringResource(R.string.dialog_new_tab_title),
            initial = "",
            hint = stringResource(R.string.dialog_tab_rules),
            onConfirm = { name -> if (vm.addFile(name)) { showNewTab = false; true } else false },
            onDismiss = { showNewTab = false },
        )
    }
    if (showDeleteTab) {
        AlertDialog(
            onDismissRequest = { showDeleteTab = false },
            title = { Text(stringResource(R.string.dialog_delete_tab_title)) },
            text = { Text(ui.fileNames.getOrNull(ui.current) ?: "") },
            confirmButton = { TextButton(onClick = { vm.deleteCurrentFile(); showDeleteTab = false }) { Text(stringResource(R.string.action_delete)) } },
            dismissButton = { TextButton(onClick = { showDeleteTab = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun ToolchainBanner(state: ToolchainInstaller.State, onRetry: () -> Unit) {
    when (state) {
        is ToolchainInstaller.State.Ready -> Unit
        ToolchainInstaller.State.NotInstalled -> BannerCard(stringResource(R.string.tc_not_installed), null, onRetry)
        is ToolchainInstaller.State.Installing -> BannerCard(stringResource(R.string.tc_installing), state.progress, null)
        is ToolchainInstaller.State.Failed -> {
            val reason = when (state.reason) {
                ToolchainInstaller.Reason.UNSUPPORTED_ABI -> stringResource(R.string.tc_err_abi, state.detail)
                ToolchainInstaller.Reason.MISSING_BINARIES -> stringResource(R.string.tc_err_binaries, state.detail)
                ToolchainInstaller.Reason.MISSING_ASSETS -> stringResource(R.string.tc_err_assets, state.detail)
                ToolchainInstaller.Reason.IO_ERROR -> stringResource(R.string.tc_err_io, state.detail)
                ToolchainInstaller.Reason.SELF_TEST -> stringResource(R.string.tc_err_selftest, state.detail)
            }
            BannerCard(reason, null, onRetry)
        }
    }
}

@Composable
private fun BannerCard(text: String, progress: Float?, onRetry: (() -> Unit)?) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, color = MaterialTheme.colorScheme.onPrimaryContainer)
            if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            if (onRetry != null) Button(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
        }
    }
}

@Composable
private fun StatusRow(portText: String, boardShort: String, onBoard: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            boardShort, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable(onClick = onBoard),
        )
        Text(portText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TabsRow(names: List<String>, current: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(MaterialTheme.colorScheme.surface)) {
        names.forEachIndexed { i, n ->
            val sel = i == current
            Text(
                n,
                fontSize = 13.sp,
                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable { onSelect(i) }.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

private val KEYS = listOf("{", "}", "(", ")", ";", "\"", "<", ">", "=", "[", "]", "/", "*", "+", "-", "&", "|", "!", "#", ",", "'", "_")

@Composable
private fun ExtraKeys(onKey: (String) -> Unit, onUndo: () -> Unit) {
    val cc = LocalCodeColors.current
    val tab = stringResource(R.string.key_tab)
    val undo = stringResource(R.string.key_undo)
    Row(
        Modifier.fillMaxWidth().background(cc.gutter).horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KeyCap(tab) { onKey("  ") }
        KeyCap(undo) { onUndo() }
        for (k in KEYS) KeyCap(k) { onKey(k) }
    }
}

@Composable
private fun KeyCap(label: String, onClick: () -> Unit) {
    val cc = LocalCodeColors.current
    Text(
        label,
        fontFamily = FontFamily.Monospace,
        fontSize = 17.sp,
        color = cc.text,
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp),
    )
}

@Composable
fun BoardDialog(selected: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_board_title)) },
        text = {
            Column {
                for (b in Boards.ALL) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(b.id) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = b.id == selected, onClick = { onSelect(b.id) })
                        Column {
                            Text(b.title, fontSize = 14.sp)
                            Text(stringResource(R.string.board_details, b.uploadBaud, b.flashMax), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text(stringResource(R.string.board_hint), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
fun NameDialog(title: String, initial: String, hint: String, onConfirm: (String) -> Boolean, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(value = value, onValueChange = { value = it.trim(); error = false }, singleLine = true, isError = error)
                Text(hint, fontSize = 12.sp, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { if (!onConfirm(value)) error = true }) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
