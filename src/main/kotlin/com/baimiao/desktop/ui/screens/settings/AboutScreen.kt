package com.baimiao.desktop.ui.screens.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.theme.BaimiaoSerif
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType

internal object AboutStrings {
    const val title = "关于白描"
    const val brand = "白描"
    const val previewStamp = "预览版"
    const val previewNote = "预览版包含非官方预览源，仅供个人调试，正式版不包含。"
    const val openPrivacy = "查看隐私与许可"
    const val sectionApp = "关于这本应用"
    const val sectionContent = "内容与版权"
    const val sectionPrivacy = "隐私"
    const val sectionOss = "开源与致谢"

    const val appBody =
        "白描是一个安静、本地优先的中文漫画阅读器，把发现、追更、下载和沉浸阅读收进一本书里。无账号、无广告、无社交信息流。"

    const val contentRelease =
        "正式版仅内置两个官方公开内容源：默认内容源咚漫只读取官网公开的免费章节，不绕过登录、付费或地区限制；可选内容源 MangaDex 通过公开 API 读取中文与繁体中文漫画，仅展示安全内容分级。" +
            "白描不托管漫画，也不绕过任何付费或登录限制。作品与汉化内容归原作者、出版方与汉化组所有，请在条件允许时支持正版。"

    const val ossBody =
        "使用 Kotlin、Compose Multiplatform、Coil、OkHttp、Jsoup、sqlite-jdbc 与 JNA 构建。界面使用 Baimiao Serif 品牌字体（基于 Noto Serif SC 子集，遵循 SIL OFL 1.1）。完整第三方声明与字体许可文本见「隐私与许可」页。"

    const val privacyLocal =
        "应用不创建账号、不接入遥测或广告；只有你主动浏览在线内容或手动执行 WebDAV 同步时才会发送对应请求。WebDAV 账号密码只保存在本机并受系统加密保护，同步仅上传书架、浏览历史与阅读进度，不包含搜索记录、设置、离线下载或图片缓存。"

    const val privacyNetwork =
        "加载网络图片与内容时，请求只会直接发送到你选择的内容源及其图片 CDN，搜索时还会发送搜索词。在线图片进入最多 256 MB 的本地缓存，可在设置中清除；支持导出/导入 baimiao-sync 同步包，并保留旧版本地完整备份导入兼容。"

    fun versionLine(): String = "版本 ${AppInfo.version} · ${AppInfo.edition.label}"

    fun contentPreview(names: String): String =
        "当前为预览版：除咚漫与 MangaDex 两个官方内容源外，还注册了预览内容源（$names），其中包含非官方聚合源、成人内容源与原创演示书库，仅供个人调试，正式版不包含也不打包。" +
            "JMComic 为成人内容源，首次选择前需确认已成年并了解内容分级；演示书库的画作与故事均为原创虚构内容。" +
            "白描不托管漫画，也不提供绕过付费或登录限制的能力；作品与汉化内容归原作者、出版方与汉化组所有，请在条件允许时支持正版。"

    fun privacyIntro(rootPath: String): String =
        "书架、阅读进度、搜索记录、偏好设置与离线下载只保存在本机数据目录：\n$rootPath"
}

