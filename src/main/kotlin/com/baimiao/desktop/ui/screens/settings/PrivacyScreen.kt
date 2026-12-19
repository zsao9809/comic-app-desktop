package com.baimiao.desktop.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.ExternalLinks
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.InlineNotice
import com.baimiao.desktop.ui.components.NoticeTone
import com.baimiao.desktop.ui.theme.BaimiaoColors
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType

internal object PrivacyStrings {
    const val title = "隐私与许可"
    const val headline = "无账号，不收集阅读数据。"
    const val noticesTitle = "第三方声明"
    const val fontLicenseTitle = "字体许可 · Baimiao Serif（SIL OFL 1.1）"
    const val dataTitle = "数据目录与仓库"
    const val dataDesc = "以上说明同样适用于当前本机数据目录；除非你主动使用 WebDAV 同步/上传，应用不会向任何自建服务器发送阅读数据。"
    const val openRepo = "打开发布仓库"
    const val openRepoFailedPrefix = "无法打开浏览器，请手动访问："

    val fallbackPrivacy = """
# 白描桌面版 · 隐私说明

白描是一个本地优先的漫画阅读器。没有账号，没有广告，没有统计或崩溃分析 SDK；数据默认只保存在本机，也不会自动上传。可选的 WebDAV 同步默认关闭，只有你主动配置并点击相关操作时才会访问你指定的服务器。

## 数据保存在哪里

所有应用数据都保存在本机用户目录下的 `Baimiao` 文件夹，包括 SQLite 数据库（`baimiao.db`、`downloads.db`）、设置文件（`settings.json`）、离线下载页面（`downloads/`）、图片缓存（`image-cache/`）、WebDAV 配置与加密凭据（`webdav.json`）以及覆盖导入前的本地恢复快照（`recovery/`）。卸载应用不会自动删除这个目录里的个人数据；如需彻底清除，请在关闭应用后手动删除该目录。

## 网络请求

只有你主动浏览、搜索、打开作品详情、在线阅读或下载章节时，应用才会向对应内容源及其图片 CDN 发起请求。WebDAV 同步仅在手动触发时访问你配置的服务器，且只发送书架、历史与章节阅读进度三张表；不上传搜索记录、设置、离线下载、图片缓存或成人内容确认。WebDAV 密码仅保存在本机并受系统加密保护（Windows DPAPI），不进入同步包、导出文件、云端文件或日志。

## 备份

同步与导出使用 `baimiao-sync` v1 三表 JSON（书架、历史、阅读进度），不包含离线下载、图片缓存、搜索记录、设置与 WebDAV 凭据。覆盖导入前会自动写入本地 `recovery/` 恢复快照；离线图片文件不会进入 JSON 包。旧版完整备份仅保留导入兼容。

## 内容与版权

白描不托管、存储或分发漫画内容。在线内容来自各内容源的公开接口或页面；离线下载仅用于你在本机阅读。请遵守所在地区法律与内容源条款，支持正版。
""".trimIndent()

    val fallbackNotices = """
使用 Kotlin、Compose Multiplatform、Coil、OkHttp、Jsoup、sqlite-jdbc 与 JNA 构建。

- Kotlin / kotlinx.coroutines / kotlinx.serialization — Apache-2.0
- Compose Multiplatform Desktop — Apache-2.0
- OkHttp / Okio — Apache-2.0
- Coil 3 — Apache-2.0
- Jsoup — MIT
- SQLite JDBC (Xerial) — Apache-2.0
- JNA / JNA Platform — Apache-2.0 / LGPL-2.1（本项目按 Apache-2.0 使用；用于防休眠、网络计费与 Windows DPAPI 凭据保护）
- JUnit 4 / MockWebServer（测试）— EPL-1.0 / Apache-2.0
- OkHttp TLS（测试依赖）— Apache-2.0
""".trimIndent()

    const val fallbackOfl =
        "Baimiao Serif 基于 Noto Serif SC 2.003 的子集并改名，遵循 SIL Open Font License 1.1。" +
            "许可证全文随应用内置（legal/OFL-BaimiaoSerif.txt）并随项目仓库发布。"
}

private val tableSeparatorRegex = Regex("^\\|?[\\s:\\-|]+\\|?$")
private val orderedListRegex = Regex("^(\\d+\\.)\\s+(.*)$")

private fun loadLegalResource(path: String): String? =
    runCatching {
        object {}.javaClass.getResourceAsStream(path)
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
    }.getOrNull()?.takeIf { it.isNotBlank() }

