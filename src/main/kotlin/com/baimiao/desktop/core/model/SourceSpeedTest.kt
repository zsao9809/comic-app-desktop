package com.baimiao.desktop.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class SourceEndpointKind(val label: String) {
    API("核心 API"),
    BACKUP("备用 / 候选 API"),
    DOMAIN("域名分发"),
    IMAGE("图片 / CDN"),
}

@Serializable
data class SourceEndpointProbe(
    val id: String,
    val name: String,
    val url: String,
    val kind: SourceEndpointKind,
    val headers: Map<String, String> = emptyMap(),
    val note: String? = null,
)

sealed interface EndpointProbeState {
    data object Idle : EndpointProbeState
    data object Testing : EndpointProbeState
    data class Reachable(val latencyMs: Long, val statusCode: Int) : EndpointProbeState
    data class Failed(val reason: String) : EndpointProbeState
}

data class SourceProbeRow(
    val endpoint: SourceEndpointProbe,
    val state: EndpointProbeState = EndpointProbeState.Idle,
)

data class SourceProbeSummary(
    val reached: Int,
    val failed: Int,
    val testing: Int,
    val idle: Int,
)
