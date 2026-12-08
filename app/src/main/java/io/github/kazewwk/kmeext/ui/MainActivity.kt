package io.github.kazewwk.kmeext.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.kazewwk.kmeext.manager.api.KmeextManagerProvider
import io.github.kazewwk.kmeext.manager.api.KmeerModule
import io.github.kazewwk.kmeext.ui.theme.KmeextTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val manager = KmeextManagerProvider.get(this)
        val destination = when (intent.getStringExtra("io.github.kazewwk.kmeext.drawer.destination")) {
            "help" -> Routes.DRAWER_HELP
            "lab" -> Routes.LAB
            "module" -> KmeerModule.entries
                .firstOrNull { it.host == intent.getStringExtra("io.github.kazewwk.kmeext.drawer.module") }
                ?.let { Routes.module(it) } ?: TopDestination.Home.route
            else -> TopDestination.Home.route
        }
        setContent {
            KmeextTheme {
                KmeextApp(manager, startDestination = destination, onCloseStartDestination = ::finish)
            }
        }
    }
}
