package com.baimiao.desktop.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.EndpointProbeState
import com.baimiao.desktop.core.model.SourceEndpointKind
import com.baimiao.desktop.core.model.SourceProbeRow
import com.baimiao.desktop.core.model.SourceProbeSummary
import com.baimiao.desktop.data.source.SourceSpeedTester
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.EmptyState
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal object SourceSpeedTestStrings {
    const val title = "源站测速"
    const val missingTitle = "未找到该内容源"
    const val missingMessage = "请返回内容源列表重新选择要测速的内容源。"
    const val back = "返回"
    const val currentBadge = "当前内容源"
    const val intro = "测速会直接请求该内容源的公开端点或域名（不读取缓存），结果受当前网络波动影响；HTTP 4xx/5xx 响应也会计为可达，但会以红色标出。"
    const val previewExtra = "预览内容源的端点可能包含临时参数或域名分发，结果仅供参考。"
    const val start = "开始测速"
    const val rerun = "重新测速"
    const val running = "正在测速…"
    const val emptyTitle = "该内容源没有可测速的远程端点"
    const val emptyDemo = "本地演示源不发起网络请求，因此没有可测速的远程端点。"
    const val emptyOther = "该内容源当前没有公开的 API、备用地址、域名或图片端点可供测速。"
    const val idle = "未测速"
    const val testing = "测速中"
    const val unknownFailure = "测速失败"
    const val sectionLabel = "测速端点"

    fun endpointCount(count: Int) = "$count 个端点"
    fun summaryProgress(completed: Int, total: Int) = "$completed/$total"
    fun summaryDone(reached: Int, failed: Int) = "$reached 个可达 · $failed 个失败"
    fun reachable(latencyMs: Long, statusCode: Int) = "$latencyMs ms · HTTP $statusCode"
    fun probeFailed(detail: String) = "测速失败：$detail"
}

private val endpointKindOrder = listOf(
    SourceEndpointKind.API,
    SourceEndpointKind.BACKUP,
    SourceEndpointKind.DOMAIN,
    SourceEndpointKind.IMAGE,
)

private class SpeedTestRunState {
    var generation: Int = 0
    var job: Job? = null
    var tester: SourceSpeedTester? = null
}

