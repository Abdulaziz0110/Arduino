package uz.ardumobil.app.ui.sketches

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import uz.ardumobil.app.R
import uz.ardumobil.app.data.ExampleInfo
import uz.ardumobil.app.data.SketchInfo
import uz.ardumobil.app.data.SketchRepository
import uz.ardumobil.app.ui.common.BackTopBar
import java.text.DateFormat
import java.util.Date

@Composable
fun SketchesScreen(repo: SketchRepository, current: String?, onOpen: (String) -> Unit, onNew: () -> Unit, onBack: () -> Unit) {
    var list by remember { mutableStateOf(repo.list()) }
    var toDelete by remember { mutableStateOf<SketchInfo?>(null) }
    val newLabel = stringResource(R.string.menu_new)
    val deleteLabel = stringResource(R.string.action_delete)
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.screen_sketches), onBack) },
        floatingActionButton = {
            FloatingActionButton(onClick = onNew) { Icon(Icons.Filled.Add, contentDescription = newLabel) }
        },
    ) { p ->
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(p).padding(24.dp)) { Text(stringResource(R.string.sketches_empty)) }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(p)) {
                items(list, key = { it.name }) { s ->
                    ListItem(
                        headlineContent = { Text(s.name + if (s.name == current) " ●" else "") },
                        supportingContent = { Text(fmt.format(Date(s.modified))) },
                        trailingContent = {
                            if (s.name != current) {
                                IconButton(onClick = { toDelete = s }) { Icon(Icons.Filled.Delete, contentDescription = deleteLabel) }
                            }
                        },
                        modifier = Modifier.clickable { onOpen(s.name) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
    toDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(stringResource(R.string.dialog_delete_sketch_title)) },
            text = { Text(stringResource(R.string.dialog_delete_sketch_text, s.name)) },
            confirmButton = {
                TextButton(onClick = { repo.delete(s.name); list = repo.list(); toDelete = null }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
fun ExamplesScreen(repo: SketchRepository, onOpen: (ExampleInfo) -> Unit, onBack: () -> Unit) {
    val examples = remember { repo.examples() }
    val grouped = remember(examples) { examples.groupBy { it.category } }
    Scaffold(topBar = { BackTopBar(stringResource(R.string.screen_examples), onBack) }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p)) {
            for ((cat, list) in grouped) {
                item(key = "h_$cat") {
                    Text(
                        cat.substringAfter('.').replace('_', ' '),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(list, key = { "e_" + it.category + "/" + it.name }) { ex ->
                    Column(Modifier.fillMaxWidth().clickable { onOpen(ex) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(ex.name)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
