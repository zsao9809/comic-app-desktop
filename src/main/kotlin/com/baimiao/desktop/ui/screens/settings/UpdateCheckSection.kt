package com.baimiao.desktop.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.ExternalLinks
import com.baimiao.desktop.core.Formatters
import com.baimiao.desktop.data.update.UpdateCheckResult
import com.baimiao.desktop.data.update.UpdateChecker
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.InlineLoading
import com.baimiao.desktop.ui.components.InlineNotice
import com.baimiao.desktop.ui.components.NoticeTone
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal object UpdateStrings {
    const val title = "应用更新"
    const val description = "检查 GitHub 发布页是否有新版本；只打开浏览器，不会自动下载或安装。"
    const val check = "检查更新"
    const val checking = "正在检查…"
    const val checkingDetail = "正在检查更新…"
    const val openReleases = "打开发布页"
    const val downloadNew = "下载新版本"
    const val unknownFailure = "检查更新失败，请稍后重试。"
    const val upToDate = "当前已是最新版本。"
    const val browserFailedPrefix = "无法打开浏览器，请手动访问："

    fun upToDateMessage(current: String, latest: String): String =
        if (latest.isNotBlank() && latest != current) {
            "当前已是最新版本（$current，最新发布 $latest）。"
        } else {
            "当前已是最新版本（$current）。"
        }

    fun updateAvailable(version: String): String = "发现新版本 $version，可打开发布页下载。"

    fun updateAvailableDetail(current: String, latest: String): String =
        "发现新版本 $latest（当前 $current）。"

    fun checkFailed(message: String): String =
        if (message.startsWith("检查更新") || message.startsWith("无法")) message else "检查更新失败：$message"

    fun lastChecked(time: String): String = "上次检查：$time"
    fun releasesUrl(): String = AppInfo.repositoryUrl.trimEnd('/') + "/releases"
}

internal data class UpdateNotice(
    val message: String,
    val error: Boolean = false,
    val actionText: String? = null,
    val actionUrl: String? = null,
)

/** Shared update-check controls used by Settings and About. */
@Composable
internal fun UpdateCheckSection(
    container: AppContainer,
    lastUpdateCheck: Long,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val latestOnMessage = rememberUpdatedState(onMessage)
    var checking by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<UpdateNotice?>(null) }
    val releasesUrl = UpdateStrings.releasesUrl()

    fun openUrl(url: String) {
        if (!ExternalLinks.open(url)) {
            latestOnMessage.value(UpdateStrings.browserFailedPrefix + url)
        }
    }

    fun checkForUpdates() {
        if (checking) return
        checking = true
        notice = null
        scope.launch {
            val result: UpdateCheckResult = try {
                UpdateChecker(container.httpClient).check(AppInfo.baseVersion)
            } catch (c: CancellationException) {
                checking = false
                throw c
            } catch (t: Throwable) {
                UpdateCheckResult.Failed(
                    t.message?.takeIf { it.isNotBlank() } ?: UpdateStrings.unknownFailure,
                )
            }
            runCatching {
                container.settingsStore.update { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
            }
            when (result) {
                is UpdateCheckResult.UpToDate -> {
                    notice = UpdateNotice(
                        message = UpdateStrings.upToDateMessage(result.currentVersion, result.latestVersion),
                    )
                }
                is UpdateCheckResult.UpdateAvailable -> {
                    // Never launch a browser unprompted: surface the release page as an explicit
                    // notice action so the user decides whether to open it.
                    notice = UpdateNotice(
                        message = UpdateStrings.updateAvailableDetail(result.currentVersion, result.latestVersion),
                        actionText = UpdateStrings.downloadNew,
                        actionUrl = result.releaseUrl,
                    )
                }
                is UpdateCheckResult.Failed -> {
                    // The inline notice already reports the failure; avoid a duplicate snackbar.
                    val message = UpdateStrings.checkFailed(
                        result.message.takeIf { it.isNotBlank() } ?: UpdateStrings.unknownFailure,
                    )
                    notice = UpdateNotice(message = message, error = true)
                }
            }
            checking = false
        }
    }

    Column(modifier.fillMaxWidth()) {
        Text(text = UpdateStrings.title, style = BaimiaoType.bodyLarge, color = colors.ink)
        Spacer(Modifier.height(2.dp))
        Text(text = UpdateStrings.description, style = BaimiaoType.bodySmall, color = colors.inkMuted)
        if (lastUpdateCheck > 0L) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = UpdateStrings.lastChecked(Formatters.dateTimeCn(lastUpdateCheck)),
                style = BaimiaoType.labelSmall,
                color = colors.inkFaint,
            )
        }
        Spacer(Modifier.height(10.dp))
        WrapRow(spacing = 10.dp) {
            BaimiaoButton(
                text = if (checking) UpdateStrings.checking else UpdateStrings.check,
                onClick = { checkForUpdates() },
                enabled = !checking,
                primary = true,
                minHeight = 40.dp,
            )
            BaimiaoButton(
                text = UpdateStrings.openReleases,
                onClick = { openUrl(releasesUrl) },
                primary = false,
                minHeight = 40.dp,
            )
        }
        if (checking) {
            Spacer(Modifier.height(10.dp))
            InlineLoading(text = UpdateStrings.checkingDetail)
        }
        val currentNotice = notice
        if (currentNotice != null && !checking) {
            Spacer(Modifier.height(10.dp))
            InlineNotice(
                message = currentNotice.message,
                tone = if (currentNotice.error) NoticeTone.ERROR else NoticeTone.INFO,
                actionText = currentNotice.actionText,
                onAction = currentNotice.actionUrl?.let { url -> { openUrl(url) } },
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