@Composable
fun SourceSpeedTestScreen(
    container: AppContainer,
    sourceId: String,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val settings by container.settingsStore.state.collectAsState()
    val latestOnMessage = rememberUpdatedState(onMessage)

    val source: ComicSource? = remember(sourceId) {
        runCatching { container.sources.get(sourceId) }.getOrNull()
    }
    val endpoints = remember(source) {
        source?.let { runCatching { it.diagnosticEndpoints() }.getOrDefault(emptyList()) }.orEmpty()
    }
    val rowsState = remember(source) {
        mutableStateOf(endpoints.map { endpoint -> SourceProbeRow(endpoint, EndpointProbeState.Idle) })
    }
    val runningState = remember(source) { mutableStateOf(false) }
    val hasRunState = remember(source) { mutableStateOf(false) }
    val runState = remember(source) { SpeedTestRunState() }

    DisposableEffect(runState) {
        onDispose {
            runState.generation += 1
            runState.job?.cancel()
        }
    }

    fun runTest() {
        if (source == null || endpoints.isEmpty() || runningState.value) return
        val gen = runState.generation + 1
        runState.generation = gen
        runState.job?.cancel()
        rowsState.value = endpoints.map { endpoint -> SourceProbeRow(endpoint, EndpointProbeState.Idle) }
        runningState.value = true
        hasRunState.value = true
        val tester = runState.tester ?: SourceSpeedTester(container.httpClient).also { runState.tester = it }
        runState.job = scope.launch {
            try {
                val semaphore = Semaphore(3)
                coroutineScope {
                    endpoints.forEachIndexed { index, endpoint ->
                        launch {
                            semaphore.withPermit {
                                if (runState.generation != gen) return@withPermit
                                updateProbeRow(rowsState, index, gen, runState, EndpointProbeState.Testing)
                                val result = try {
                                    tester.probe(endpoint)
                                } catch (c: CancellationException) {
                                    throw c
                                } catch (t: Throwable) {
                                    EndpointProbeState.Failed(
                                        t.message?.takeIf { it.isNotBlank() }
                                            ?: SourceSpeedTestStrings.unknownFailure,
                                    )
                                }
                                updateProbeRow(rowsState, index, gen, runState, result)
                            }
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                if (runState.generation == gen) {
                    rowsState.value = rowsState.value.map { row ->
                        if (row.state is EndpointProbeState.Testing) {
                            row.copy(state = EndpointProbeState.Failed(SourceSpeedTestStrings.unknownFailure))
                        } else {
                            row
                        }
                    }
                    latestOnMessage.value(
                        SourceSpeedTestStrings.probeFailed(
                            t.message?.takeIf { it.isNotBlank() } ?: SourceSpeedTestStrings.unknownFailure,
                        ),
                    )
                }
            } finally {
                if (runState.generation == gen) {
                    runningState.value = false
                }
            }
        }
    }

    SettingsSubpage(
        title = SourceSpeedTestStrings.title,
        onBack = onBack,
        modifier = modifier.testTag("source_speed_test_screen"),
        maxWidth = 900.dp,
    ) {
        if (source == null) {
            EmptyState(
                title = SourceSpeedTestStrings.missingTitle,
                message = SourceSpeedTestStrings.missingMessage,
                actionText = SourceSpeedTestStrings.back,
                onAction = onBack,
                modifier = Modifier.testTag("speed_test_missing_source"),
            )
        } else {
            val rows = rowsState.value
            val isRunning = runningState.value
            val hasRun = hasRunState.value
            val summary = SourceProbeSummary(
                reached = rows.count { it.state is EndpointProbeState.Reachable },
                failed = rows.count { it.state is EndpointProbeState.Failed },
                testing = rows.count { it.state is EndpointProbeState.Testing },
                idle = rows.count { it.state is EndpointProbeState.Idle },
            )
            val completed = summary.reached + summary.failed

            Spacer(Modifier.height(8.dp))
            SpeedTestSummaryCard(
                source = source,
                endpointCount = endpoints.size,
                isCurrentSource = settings.defaultSource == source.id,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = buildString {
                    append(SourceSpeedTestStrings.intro)
                    if (source.isPreviewOnly) {
                        append(' ')
                        append(SourceSpeedTestStrings.previewExtra)
                    }
                },
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )

            if (endpoints.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                EmptyState(
                    title = SourceSpeedTestStrings.emptyTitle,
                    message = if (source.id == ComicSource.SOURCE_ID_DEMO) {
                        SourceSpeedTestStrings.emptyDemo
                    } else {
                        SourceSpeedTestStrings.emptyOther
                    },
                    modifier = Modifier.testTag("speed_test_empty"),
                )
            } else {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BaimiaoButton(
                        text = when {
                            isRunning -> SourceSpeedTestStrings.running
                            hasRun -> SourceSpeedTestStrings.rerun
                            else -> SourceSpeedTestStrings.start
                        },
                        onClick = { runTest() },
                        enabled = !isRunning && endpoints.isNotEmpty(),
                        primary = true,
                        minHeight = 40.dp,
                        modifier = Modifier.testTag("speed_test_run"),
                    )
                    val progressText = when {
                        isRunning -> SourceSpeedTestStrings.summaryProgress(completed, endpoints.size)
                        hasRun -> SourceSpeedTestStrings.summaryDone(summary.reached, summary.failed)
                        else -> null
                    }
                    if (progressText != null) {
                        Text(
                            text = progressText,
                            style = BaimiaoType.labelMedium,
                            color = colors.inkMuted,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("speed_test_summary")
                                .semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                endpointKindOrder.forEach { kind ->
                    val groupRows = rows.filter { it.endpoint.kind == kind }
                    if (groupRows.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = kind.label,
                            style = BaimiaoType.labelLarge,
                            color = colors.inkMuted,
                            modifier = Modifier
                                .padding(bottom = 8.dp)
                                .semantics { heading() },
                        )
                        groupRows.forEachIndexed { index, row ->
                            SpeedProbeCard(row = row)
                            if (index != groupRows.lastIndex) {
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun updateProbeRow(
    rowsState: MutableState<List<SourceProbeRow>>,
    index: Int,
    generation: Int,
    runState: SpeedTestRunState,
    state: EndpointProbeState,
) {
    if (runState.generation != generation) return
    val current = rowsState.value
    if (index !in current.indices) return
    rowsState.value = current.mapIndexed { rowIndex, row ->
        if (rowIndex == index) row.copy(state = state) else row
    }
}

@Composable
private fun SpeedTestSummaryCard(
    source: ComicSource,
    endpointCount: Int,
    isCurrentSource: Boolean,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(4.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape)
            .testTag("speed_test_source_card")
            .padding(16.dp),
    ) {
        Text(
            text = source.name,
            style = BaimiaoType.titleLarge,
            color = colors.ink,
        )
        Spacer(Modifier.height(8.dp))
        WrapRow(spacing = 6.dp) {
            if (isCurrentSource) {
                SettingsTag(text = SourceSpeedTestStrings.currentBadge, highlighted = true)
            }
            SettingsTag(text = SourceSpeedTestStrings.endpointCount(endpointCount))
            if (source.isPreviewOnly) {
                SettingsTag(text = SourceInfoStrings.tagPreviewOnly, highlighted = true)
            }
            if (source.isAdultContent) {
                SettingsTag(text = SourceInfoStrings.tagAdult, danger = true)
            }
        }
        if (source.websiteUrl.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = source.websiteUrl,
                style = BaimiaoType.labelSmall,
                color = colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (source.description.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = source.description,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
        }
    }
}

@Composable
private fun SpeedProbeCard(row: SourceProbeRow) {
    val colors = BaimiaoTheme.colors
    val endpoint = row.endpoint
    val shape = RoundedCornerShape(4.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape)
            .testTag("speed_probe_${endpoint.id}")
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = endpoint.name,
                style = BaimiaoType.titleSmall,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            ProbeStatus(state = row.state)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = endpoint.url,
            style = BaimiaoType.labelSmall,
            color = colors.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val note = endpoint.note?.takeIf { it.isNotBlank() }
        if (note != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = note,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
        }
    }
}

@Composable
private fun ProbeStatus(state: EndpointProbeState) {
    val colors = BaimiaoTheme.colors
    Box(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.CenterEnd,
    ) {
        when (state) {
            EndpointProbeState.Idle -> {
                Text(
                    text = SourceSpeedTestStrings.idle,
                    style = BaimiaoType.labelMedium,
                    color = colors.inkFaint,
                )
            }
            EndpointProbeState.Testing -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = colors.indigo,
                        strokeWidth = 1.5.dp,
                    )
                    Text(
                        text = SourceSpeedTestStrings.testing,
                        style = BaimiaoType.labelMedium,
                        color = colors.inkMuted,
                    )
                }
            }
            is EndpointProbeState.Reachable -> {
                Text(
                    text = SourceSpeedTestStrings.reachable(state.latencyMs, state.statusCode),
                    style = BaimiaoType.labelMedium,
                    color = if (state.statusCode in 200..399) colors.success else colors.seal,
                    textAlign = TextAlign.End,
                )
            }
            is EndpointProbeState.Failed -> {
                Text(
                    text = state.reason.ifBlank { SourceSpeedTestStrings.unknownFailure },
                    style = BaimiaoType.labelMedium,
                    color = colors.seal,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}
