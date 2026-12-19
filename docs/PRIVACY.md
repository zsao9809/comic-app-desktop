# 白描桌面版 · 隐私说明

白描是一个本地优先的漫画阅读器。没有账号，没有广告，没有统计或崩溃分析 SDK，也不会上传你的书架、阅读历史、搜索记录或阅读进度。

## 数据保存在哪里

所有应用数据都保存在本机用户目录下的 `Baimiao` 文件夹：

- Windows：`%APPDATA%\Baimiao`
- macOS：`~/Library/Application Support/Baimiao`
- Linux：`$XDG_DATA_HOME/Baimiao`（默认 `~/.local/share/Baimiao`）

其中包括 SQLite 数据库（`baimiao.db`、`downloads.db`）、设置文件（`settings.json`）、离线下载页面（`downloads/`）和图片缓存（`image-cache/`）。卸载应用不会自动删除这个目录里的个人数据；如需彻底清除，请在关闭应用后手动删除该目录。

## 网络请求

只有当你在应用内浏览、搜索、打开作品详情、在线阅读或下载章节时，才会向对应内容源发起请求：

- **咚漫**（`https://m.dongmanmanhua.cn`）：读取公开的榜单、日更、搜索结果、作品详情、章节列表与阅读页图片。不绕过登录、付费或地区限制。
- **MangaDex**（`https://api.mangadex.org` 及其 @Home 图片节点）：读取公开的安全分级、中文/繁中作品与章节。不发送 API Key 或 Cookie。
- 图片下载/缓存会请求封面与章节图片所在的 CDN。

请求会携带通用 User-Agent（`Baimiao/<版本> (Windows; +仓库地址)`）和 `zh-CN` 语言偏好。应用不接入任何第三方统计、广告或崩溃上报服务，也没有遥测开关需要关闭。

## 备份

你可以手动导出或导入本地 JSON 备份。备份文件由你自行保管，可能包含书架、历史、章节进度、搜索记录与设置；导出前请确认保存位置可信。离线图片文件不在 JSON 备份中。应用不会自动上传备份到任何服务器。

## 内容与版权

白描不托管、存储或分发漫画内容。在线内容来自各内容源的公开接口或页面；离线下载仅用于你在本机阅读。请遵守所在地区法律与内容源条款，支持正版。

## 开源组件

- Kotlin / kotlinx.coroutines / kotlinx.serialization — Apache-2.0
- Compose Multiplatform — Apache-2.0
- OkHttp / Okio — Apache-2.0
- Coil — Apache-2.0
- Jsoup — MIT
- SQLite JDBC (Xerial) — Apache-2.0
- JNA — Apache-2.0 / LGPL-2.1（双许可，本项目按 Apache-2.0 使用）
- Baimiao Serif（基于 Noto Serif SC 子集）— SIL OFL 1.1，许可证见 `licenses/OFL-BaimiaoSerif.txt`

完整第三方声明可参阅各依赖仓库；应用内「设置 → 关于与隐私」提供同一份隐私摘要。
