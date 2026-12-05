package uz.ardumobil.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import uz.ardumobil.app.core.AppContainer
import uz.ardumobil.app.ui.common.UpdateDialog
import uz.ardumobil.app.ui.editor.EditorScreen
import uz.ardumobil.app.ui.editor.EditorViewModel
import uz.ardumobil.app.ui.libraries.LibrariesScreen
import uz.ardumobil.app.ui.monitor.MonitorScreen
import uz.ardumobil.app.ui.settings.SettingsScreen
import uz.ardumobil.app.ui.sketches.ExamplesScreen
import uz.ardumobil.app.ui.sketches.SketchesScreen

object Routes {
    const val EDITOR = "editor"
    const val SKETCHES = "sketches"
    const val EXAMPLES = "examples"
    const val MONITOR = "monitor"
    const val LIBRARIES = "libraries"
    const val SETTINGS = "settings"
}

@Composable
fun AppNav(container: AppContainer) {
    val nav = rememberNavController()
    val vm: EditorViewModel = viewModel(factory = viewModelFactory { initializer { EditorViewModel(container) } })
    LaunchedEffect(Unit) { container.updater.check(manual = false) }
    UpdateDialog(container.updater)
    NavHost(navController = nav, startDestination = Routes.EDITOR) {
        composable(Routes.EDITOR) {
            EditorScreen(
                vm = vm,
                container = container,
                onSketches = { nav.navigate(Routes.SKETCHES) },
                onExamples = { nav.navigate(Routes.EXAMPLES) },
                onMonitor = { nav.navigate(Routes.MONITOR) },
                onLibraries = { nav.navigate(Routes.LIBRARIES) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.SKETCHES) {
            SketchesScreen(
                repo = container.sketches,
                current = vm.ui.value.sketch,
                onOpen = { vm.open(it); nav.popBackStack() },
                onNew = { vm.newSketch(); nav.popBackStack() },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.EXAMPLES) {
            ExamplesScreen(
                repo = container.sketches,
                onOpen = { ex -> vm.open(container.sketches.openExample(ex)); nav.popBackStack() },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.MONITOR) { MonitorScreen(container, onBack = { nav.popBackStack() }) }
        composable(Routes.LIBRARIES) { LibrariesScreen(container.libraries, onBack = { nav.popBackStack() }) }
        composable(Routes.SETTINGS) { SettingsScreen(container, onBack = { nav.popBackStack() }) }
    }
}
