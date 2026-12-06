package io.github.kazewwk.velum.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.kazewwk.velum.adapter.wechat.WechatFinderCatalog
import io.github.kazewwk.velum.manager.api.VelumManagerProvider
import io.github.kazewwk.velum.ui.theme.VelumTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val manager = VelumManagerProvider.get(this, WechatFinderCatalog)
        setContent {
            VelumTheme {
                VelumApp(manager)
            }
        }
    }
}
