package com.baimiao.desktop.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.ExternalLinks
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal object SourceInfoStrings {
    const val title = "内容源"
    const val previewStamp = "预览版"
    const val currentTag = "当前来源"
    const val officialGroupTitle = "官方内容源"
    const val officialGroupSubtitle = "正式版内置：默认咚漫，可选 MangaDex。"
    const val previewGroupTitle = "预览内容源"
    const val previewGroupSubtitle = "非官方公开页面/API、成人源与原创演示书库；仅在预览构建中注册，正式版不打包。"
    const val introRelease = "白描不托管漫画。正式版仅包含官方公开内容源：默认咚漫与 MangaDex。阅读请求会直接发送到你选择的内容源。"
    const val introPreview = "白描不托管漫画。正式版仅包含官方公开内容源；当前预览版额外展示「预览内容源（非官方 · 仅预览构建 · 仅供个人调试，正式版不包含）」。阅读请求会直接发送到你选择的内容源。"
    const val selectHint = "点击卡片设为默认内容源"
    const val busyHint = "正在处理，请稍候…"
    const val adultWebsiteHidden = "年满 18 岁并确认内容分级后显示外部网站"
    const val legalTitle = "关于内容与版权"
    const val legalOfficial = "默认内容源咚漫只读取官网公开的免费章节，不绕过登录、付费或地区限制；可选内容源 MangaDex 通过公开 API 读取中文与繁体中文漫画，仅展示安全内容分级。白描不托管漫画，作品与汉化内容的版权归原平台、原作者、出版方与汉化组所有，请在条件允许时支持正版。"
    const val legalCommon = "白描不托管漫画；离线内容仅保存在本机；在线图片会进入最多 256 MB 的本地临时缓存，可随时在设置中清除。如果你认为某部作品的权利受到侵犯，请先通过对应内容源的举报与下架流程联系平台。"
    const val demoNote = "演示书库仅存在于预览构建中，其中的画作与故事都是为产品测试原创的虚构内容，正式版不包含。"

    const val dialogTitle = "确认进入成人内容源？"
    const val dialogCancel = "取消"
    const val dialogConfirm = "我已成年，继续"

    const val tagAdult = "成人内容 · 需年龄确认"
    const val tagOfficial = "官方公开内容"
    const val tagPreviewOnly = "仅预览构建"
    const val tagDownload = "支持离线下载"
    const val tagOnlineOnly = "仅在线阅读"
    const val tagSearch = "支持搜索"
    const val tagDataSaver = "支持省流图片"

    fun versionBadge(): String = "当前版本：${AppInfo.edition.label} ${AppInfo.version}"
    fun legalPreview(names: String): String =
        "预览版额外注册的 $names 均为非官方内容或原创演示内容，仅在预览构建中提供，仅供个人调试，正式版不包含，且不提供任何绕过付费或登录的能力。" +
            "JMComic 为成人内容源，首次选择前需确认已成年并了解内容分级，确认前不显示其外部网站链接；演示书库的画作与故事均为原创虚构内容。"

    fun dialogMessage(name: String): String =
        "「$name」是非官方成人内容预览源，仅在预览构建中提供，包含成人内容，仅供个人调试，正式版不包含。\n\n" +
            "继续即表示你确认已年满 18 岁（或你所在地区的法定成年年龄），并自行承担访问责任。确认后才会切换到该源并显示其外部网站链接。"

    fun currentAlready(name: String) = "当前已是「$name」"
    fun switched(name: String) = "已切换到「$name」"
    fun switchedAdult(name: String) = "已切换到「$name」（已确认成人内容）"
    fun switchFailed(name: String, detail: String) = "切换到「$name」失败：$detail"
    fun openWebsiteFailed(name: String) = "无法打开「$name」的网站链接"
    fun speedTestAction(name: String) = "测速「$name」"
    fun speedTestDesc(name: String) = "测试「$name」的源站端点"
    fun tagNetworkReset(label: String = "线路") = "可重置$label"
    fun resetAction(name: String, label: String = "线路") = "重置「$name」${label}候选与健康度"
    fun resettingAction(name: String, label: String = "线路") = "正在重置「$name」${label}候选与健康度…"
    fun resetDesc(name: String, label: String = "线路") = "重置「$name」的${label}候选与健康度"
    fun openWebsiteDesc(name: String) = "打开「$name」的外部网站"
    fun resetSuccess(name: String, label: String = "线路") = "已重置「$name」的${label}候选与健康度"
    fun resetFailed(name: String, reason: String) = "重置「$name」失败：$reason"

    fun displayWebsite(url: String): String =
        url.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
}

