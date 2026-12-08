package io.github.kazewwk.kmeext.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kazewwk.kmeext.R
import io.github.kazewwk.kmeext.ui.components.Divider
import io.github.kazewwk.kmeext.ui.components.ListRow
import io.github.kazewwk.kmeext.ui.screenPadding
import io.github.kazewwk.kmeext.ui.studio.ControlGroup
import io.github.kazewwk.kmeext.ui.theme.Space

@Composable
internal fun DrawerHelpScreen() {
    val uri = LocalUriHandler.current
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = screenPadding(top = Space.m),
        verticalArrangement = Arrangement.spacedBy(Space.m),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Text(
                stringResource(R.string.drawer_help_about),
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        item {
            ControlGroup(stringResource(R.string.icon_drawer_help), Modifier.widthIn(max = 640.dp)) {
                ListRow(
                    stringResource(R.string.drawer_help_installation),
                    icon = Icons.AutoMirrored.Outlined.MenuBook,
                    onClick = { uri.openUri("https://github.com/kazewwk/kmeext/blob/main/README.md#安装与改名迁移") },
                    contentPadding = PaddingValues(vertical = Space.xs),
                )
            }
        }
        item { AboutKmeext() }
    }
}

@Composable
internal fun AboutKmeext() {
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    ControlGroup(stringResource(R.string.settings_about), Modifier.widthIn(max = 640.dp)) {
        ListRow("Kmeext", summary = stringResource(R.string.settings_version, versionName), icon = Icons.Outlined.Info, contentPadding = PaddingValues(vertical = Space.xs))
        Divider(inset = 48.dp)
        ListRow(
            stringResource(R.string.settings_source),
            summary = "github.com/kazewwk/kmeext",
            icon = Icons.Outlined.Code,
            onClick = { uri.openUri("https://github.com/kazewwk/kmeext") },
            contentPadding = PaddingValues(vertical = Space.xs),
        )
        Divider(inset = 48.dp)
        ListRow(
            stringResource(R.string.settings_licenses),
            summary = stringResource(R.string.settings_licenses_summary),
            icon = Icons.Outlined.Gavel,
            onClick = { uri.openUri("https://github.com/kazewwk/kmeext/blob/main/NOTICE.md") },
            contentPadding = PaddingValues(vertical = Space.xs),
        )
    }
}
