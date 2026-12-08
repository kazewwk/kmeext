package io.github.kazewwk.kmeext.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.manager.api.KmeerLabItem
import io.github.kazewwk.kmeext.theme.KmeerLab
import io.github.kazewwk.kmeext.ui.LocalManager
import io.github.kazewwk.kmeext.ui.LocalSnackbar
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.screenPadding
import io.github.kazewwk.kmeext.ui.studio.ControlGroup
import io.github.kazewwk.kmeext.ui.studio.SwitchRow
import io.github.kazewwk.kmeext.ui.theme.Space
import kotlinx.coroutines.launch

@Composable
internal fun KmeerLabDisplayScreen(onBack: () -> Unit) {
    val repository = LocalManager.current.kmeerLab
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val overrides by repository.settings.collectAsStateWithLifecycle()
    val display = overrides.withDefaults().display
    val saveFailed = stringResource(R.string.settings_failed)

    fun update(change: KmeerLab.Display.() -> KmeerLab.Display) {
        scope.launch {
            repository.update { it.copy(display = (it.display ?: KmeerLab.Display()).change()) }
                .onFailure { snackbar.showSnackbar(saveFailed) }
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(screenPadding(top = Space.xs)),
        verticalArrangement = Arrangement.spacedBy(Space.m),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back))
            }
            Text("Kmeer 实验室", style = MaterialTheme.typography.titleLarge)
        }
        ControlGroup("显示", Modifier.widthIn(max = 640.dp)) {
            SwitchRow("显示聊天背景", display?.chatBackground == true, { checked -> update { copy(chatBackground = checked) } })
            Divider()
            SwitchRow("显示相机入口", display?.cameraEntry == true, { checked -> update { copy(cameraEntry = checked) } })
            Divider()
            SwitchRow(
                "下拉进入小程序", display?.pullDownMiniApps == true,
                { checked -> update { copy(pullDownMiniApps = checked) } },
                overridden = overrides.display?.pullDownMiniApps != null,
                onReset = {
                    scope.launch {
                        repository.reset(KmeerLabItem.DISPLAY_PULL_DOWN_MINI_APPS)
                            .onFailure { snackbar.showSnackbar(saveFailed) }
                    }
                },
            )
        }
    }
}