private data class CapabilityTagSpec(
    val text: String,
    val highlighted: Boolean = false,
    val danger: Boolean = false,
)

private fun capabilityTagSpecs(source: ComicSource): List<CapabilityTagSpec> = buildList {
    if (source.isAdultContent) {
        add(CapabilityTagSpec(SourceInfoStrings.tagAdult, danger = true))
    }
    if (source.isOfficial) {
        add(CapabilityTagSpec(SourceInfoStrings.tagOfficial))
    } else {
        add(CapabilityTagSpec(SourceInfoStrings.tagPreviewOnly, highlighted = true))
    }
    add(
        CapabilityTagSpec(
            if (source.capabilities.supportsDownload) {
                SourceInfoStrings.tagDownload
            } else {
                SourceInfoStrings.tagOnlineOnly
            },
        ),
    )
    add(CapabilityTagSpec(SourceInfoStrings.tagSearch))
    if (source.capabilities.supportsDataSaver) {
        add(CapabilityTagSpec(SourceInfoStrings.tagDataSaver))
    }
    if (source.supportsNetworkReset) {
        add(CapabilityTagSpec(SourceInfoStrings.tagNetworkReset(source.networkResetLabel)))
    }
}

@Composable
fun SourceInfoScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenSpeedTest: (sourceId: String) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val settings by container.settingsStore.state.collectAsState()
    val latestOnMessage = rememberUpdatedState(onMessage)
    var pendingAdult by remember { mutableStateOf<ComicSource?>(null) }
    var resettingId by remember { mutableStateOf<String?>(null) }
    var switching by remember { mutableStateOf(false) }

    fun openWebsite(source: ComicSource) {
        val url = source.websiteUrl.trim()
        if (url.isEmpty() || !ExternalLinks.open(url)) {
            latestOnMessage.value(SourceInfoStrings.openWebsiteFailed(source.name))
        }
    }

    fun applySwitch(source: ComicSource, adultConfirmed: Boolean) {
        if (switching || resettingId != null) return
        switching = true
        try {
            if (adultConfirmed) {
                container.settingsStore.update { current ->
                    current.copy(
                        confirmedAdultSourceIds = current.confirmedAdultSourceIds + source.id,
                        defaultSource = source.id,
                    )
                }
            } else {
                container.settingsStore.update { current -> current.copy(defaultSource = source.id) }
            }
            latestOnMessage.value(
                if (adultConfirmed || source.isAdultContent) {
                    SourceInfoStrings.switchedAdult(source.name)
                } else {
                    SourceInfoStrings.switched(source.name)
                },
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            latestOnMessage.value(
                SourceInfoStrings.switchFailed(source.name, SourceErrorMessages.diskMessage(t)),
            )
        } finally {
            switching = false
        }
    }

    fun selectSource(source: ComicSource) {
        if (switching || resettingId != null) return
        val current = container.settingsStore.current
        if (current.defaultSource == source.id) {
            latestOnMessage.value(SourceInfoStrings.currentAlready(source.name))
            return
        }
        if (source.isAdultContent && source.id !in current.confirmedAdultSourceIds) {
            pendingAdult = source
            return
        }
        applySwitch(source, adultConfirmed = source.isAdultContent)
    }

    fun resetNetwork(source: ComicSource) {
        if (switching || resettingId != null) return
        resettingId = source.id
        scope.launch {
            var failure: Throwable? = null
            var success = false
            try {
                success = source.resetNetworkState()
                if (!success) {
                    failure = IllegalStateException("当前没有可重置的${source.networkResetLabel}状态")
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                failure = t
            } finally {
                resettingId = null
            }
            val error = failure
            if (error == null && success) {
                latestOnMessage.value(SourceInfoStrings.resetSuccess(source.name, source.networkResetLabel))
            } else {
                val reason = error?.message?.takeIf { it.isNotBlank() }
                    ?: error?.let { it::class.simpleName }
                    ?: "未知错误"
                latestOnMessage.value(SourceInfoStrings.resetFailed(source.name, reason))
            }
        }
    }

    // Group by registry display order (sources.all: official first, then preview sources).
    val allSources = container.sources.all
    val officialSources = allSources.filter { it.isOfficial }
    val previewSources = allSources.filterNot { it.isOfficial }
    val busy = resettingId != null || switching
    val previewNames = previewSources.joinToString("、") { it.name }
        .ifBlank { "漫画社、再漫画、拷贝漫画、JMComic、演示书库" }

    SettingsSubpage(
        title = SourceInfoStrings.title,
        onBack = onBack,
        modifier = modifier.testTag("source_info_screen"),
        maxWidth = 900.dp,
        overlay = {
            val pending = pendingAdult
            if (pending != null) {
                BaimiaoConfirmDialog(
                    title = SourceInfoStrings.dialogTitle,
                    message = SourceInfoStrings.dialogMessage(pending.name),
                    confirmText = SourceInfoStrings.dialogConfirm,
                    dismissText = SourceInfoStrings.dialogCancel,
                    dangerous = true,
                    onDismissRequest = { pendingAdult = null },
                    onConfirm = {
                        pendingAdult = null
                        applySwitch(pending, adultConfirmed = true)
                    },
                )
            }
        },
    ) {
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingsTag(
                text = SourceInfoStrings.versionBadge(),
                highlighted = AppInfo.isPreview,
            )
            if (AppInfo.isPreview) {
                Spacer(Modifier.width(8.dp))
                SealStamp(SourceInfoStrings.previewStamp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (AppInfo.isPreview) SourceInfoStrings.introPreview else SourceInfoStrings.introRelease,
            style = BaimiaoType.bodyMedium,
            color = colors.inkMuted,
        )
        Spacer(Modifier.height(14.dp))

        if (officialSources.isNotEmpty()) {
            SourceGroupHeader(
                title = SourceInfoStrings.officialGroupTitle,
                subtitle = SourceInfoStrings.officialGroupSubtitle,
            )
            officialSources.forEach { source ->
                SourceInfoCard(
                    source = source,
                    selected = settings.defaultSource == source.id,
                    adultConfirmed = true,
                    busy = busy,
                    resetting = resettingId == source.id,
                    onSelect = { selectSource(source) },
                    onSpeedTest = { onOpenSpeedTest(source.id) },
                    onOpenWebsite = { openWebsite(source) },
                    onResetNetwork = if (source.supportsNetworkReset) {
                        { resetNetwork(source) }
                    } else {
                        null
                    },
                    modifier = Modifier.testTag("source_card_${source.id}"),
                )
                Spacer(Modifier.height(12.dp))
            }
            Spacer(Modifier.height(4.dp))
        }

        if (previewSources.isNotEmpty()) {
            SourceGroupHeader(
                title = SourceInfoStrings.previewGroupTitle,
                subtitle = SourceInfoStrings.previewGroupSubtitle,
            )
            previewSources.forEach { source ->
                val adultConfirmed = !source.isAdultContent ||
                    source.id in settings.confirmedAdultSourceIds
                SourceInfoCard(
                    source = source,
                    selected = settings.defaultSource == source.id,
                    adultConfirmed = adultConfirmed,
                    busy = busy,
                    resetting = resettingId == source.id,
                    onSelect = { selectSource(source) },
                    onSpeedTest = { onOpenSpeedTest(source.id) },
                    onOpenWebsite = { openWebsite(source) },
                    onResetNetwork = if (source.supportsNetworkReset) {
                        { resetNetwork(source) }
                    } else {
                        null
                    },
                    modifier = Modifier.testTag("source_card_${source.id}"),
                )
                Spacer(Modifier.height(12.dp))
            }
            Spacer(Modifier.height(4.dp))
        }

        SettingsSection(title = SourceInfoStrings.legalTitle) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(
                    text = SourceInfoStrings.legalOfficial,
                    style = BaimiaoType.bodySmall,
                    color = colors.inkMuted,
                )
                if (AppInfo.isPreview) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = SourceInfoStrings.legalPreview(previewNames),
                        style = BaimiaoType.bodySmall,
                        color = colors.inkMuted,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = SourceInfoStrings.demoNote,
                        style = BaimiaoType.bodySmall,
                        color = colors.inkMuted,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = SourceInfoStrings.legalCommon,
                    style = BaimiaoType.bodySmall,
                    color = colors.inkMuted,
                )
            }
        }
    }
}

