package uz.ardumobil.app.core

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uz.ardumobil.app.data.LibraryRepository
import uz.ardumobil.app.data.SettingsStore
import uz.ardumobil.app.data.SketchRepository
import uz.ardumobil.app.usb.SerialHub
import uz.ardumobil.app.usb.UsbPorts

/** Qo'lda DI: ilova bo'ylab yagona obyektlar. */
class AppContainer(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(app)
    val installer = ToolchainInstaller(app)
    val sketches = SketchRepository(app)
    val libraries = LibraryRepository(app) { installer.arduinoDir }
    val usbPorts = UsbPorts(app)
    val serialHub = SerialHub(usbPorts, scope)
    val compiler = CompilerService(app, this)
    val updater = Updater(app, scope)

    private val _toolchain = MutableStateFlow(installer.currentState())
    val toolchain: StateFlow<ToolchainInstaller.State> = _toolchain.asStateFlow()
    private var installJob: Job? = null

    /** Kerak bo'lsa toolchain'ni fon rejimida o'rnatadi. */
    fun ensureToolchain(force: Boolean = false) {
        if (installJob?.isActive == true) return
        if (!force && _toolchain.value is ToolchainInstaller.State.Ready) return
        installJob = scope.launch(Dispatchers.IO) {
            _toolchain.value = ToolchainInstaller.State.Installing("start", 0f)
            _toolchain.value = installer.install { _toolchain.value = it }
        }
    }
}
