package io.github.kazewwk.kmeext.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.kazewwk.kmeext.manager.api.KmeextManagerProvider
import io.github.kazewwk.kmeext.ui.theme.KmeextTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val manager = KmeextManagerProvider.get(this)
        val destination = when (intent.getStringExtra("io.github.kazewwk.kmeext.drawer.destination")) {
            "help" -> Routes.DRAWER_HELP
            "lab" -> Routes.LAB
            else -> TopDestination.Home.route
        }
        setContent {
            KmeextTheme {
                KmeextApp(manager, startDestination = destination)
            }
        }
    }
}
