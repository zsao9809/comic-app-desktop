package com.baimiao.desktop.ui.screens.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.data.settings.AppSettings
import com.baimiao.desktop.data.settings.ReaderSettings
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException

internal object ReaderSettingsScreenStrings {
    const val title = "阅读设置"
    const val intro = "所有修改即时生效，并保存为默认阅读设置；阅读器与设置页会同步使用。"
    const val sectionTitle = "全部阅读选项"
    const val saveFailedPrefix = "保存设置失败："
}

@Composable
fun ReaderSettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val settings by container.settingsStore.state.collectAsState()
    val reader = settings.reader
    val latestOnMessage = rememberUpdatedState(onMessage)

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        try {
            container.settingsStore.update(transform)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            latestOnMessage.value(
                ReaderSettingsScreenStrings.saveFailedPrefix + SourceErrorMessages.diskMessage(t),
            )
        }
    }

    fun updateReader(transform: (ReaderSettings) -> ReaderSettings) {
        updateSettings { current -> current.copy(reader = transform(current.reader)) }
    }

    SettingsSubpage(
        title = ReaderSettingsScreenStrings.title,
        onBack = onBack,
        modifier = modifier.testTag("reader_settings_screen"),
        maxWidth = 860.dp,
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = ReaderSettingsScreenStrings.intro,
            style = BaimiaoType.bodySmall,
            color = colors.inkMuted,
        )
        SettingsSection(title = ReaderSettingsScreenStrings.sectionTitle) {
            ReaderSettingsControls(
                reader = reader,
                chapterPageSize = settings.chapterPageSize,
                onUpdateReader = { transform -> updateReader(transform) },
                onChapterPageSizeChange = { size ->
                    updateSettings { current -> current.copy(chapterPageSize = size) }
                },
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}
