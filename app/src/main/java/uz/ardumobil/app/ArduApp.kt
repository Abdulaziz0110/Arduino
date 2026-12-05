package uz.ardumobil.app

import android.app.Application
import uz.ardumobil.app.core.AppContainer

class ArduApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.ensureToolchain()
    }
}