@Composable
fun AboutScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by container.settingsStore.state.collectAsState()
    val previewNames = container.sources.previewSources.joinToString("、") { it.name }
        .ifBlank { "漫画社、再漫画、拷贝漫画、JMComic、演示书库" }
    val contentBody = if (AppInfo.isPreview) {
        AboutStrings.contentPreview(previewNames)
    } else {
        AboutStrings.contentRelease
    }
    SettingsSubpage(
        title = AboutStrings.title,
        onBack = onBack,
        modifier = modifier.testTag("about_screen"),
        maxWidth = 1000.dp,
    ) {
        Spacer(Modifier.height(12.dp))
        AboutHeaderCard(onOpenPrivacy = onOpenPrivacy)
        Spacer(Modifier.height(16.dp))
        val rootPath = container.paths.root.toString()
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val twoPane = maxWidth >= 760.dp
            if (twoPane) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(Modifier.weight(1f)) {
                        AboutCard(title = AboutStrings.sectionApp) {
                            AboutBody(AboutStrings.appBody)
                        }
                        Spacer(Modifier.height(14.dp))
                        AboutCard(title = AboutStrings.sectionContent) {
                            AboutBody(contentBody)
                        }
                        Spacer(Modifier.height(14.dp))
                        AboutCard(title = AboutStrings.sectionOss) {
                            AboutBody(AboutStrings.ossBody)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        PrivacyCard(rootPath = rootPath)
                        Spacer(Modifier.height(14.dp))
                        UpdateCard(
                            container = container,
                            lastUpdateCheck = settings.lastUpdateCheck,
                            onMessage = onMessage,
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    AboutCard(title = AboutStrings.sectionApp) {
                        AboutBody(AboutStrings.appBody)
                    }
                    Spacer(Modifier.height(14.dp))
                    AboutCard(title = AboutStrings.sectionContent) {
                        AboutBody(contentBody)
                    }
                    Spacer(Modifier.height(14.dp))
                    PrivacyCard(rootPath = rootPath)
                    Spacer(Modifier.height(14.dp))
                    AboutCard(title = AboutStrings.sectionOss) {
                        AboutBody(AboutStrings.ossBody)
                    }
                    Spacer(Modifier.height(14.dp))
                    UpdateCard(
                        container = container,
                        lastUpdateCheck = settings.lastUpdateCheck,
                        onMessage = onMessage,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PrivacyCard(rootPath: String) {
    AboutCard(title = AboutStrings.sectionPrivacy) {
        AboutBody(AboutStrings.privacyIntro(rootPath))
        Spacer(Modifier.height(8.dp))
        AboutBody(AboutStrings.privacyLocal)
        Spacer(Modifier.height(8.dp))
        AboutBody(AboutStrings.privacyNetwork)
    }
}

@Composable
private fun UpdateCard(
    container: AppContainer,
    lastUpdateCheck: Long,
    onMessage: (String) -> Unit,
) {
    AboutCard(title = null) {
        UpdateCheckSection(
            container = container,
            lastUpdateCheck = lastUpdateCheck,
            onMessage = onMessage,
        )
    }
}

@Composable
private fun AboutHeaderCard(onOpenPrivacy: () -> Unit) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource("icon.png"),
            contentDescription = "白描应用图标",
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .testTag("about_app_icon"),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = AboutStrings.brand,
                    style = BaimiaoType.headlineMedium,
                    color = colors.ink,
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.seal),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "白",
                        color = colors.onIndigo,
                        fontFamily = BaimiaoSerif,
                        fontSize = 14.sp,
                        lineHeight = 16.sp,
                    )
                }
                if (AppInfo.isPreview) {
                    Spacer(Modifier.width(10.dp))
                    SealStamp(AboutStrings.previewStamp)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = AboutStrings.versionLine(),
                style = BaimiaoType.labelMedium,
                color = colors.inkMuted,
            )
            if (AppInfo.isPreview) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = AboutStrings.previewNote,
                    style = BaimiaoType.bodySmall,
                    color = colors.seal,
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        BaimiaoButton(
            text = AboutStrings.openPrivacy,
            onClick = onOpenPrivacy,
            primary = false,
            minHeight = 38.dp,
            modifier = Modifier.testTag("about_privacy"),
        )
    }
}

@Composable
private fun AboutCard(
    title: String?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(6.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        if (title != null) {
            Text(
                text = title,
                style = BaimiaoType.titleMedium,
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(8.dp))
        }
        content()
    }
}

@Composable
private fun AboutBody(text: String) {
    Text(
        text = text,
        style = BaimiaoType.bodySmall,
        color = BaimiaoTheme.colors.inkMuted,
    )
}