@Composable
private fun SourceGroupHeader(title: String, subtitle: String) {
    val colors = BaimiaoTheme.colors
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Text(
            text = title,
            style = BaimiaoType.titleMedium,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = subtitle,
            style = BaimiaoType.bodySmall,
            color = colors.inkMuted,
        )
    }
}

@Composable
private fun SourceInfoCard(
    source: ComicSource,
    selected: Boolean,
    adultConfirmed: Boolean,
    busy: Boolean,
    resetting: Boolean,
    onSelect: () -> Unit,
    onSpeedTest: () -> Unit,
    onOpenWebsite: () -> Unit,
    onResetNetwork: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(
                width = if (focused) 2.dp else if (selected) 1.4.dp else 0.6.dp,
                color = if (focused) colors.seal else if (selected) colors.indigo else colors.rule,
                shape = shape,
            )
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                enabled = !busy,
                role = Role.RadioButton,
                onClick = onSelect,
            )
            .semantics {
                contentDescription = if (selected) {
                    "${source.name}，当前默认内容源"
                } else {
                    "${source.name}，设为默认内容源"
                }
            }
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (selected) colors.indigo else colors.inkFaint),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = source.name,
                style = BaimiaoType.titleLarge,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Spacer(Modifier.width(8.dp))
                SettingsTag(text = SourceInfoStrings.currentTag, highlighted = true)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(text = source.description, style = BaimiaoType.bodySmall, color = colors.inkMuted)
        Spacer(Modifier.height(10.dp))
        WrapRow(spacing = 6.dp) {
            capabilityTagSpecs(source).forEach { spec ->
                SettingsTag(text = spec.text, highlighted = spec.highlighted, danger = spec.danger)
            }
        }
        if (source.capabilities.sourceNote.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = source.capabilities.sourceNote,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
        }
        if (!selected) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (busy) SourceInfoStrings.busyHint else SourceInfoStrings.selectHint,
                style = BaimiaoType.labelSmall,
                color = colors.inkFaint,
            )
        }
        Spacer(Modifier.height(10.dp))
        Hairline()
        Spacer(Modifier.height(6.dp))
        if (source.isAdultContent && !adultConfirmed) {
            Text(
                text = SourceInfoStrings.adultWebsiteHidden,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )
        } else if (source.websiteUrl.isNotBlank()) {
            SourceActionButton(
                text = SourceInfoStrings.displayWebsite(source.websiteUrl),
                icon = Icons.Outlined.OpenInNew,
                onClick = onOpenWebsite,
                enabled = !busy,
                description = SourceInfoStrings.openWebsiteDesc(source.name),
            )
        }
        SourceActionButton(
            text = SourceInfoStrings.speedTestAction(source.name),
            icon = Icons.Outlined.Speed,
            onClick = onSpeedTest,
            enabled = !busy,
            description = SourceInfoStrings.speedTestDesc(source.name),
            modifier = Modifier.testTag("source_speed_test_${source.id}"),
        )
        if (onResetNetwork != null) {
            SourceActionButton(
                text = if (resetting) {
                    SourceInfoStrings.resettingAction(source.name, source.networkResetLabel)
                } else {
                    SourceInfoStrings.resetAction(source.name, source.networkResetLabel)
                },
                icon = Icons.Outlined.Refresh,
                onClick = onResetNetwork,
                enabled = !busy,
                description = SourceInfoStrings.resetDesc(source.name, source.networkResetLabel),
            )
        }
    }
}

@Composable
private fun SourceActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean,
    description: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(3.dp)
    Row(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) colors.seal else Color.Transparent,
                shape = shape,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClickLabel = description ?: text,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .semantics {
                if (!description.isNullOrBlank()) contentDescription = description
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) colors.indigo else colors.inkFaint,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = BaimiaoType.labelMedium,
            color = if (enabled) colors.indigo else colors.inkFaint,
            maxLines = 2,
        )
    }
}
