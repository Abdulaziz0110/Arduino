package uz.ardumobil.app.ui.libraries

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.ardumobil.app.R
import uz.ardumobil.app.data.LibInfo
import uz.ardumobil.app.data.LibraryRepository
import uz.ardumobil.app.ui.common.BackTopBar

@Composable
fun LibrariesScreen(repo: LibraryRepository, onBack: () -> Unit) {
    var libs by remember { mutableStateOf<List<LibInfo>>(emptyList()) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val addLabel = stringResource(R.string.libs_import)
    val deleteLabel = stringResource(R.string.action_delete)

    LaunchedEffect(Unit) { libs = withContext(Dispatchers.IO) { repo.list() } }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val r = withContext(Dispatchers.IO) { repo.importZip(uri) }
            val msg = when (r) {
                is LibraryRepository.ImportResult.Ok -> context.getString(R.string.libs_imported, r.name)
                LibraryRepository.ImportResult.NoHeaders -> context.getString(R.string.libs_no_headers)
                is LibraryRepository.ImportResult.Error -> context.getString(R.string.libs_import_error, r.message)
            }
            libs = withContext(Dispatchers.IO) { repo.list() }
            snackbar.showSnackbar(msg)
        }
    }

    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.screen_libraries), onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { launcher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(addLabel) },
            )
        },
    ) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p)) {
            item(key = "hint") {
                Text(stringResource(R.string.libs_hint), modifier = Modifier.padding(16.dp))
            }
            items(libs, key = { it.name }) { l ->
                ListItem(
                    headlineContent = { Text(l.name) },
                    supportingContent = {
                        Column {
                            Text(l.headers.joinToString(", ") { "#include <$it>" })
                            if (l.builtIn) Text(stringResource(R.string.libs_builtin))
                        }
                    },
                    trailingContent = {
                        if (!l.builtIn) {
                            IconButton(onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { repo.delete(l.name) }
                                    libs = withContext(Dispatchers.IO) { repo.list() }
                                }
                            }) { Icon(Icons.Filled.Delete, contentDescription = deleteLabel) }
                        }
                    },
                )
                HorizontalDivider()
            }
        }
    }
}
