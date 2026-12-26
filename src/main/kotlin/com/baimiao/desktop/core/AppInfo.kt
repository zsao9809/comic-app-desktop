package com.baimiao.desktop.core

import java.util.Properties

enum class AppEdition(val wire: String, val label: String) {
    RELEASE("release", "正式版"),
    PREVIEW("preview", "预览版");

    val isPreview: Boolean get() = this == PREVIEW

    companion object {
        fun fromWire(value: String?): AppEdition =
            entries.firstOrNull { it.wire == value?.trim()?.lowercase() } ?: RELEASE
    }
}

object AppInfo {
    private val props: Properties by lazy {
        runCatching {
            Properties().apply {
                AppInfo::class.java.getResourceAsStream("/app.properties")?.use { load(it) }
            }
        }.getOrDefault(Properties())
    }

    /** Base numeric version without a channel suffix, e.g. `0.5.0`. */
    val baseVersion: String by lazy { props.getProperty("version")?.trim().orEmpty().ifBlank { "0.5.0" } }

    /** Full version shown in UI/backups, e.g. `0.5.0` or `0.5.0-preview`. */
    val version: String by lazy {
        props.getProperty("displayVersion")?.trim().orEmpty().ifBlank { baseVersion }
    }

    val edition: AppEdition by lazy { AppEdition.fromWire(props.getProperty("edition")) }
    val isPreview: Boolean get() = edition.isPreview

    const val appName: String = "白描"
    const val appId: String = "com.baimiao.desktop"
    const val repositoryUrl: String = "https://github.com/zsao9809/comic-app-desktop"
    const val privacySummary: String =
        "白描不设账号、不接入广告或统计 SDK；数据默认只保存在本机 %APPDATA%\\Baimiao（其他系统为对应用户数据目录）。" +
            "只有你在设置中自行配置 WebDAV 并手动执行同步/上传时，书架、浏览历史与阅读进度才会发送到该服务器；搜索记录、设置、离线下载与缓存不会上传。"
}
