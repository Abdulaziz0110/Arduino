package uz.ardumobil.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import uz.ardumobil.app.ui.AppNav
import uz.ardumobil.app.ui.theme.ArduTheme

class MainActivity : ComponentActivity() {
    private val container get() = (application as ArduApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ArduTheme { AppNav(container) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        container.usbPorts.refresh()
    }

    override fun onResume() {
        super.onResume()
        container.usbPorts.refresh()
    }
}
