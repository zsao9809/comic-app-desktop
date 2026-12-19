# 白描桌面版 · 隐私说明

白描是一个本地优先的漫画阅读器。没有账号，没有广告，没有统计或崩溃分析 SDK，也不会上传你的书架、阅读历史、搜索记录或阅读进度。

## 数据保存在哪里

所有应用数据都保存在本机用户目录下的 `Baimiao` 文件夹：

- Windows：`%APPDATA%\Baimiao`
- macOS：`~/Library/Application Support/Baimiao`
- Linux：`$XDG_DATA_HOME/Baimiao`（默认 `~/.local/share/Baimiao`）

其中包括：

- `baimiao.db`：书架、阅读历史、章节进度/已读标记、作品与章节缓存、搜索历史；
- `downloads.db` 与 `downloads/`：离线下载任务与页面文件；
- `settings.json`：主题、默认内容源、阅读设置（含屏幕亮度、预加载、常亮等）、下载并发、仅 Wi-Fi/非计费网络下载、章节每页条数、窗口状态、首次引导完成状态、成人预览源确认记录、上次检查更新时间；
- `image-cache/`：图片缓存（上限约 256 MB）；
- `preview-jm-domains.json`（仅预览版且使用 JMComic 时）：图床候选健康度缓存，不包含 Cookie 或账号凭据；
- `backups/`：默认备份目录（也可另存到任意位置）。

卸载应用不会自动删除这个目录里的个人数据；如需彻底清除，请在关闭应用后手动删除该目录。

## 网络请求

只有当你主动使用在线功能时，应用才会向内容源或更新服务发起请求：

- **正式版（Release）仅内置两个官方来源**：
  - **咚漫**（`https://m.dongmanmanhua.cn` 及 `cdn.dongmanmanhua.cn` / `cdn-sns.dongmanmanhua.cn`）：读取公开的榜单、日更、搜索结果、作品详情、章节列表与阅读页图片。不绕过登录、付费或地区限制。
  - **MangaDex**（`https://api.mangadex.org`、`https://uploads.mangadex.org` 及其 @Home 动态图片节点、`https://mangadex.org`）：读取公开的安全分级、中文/繁中作品与章节。不发送 API Key 或 Cookie。
- **预览版（Preview）** 额外包含非官方预览来源（仅供个人调试；正式版不编译、不打包、不注册这些来源及其端点/密钥/图片 fetcher）：
  - **漫画社**（`www.311s.com` 及 `5um.net` 图片 CDN，图片请求带 Referer）；
  - **再漫画**（`v4api.zaimanhua.com`、`www.zaimanhua.com`、`images.zaimanhua.com`、`i.zaimanhua.com`）；
  - **拷贝漫画**（`api.copy4000.com`、`www.copy4000.com` 及接口返回的封面/章节图床）；
  - **JMComic**（非官方移动端接口，成人内容，首次选择需确认已年满 18 岁或所在地法定成年年龄；不提供离线下载；仅预览版存在）；
  - **演示书库**（完全原创的离线虚构示例，将 12 张内置 WebP 资源读取到界面，不发起网络请求）。
  预览版包含非官方公开页面/API，相关站点域名、接口与内容可能随时变化；预览版还新增“仅 Wi-Fi/非计费网络下载”（通过 Windows 网络计费状态判断，不会上传网络信息）。
- **检查更新**（手动触发）：向 `https://api.github.com/repos/zsao9809/comic-app-desktop/releases/latest` 发送不带 token 的 GET 请求（带 User-Agent），只读取版本标签与发布页链接；不会自动下载或执行远程文件。打开发布页/来源官网时只调用系统默认浏览器。
- 封面与章节图片会请求对应来源的图片 CDN，并在本机保留最多约 256 MB 的临时图片缓存（设置里可随时清除）。
- 本地演示源不发起任何网络请求。

搜索关键词只会发送给当前选择的内容源；应用不接入任何第三方统计、广告或崩溃上报服务，也没有需要关闭的遥测开关。在线预览图床请求可能携带来源所需的 `Referer` / `Accept-Language` / 通用 User-Agent 或预览源公开 API 要求的客户端版本头。

## 预览版与成人内容

预览版是独立的安装包身份（`BaimiaoPreview`），与正式版使用不同的安装目录与升级标识，不会覆盖正式版。预览版中的非官方聚合源、JMComic 与演示书库：

- 仅在显式启用预览源码集的构建中存在；正式版构建在编译期排除这些源码、资源与服务文件，并在 CI 中扫描产物断言不包含预览类名、端点、`jmimg://` 或图片 fetcher；
- 不属于正式版内容，不托管任何漫画，不提供绕过登录/付费/地区限制的能力；
- 仅限个人学习与调试，公开发布或商用前应移除；
- JMComic 为成人内容源，不会成为首次启动默认源，选择前必须显式确认；应用不提供实名、年龄核验或家长控制，请勿向未成年人提供。

## 备份

你可以手动导出或导入本地 JSON 备份。备份包含设置、书架、历史、章节进度/已读标记、作品/章节缓存与搜索历史；**不包含离线图片文件与下载任务**。导入不会删除本机 `downloads.db` 或已有离线文件，但会覆盖当前阅读数据与设置；导入失败不会改动现有数据。备份文件由你自行保管，导出前请确认保存位置可信；应用不会自动上传备份到任何服务器。

## 托盘与后台下载

当有排队或进行中的下载时，关闭主窗口会将应用最小化到系统托盘继续下载，并在后台任务完成/失败时通过系统托盘通知提示；托盘的“退出白描”会暂停并保存下载状态、刷新阅读进度后退出，下次启动自动恢复未完成任务。没有托盘环境或没有活动下载时，关闭窗口即安全退出。

## 内容与版权

白描不托管、存储或分发漫画内容。在线内容来自各内容源的公开接口或页面；离线下载仅用于你在本机阅读。请遵守所在地区法律与内容源条款，支持正版。正式版只读取咚漫官网公开免费章节与 MangaDex 公共 API 的安全分级中文/繁中内容。

## 开源组件与许可

- Kotlin / kotlinx.coroutines / kotlinx.serialization — Apache-2.0
- Compose Multiplatform — Apache-2.0
- OkHttp / Okio — Apache-2.0
- Coil — Apache-2.0
- Jsoup — MIT
- SQLite JDBC (Xerial) — Apache-2.0
- JNA / JNA Platform — Apache-2.0 / LGPL-2.1（双许可，本项目按 Apache-2.0 使用）
- Baimiao Serif（基于 Noto Serif SC 子集）— SIL OFL 1.1，许可证全文随应用与仓库提供

完整第三方声明见应用内“隐私与许可”页与 `THIRD_PARTY_NOTICES.md`。CI 还会生成 SPDX SBOM 并随 Release 资产发布。
