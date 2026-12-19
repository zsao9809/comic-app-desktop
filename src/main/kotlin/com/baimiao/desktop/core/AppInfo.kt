package com.baimiao.desktop.core

import java.util.Properties

object AppInfo {
    val version: String by lazy {
        runCatching {
            val props = Properties()
            AppInfo::class.java.getResourceAsStream("/app.properties")?.use { props.load(it) }
            props.getProperty("version")?.trim().orEmpty()
        }.getOrDefault("").ifBlank { "0.1.0" }
    }

    const val appName: String = "白描"
    const val appId: String = "com.baimiao.desktop"
    const val privacySummary: String =
        "白描不设账号、不接入广告或统计 SDK，也不会上传你的书架、阅读进度或搜索记录。" +
            "所有数据只保存在本机 %APPDATA%\\Baimiao（其他系统为对应用户数据目录）。"
}