@Composable
fun PrivacyScreen(
    container: AppContainer,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val privacyDoc = remember { loadLegalResource("/legal/PRIVACY.md") ?: PrivacyStrings.fallbackPrivacy }
    val noticesDoc = remember { loadLegalResource("/legal/THIRD_PARTY_NOTICES.md") ?: PrivacyStrings.fallbackNotices }
    val oflDoc = remember { loadLegalResource("/legal/OFL-BaimiaoSerif.txt") ?: PrivacyStrings.fallbackOfl }
    var repoOpenFailed by remember { mutableStateOf(false) }

    SettingsSubpage(
        title = PrivacyStrings.title,
        onBack = onBack,
        modifier = modifier.testTag("privacy_screen"),
        maxWidth = 860.dp,
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = PrivacyStrings.headline,
            style = BaimiaoType.headlineMedium,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(12.dp))
        LegalMarkdown(text = privacyDoc)

        SettingsSection(title = PrivacyStrings.noticesTitle) {
            Spacer(Modifier.height(6.dp))
            LegalMarkdown(text = noticesDoc, skipFirstHeading = true)
        }

        SettingsSection(title = PrivacyStrings.fontLicenseTitle) {
            Spacer(Modifier.height(6.dp))
            val shape = RoundedCornerShape(4.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.paperRaised)
                    .border(0.6.dp, colors.rule, shape)
                    .padding(14.dp),
            ) {
                Text(
                    text = oflDoc,
                    style = BaimiaoType.bodySmall,
                    color = colors.inkMuted,
                )
            }
        }

        SettingsSection(title = PrivacyStrings.dataTitle) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = container.paths.root.toString(),
                style = BaimiaoType.bodySmall,
                color = colors.ink,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = PrivacyStrings.dataDesc,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
            Spacer(Modifier.height(12.dp))
            BaimiaoButton(
                text = PrivacyStrings.openRepo,
                onClick = {
                    repoOpenFailed = !ExternalLinks.open(AppInfo.repositoryUrl)
                },
                primary = false,
                minHeight = 40.dp,
                leadingIcon = Icons.Outlined.OpenInNew,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = AppInfo.repositoryUrl,
                style = BaimiaoType.labelSmall,
                color = colors.inkFaint,
            )
            if (repoOpenFailed) {
                Spacer(Modifier.height(10.dp))
                InlineNotice(
                    message = PrivacyStrings.openRepoFailedPrefix + AppInfo.repositoryUrl,
                    tone = NoticeTone.ERROR,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Minimal line-based Markdown renderer for the bundled legal documents (headings, lists, paragraphs, inline bold/code). */
@Composable
private fun LegalMarkdown(
    text: String,
    modifier: Modifier = Modifier,
    skipFirstHeading: Boolean = false,
) {
    val colors = BaimiaoTheme.colors
    val lines = remember(text) { text.lines() }
    val firstHeadingIndex = remember(lines) { lines.indexOfFirst { it.trim().startsWith("# ") } }
    Column(modifier.fillMaxWidth()) {
        lines.forEachIndexed { index, raw ->
            if (skipFirstHeading && index == firstHeadingIndex) return@forEachIndexed
            val trimmed = raw.trim()
            when {
                trimmed.isEmpty() -> Spacer(Modifier.height(8.dp))
                trimmed.startsWith("## ") -> {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = inlineMarkdown(trimmed.removePrefix("## ").trim(), colors),
                        style = BaimiaoType.titleMedium,
                        color = colors.ink,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                trimmed.startsWith("### ") -> {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = inlineMarkdown(trimmed.removePrefix("### ").trim(), colors),
                        style = BaimiaoType.titleSmall,
                        color = colors.ink,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                trimmed.startsWith("# ") -> {
                    Text(
                        text = inlineMarkdown(trimmed.removePrefix("# ").trim(), colors),
                        style = BaimiaoType.headlineSmall,
                        color = colors.ink,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                        Text(
                            text = "·",
                            style = BaimiaoType.bodyMedium,
                            color = colors.inkFaint,
                            modifier = Modifier.width(14.dp),
                        )
                        Text(
                            text = inlineMarkdown(trimmed.drop(2).trim(), colors),
                            style = BaimiaoType.bodyMedium,
                            color = colors.inkMuted,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                orderedListRegex.matches(trimmed) -> {
                    val match = orderedListRegex.matchEntire(trimmed)
                    if (match != null) {
                        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                            Text(
                                text = match.groupValues[1],
                                style = BaimiaoType.bodyMedium,
                                color = colors.inkFaint,
                                modifier = Modifier.width(26.dp),
                            )
                            Text(
                                text = inlineMarkdown(match.groupValues[2], colors),
                                style = BaimiaoType.bodyMedium,
                                color = colors.inkMuted,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                trimmed.startsWith("|") -> {
                    if (!tableSeparatorRegex.matches(trimmed)) {
                        Text(
                            text = trimmed,
                            style = BaimiaoType.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = colors.inkMuted,
                            modifier = Modifier.padding(vertical = 1.dp),
                        )
                    }
                }
                else -> {
                    Text(
                        text = inlineMarkdown(trimmed, colors),
                        style = BaimiaoType.bodyMedium,
                        color = colors.inkMuted,
                    )
                }
            }
        }
    }
}

private fun inlineMarkdown(text: String, colors: BaimiaoColors): AnnotatedString {
    val builder = AnnotatedString.Builder()
    var bold = false
    var code = false
    val buffer = StringBuilder()
    fun flush() {
        if (buffer.isEmpty()) return
        val style = SpanStyle(
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            fontFamily = if (code) FontFamily.Monospace else null,
            color = if (bold || code) colors.ink else Color.Unspecified,
        )
        builder.pushStyle(style)
        builder.append(buffer.toString())
        builder.pop()
        buffer.clear()
    }
    var index = 0
    while (index < text.length) {
        when {
            text.startsWith("**", index) -> {
                flush()
                bold = !bold
                index += 2
            }
            text[index] == '`' -> {
                flush()
                code = !code
                index += 1
            }
            else -> {
                buffer.append(text[index])
                index += 1
            }
        }
    }
    flush()
    return builder.toAnnotatedString()
}
