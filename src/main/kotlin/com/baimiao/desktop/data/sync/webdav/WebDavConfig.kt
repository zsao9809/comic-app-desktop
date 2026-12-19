package com.baimiao.desktop.data.sync.webdav

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** WebDAV 配置。密码只在本机加密保存，不进入同步包、导出文件或日志。 */
data class WebDavConfig(
    val serverUrl: String,
    val username: String,
    val password: String,
    val remoteDir: String = WebDavPaths.DEFAULT_REMOTE_DIR,
    val fileName: String = WebDavPaths.DEFAULT_FILE_NAME,
) {
    /** Never expose the password through logs, assertion messages or crash dumps. */
    override fun toString(): String =
        "WebDavConfig(serverUrl=$serverUrl, username=$username, password=<redacted>, " +
            "remoteDir=$remoteDir, fileName=$fileName)"
}

/** WebDAV 配置/传输失败，消息为可直接展示的中文说明，不包含密码或 Authorization。 */
class WebDavException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * WebDAV 地址规范化与路径拼接（与手机端同一算法，见 docs/SYNC_PROTOCOL.md §5.2）。
 *
 * - [normalize] 只接受 HTTPS；拒绝 userinfo/query/fragment；保留已有路径前缀并补尾 `/`。
 * - `remoteDir` 去掉首尾 `/`，允许为空（根目录）；逐段拒绝空段、`.`、`..`、`\` 与控制字符。
 * - `fileName` 保持原样（不 trim），拒绝空串、`.`、包含 `..`、`/`、`\` 与控制字符。
 * - 新增路径段统一通过 OkHttp `addPathSegment` 做 UTF-8 百分号编码，不重复编码已有前缀。
 */
object WebDavPaths {
    const val DEFAULT_REMOTE_DIR = "Baimiao"
    const val DEFAULT_FILE_NAME = "baimiao-sync.json"

    private const val HTTPS_PREFIX = "https://"

    fun normalize(config: WebDavConfig): WebDavConfig {
        val normalizedServerUrl = normalizeServerUrl(config.serverUrl)
        val normalizedRemoteDir = normalizeRemoteDir(config.remoteDir)
        validateFileName(config.fileName)
        return config.copy(
            serverUrl = normalizedServerUrl,
            remoteDir = normalizedRemoteDir,
        )
    }

    fun fileUrl(config: WebDavConfig): HttpUrl {
        val normalized = normalize(config)
        val builder = baseUrl(normalized).newBuilder()
        for (segment in remoteDirSegments(normalized.remoteDir)) {
            builder.addPathSegment(segment)
        }
        builder.addPathSegment(normalized.fileName)
        return builder.build()
    }

    fun directoryUrls(config: WebDavConfig): List<HttpUrl> {
        val normalized = normalize(config)
        val segments = remoteDirSegments(normalized.remoteDir)
        if (segments.isEmpty()) return emptyList()
        val builder = baseUrl(normalized).newBuilder()
        val urls = ArrayList<HttpUrl>(segments.size)
        for (segment in segments) {
            builder.addPathSegment(segment)
            urls.add(builder.build())
        }
        return urls
    }

    private fun baseUrl(normalized: WebDavConfig): HttpUrl =
        normalized.serverUrl.toHttpUrlOrNull()
            ?: throw WebDavException("WebDAV 地址格式不正确，请检查地址。")

    private fun normalizeServerUrl(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(HTTPS_PREFIX, ignoreCase = true)) {
            throw WebDavException("WebDAV 地址必须使用 HTTPS（https://）。")
        }
        // Reject any userinfo marker in the authority, including an empty "https://@host/" form.
        val afterScheme = trimmed.substring(HTTPS_PREFIX.length)
        val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#')).let { index ->
            if (index == -1) afterScheme.length else index
        }
        val authority = afterScheme.substring(0, authorityEnd)
        if (authority.isBlank() || authority.startsWith(':') || authority.endsWith(':')) {
            throw WebDavException("WebDAV 地址缺少主机名。")
        }
        if (authority.contains('@')) {
            throw WebDavException("WebDAV 地址不能包含用户名或密码。")
        }
        val parsed = trimmed.toHttpUrlOrNull()
            ?: throw WebDavException("WebDAV 地址格式不正确，请检查地址。")
        if (parsed.scheme != "https") {
            throw WebDavException("WebDAV 地址必须使用 HTTPS（https://）。")
        }
        if (parsed.host.isEmpty()) {
            throw WebDavException("WebDAV 地址缺少主机名。")
        }
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            throw WebDavException("WebDAV 地址不能包含用户名或密码。")
        }
        if (parsed.query != null || parsed.fragment != null) {
            throw WebDavException("WebDAV 地址不能包含查询参数或片段（? 或 #）。")
        }
        val withTrailingSlash = if (parsed.encodedPath.endsWith("/")) {
            parsed
        } else {
            parsed.newBuilder().addPathSegment("").build()
        }
        return withTrailingSlash.toString()
    }

    private fun normalizeRemoteDir(raw: String): String {
        val trimmed = raw.trim('/')
        if (trimmed.isEmpty()) return ""
        for (segment in trimmed.split('/')) {
            if (segment.isEmpty()) {
                throw WebDavException("远程目录不能包含空路径段（//）。")
            }
            if (segment == "." || segment == "..") {
                throw WebDavException("远程目录路径不能包含 . 或 .. 段。")
            }
            if (segment.any { it == '\\' || Character.isISOControl(it) }) {
                throw WebDavException("远程目录不能包含反斜杠或控制字符。")
            }
        }
        return trimmed
    }

    private fun validateFileName(raw: String) {
        if (raw.isEmpty()) {
            throw WebDavException("同步文件名不能为空。")
        }
        if (raw == "." || raw.contains("..")) {
            throw WebDavException("同步文件名不能为 . 或包含 ..。")
        }
        if (raw.contains('/') || raw.contains('\\')) {
            throw WebDavException("同步文件名不能包含斜杠或反斜杠。")
        }
        if (raw.any { Character.isISOControl(it) }) {
            throw WebDavException("同步文件名不能包含控制字符。")
        }
    }

    private fun remoteDirSegments(remoteDir: String): List<String> =
        if (remoteDir.isEmpty()) emptyList() else remoteDir.split('/')
}
