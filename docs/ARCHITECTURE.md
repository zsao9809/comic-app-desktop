# 白描桌面版 · 架构说明

> 本文描述 `/home/admin/app/baimiao-desktop` 的实际结构。Android 项目 `/home/admin/app/baimiao` 只读参考其模型、解析规则、视觉令牌、阅读器数学与预览源实现；桌面端是独立的 Kotlin/JVM + Compose Multiplatform Desktop 工程，不依赖 Android SDK。

## 1. 技术栈

| 层 | 选型 |
| --- | --- |
| 语言 / 运行时 | Kotlin 2.1.21，JVM 21（GitHub Actions `windows-latest` 上由 Temurin 21 打包） |
| UI | Compose Multiplatform Desktop 1.8.2（Material 3 仅作基础组件，视觉全部走白描纸墨令牌） |
| 异步 | kotlinx.coroutines 1.10.2（Core + Swing） |
| 网络 | OkHttp 4.12.0 + Jsoup 1.18.3 + kotlinx.serialization 1.8.1；WebDAV 使用 OkHttp（HTTPS + Basic Auth、禁用重定向、递归 MKCOL） |
| 图片 | Coil 3.2.0（Compose + OkHttp fetcher），内存缓存 + 256 MB 磁盘缓存；预览版额外注册 `jmimg://` 与 `demoimg://` fetcher |
| 持久化 | SQLite JDBC 3.49.1.0，`PRAGMA user_version` 显式版本；JSON 设置/WebDAV 配置原子写入 |
| 原生集成 | JNA 5.17.0（`kernel32!SetThreadExecutionState` 防休眠）+ JNA Platform（COM `INetworkCostManager` 读取 Windows 计费网络状态；Windows DPAPI `CryptProtectData` / `CryptUnprotectData` 保护 WebDAV 凭据） |
| 打包 | Compose Desktop `nativeDistributions`（jpackage MSI / EXE + 便携 zip），仅在 GitHub Actions 构建；正式版包名 `Baimiao`、预览版 `BaimiaoPreview` |
| 测试 | JUnit 4 + kotlinx-coroutines-test + MockWebServer + okhttp-tls（本地 HTTPS 测试证书）+ Compose Desktop UI Test JUnit4（offscreen） |
| 供应链 | CI 尽力生成 SPDX SBOM（Syft/Anchore action）与 `actions/attest@v4` 来源/SBOM 证明 |

## 2. 目录结构

```
src/main/kotlin/com/baimiao/desktop/
  Main.kt                     应用入口、窗口状态/浮动边界追踪与全屏恢复、屏幕钳制与最小尺寸、系统托盘、后台下载通知、关窗策略
  App.kt                      响应式 RootTab 侧栏（208dp/68dp 图标栏）、Overlay 栈、Onboarding 门禁、全局快捷键（F11/Ctrl+1..7/Ctrl+B/Ctrl+O）、退出全屏按钮、旧版备份导入兼容与 Snackbar
  AppContainer.kt             唯一装配点：设置/数据库/来源注册表/预览 SPI/Coil/下载/进度/Catalog/旧版备份/同步（syncService、webDavConfigStore、syncRecoveryStore、webDavClient）/防休眠
  core/
    AppInfo.kt                版本（baseVersion/displayVersion）与 edition（RELEASE/PREVIEW）
    AppPaths.kt               %APPDATA%/Baimiao 等数据目录解析
    ExternalLinks.kt          系统默认浏览器打开外链
    WindowLifecycle.kt        关窗隐藏到托盘的纯逻辑判定
    model/                    Comic/Chapter/分页/筛选/来源异常/章节排序/来源端点与测速结果
    reader/                   缩放、进度条、条目/前后话预取、窗口几何纯函数 + ProgressCoordinator
    power/                    KeepAwakeController
  data/
    settings/                 设置模型、默认值/归一化、JSON 原子存储
    source/                   官方来源（咚漫默认、MangaDex）、SourceRegistry、PreviewSourceProvider SPI、HTTP/限流工具、SourceSpeedTester
    db/                       SQLite schema、LibraryRepository（书架/历史/进度/批量已读/统计/搜索历史/缓存）
    backup/                   旧版完整备份（BackupEnvelope v1，仅保留有限兼容导入，不参与跨端同步）
    sync/                     SyncModels、SyncPackageCodec、SyncService、SyncRecoveryStore（三表同步包/LWW/导入导出/覆盖恢复）
    sync/webdav/              WebDavConfig（含 WebDavPaths）、WebDavConfigStore、WebDavClient、DpapiSecretCipher（DPAPI；URL 规范化、本地凭据加密、测试连接/GET/PUT/递归 MKCOL）
    download/                 downloads.db CAS 状态机、DownloadManager、DownloadNetworkPolicy + WindowsNetworkCost、DownloadRetryPolicy、ImageSignature、OkHttp 单页下载
    update/                   UpdateChecker（GitHub Releases API 元数据检查）
    CatalogService.kt         来源 + 本地优先缓存 + 已下载页面解析 + 进度桥接
  ui/
    theme/                    纸墨色板、字体层级、阅读器绝对色板
    components/               品牌、按钮、芯片、封面占位、空/错/加载态、确认弹窗、SelectableCopyText、Snackbar
    screens/                  home、onboarding、discover、search、detail、library、history、downloads、sync、profile、settings/*、reader
    screens/sync/             数据同步与备份页（WebDAV 配置/测试连接/三项操作、导出导入合并/覆盖导入/清空本地同步数据）
src/main/resources/icon.png, icon.ico   与 Android 自适应启动图标对齐的桌面图标（512×512 PNG + 16–256 多尺寸 ICO）
src/preview/kotlin/com/baimiao/desktop/preview/
  DesktopPreviewSourceProvider.kt   ServiceLoader 实现：装配 5 个预览源、JM 域/API/图片下载器、Coil fetcher
  sources/                   ManhuasheSource/Parser、ZaimanhuaSource/Parser、CopyMangaSource/Parser、PreviewImageHeaders
  jm/                        JmConstants/Crypto/Json/Http/CookieJar/RateLimiter/Query/StripRules/ImageUrl/DomainManager/Api/Mapper/ImageCodec/ImageDownloader/ImageFetcher/ImageHeaders + JmcomicSource
  image/                     PreviewImageLoader（统一注册 jmimg://、demoimg:// 与网络 fetcher）
  demo/                      DemoSource（8 部原创虚构作品）、DemoAssets、DemoImageFetcher
src/preview/resources/       演示 WebP（12 张）与 META-INF/services/com.baimiao.desktop.data.source.PreviewSourceProvider
```

## 3. 正式版 / 预览版边界

### 3.1 编译期隔离

`build.gradle.kts` 读取 `-Pbaimiao.edition`（默认 `release`，只接受 `release`/`preview`）：

- Release：只编译 `src/main` 与 `src/test`，`app.properties` 展开为 `edition=release`、`displayVersion=0.5.0`，包名 `Baimiao`。
- Preview：额外把 `src/preview/kotlin`、`src/preview/resources` 加入 main 源码集，把 `src/previewTest/kotlin` 加入 test 源码集；`app.properties` 展开为 `edition=preview`、`displayVersion=0.5.0-preview`，包名 `BaimiaoPreview`，使用独立 `upgradeUuid`。

主工程只定义 SPI 契约 `PreviewSourceProvider`（`createSources`、`configureImageLoader`、`imageRequestHeaders`）、`PreviewSourceDependencies` 与 `PreviewSourceProviderLoader`；Loader 在 `AppInfo.isPreview == false` 时直接返回 null，不读取 ServiceLoader。预览源码集提供 `DesktopPreviewSourceProvider` 与 `META-INF/services/...PreviewSourceProvider`。`SourceRegistry` 再以 `AppInfo.isPreview` 做第二层防御，即使误传 provider 到 Release 也不会注册预览源。

CI 产物隔离校验 `scripts/verify-edition-isolation.ps1` 打开 app-image 内应用 JAR：

- Release：断言不含 `com/baimiao/desktop/preview/` 类、预览源类名、`PreviewImageLoader`、ServiceLoader 描述文件，以及 `jmimg://`、`com.JMComic3.app`、`311s.com`、`5um.net`、`v4api.zaimanhua.com`、`v3api.zaimanhua.com`、`api.copy4000.com`、`api.copy202601.com`、`api.copy202602.com`、`api.manga2026.xyz`、`api.mangacopy.com`、`copy4000.com`、`copy202601.com`、`copy202602.com`、`mangacopy.com`、`mangafunb.fun` 等字符串标记；
- Preview：断言 ServiceLoader 描述与预览类确实存在。

### 3.2 来源注册与顺序

`SourceRegistry` 暴露 `official`、`previewSources`、`all`、`selectable`。默认顺序固定为：`dongman`、`mangadex`，预览版追加 `manhuashe`、`zaimanhua`、`copymanga`、`jmcomic`、`demo`。`AppContainer` 将 `sources.all` 注入 `DownloadManager` 与 `CatalogService`（通过 SourceRegistry），让目录、详情、下载认识当前版本可用来源；Release 实际只有两个官方源。

### 3.3 官方来源

1. **咚漫**（`dongman`，默认）：`https://m.dongmanmanhua.cn` 的 `ranking`、`dailySchedule`、`searchResult`（POST Form）、`episodeList`、`viewer`。HTML 用 Jsoup，搜索 JSON 用 kotlinx.serialization。60 秒 TTL 缓存（榜单/最新/详情 LRU 4），带 epoch 防止清缓存期间旧请求回填。结构校验拒绝登录/风控/空模板 200 页面并映射删除页为 `NotFound`；viewer 支持单双引号、JS 转义、协议相对/相对地址与注释；搜索按原始行数推进并按 id 去重，防重复页/畸形行漂移；图片 URL 经共享 `SourceUrl.resolveImage` 规范化并拒绝 `data:`/`blob:`/`javascript:`。
2. **MangaDex**（`mangadex`）：`https://api.mangadex.org` 的 `/manga`、`/manga/{id}`、`/manga/{id}/feed`、`/at-home/server/{id}`、`/manga/tag`。固定 `contentRating[]=safe`、`availableTranslatedLanguage[]=zh,zh-hk`、`hasAvailableChapters=true`，章节 feed 固定排除外链、空页、未上线与不可用章节。请求限流使用 `System.nanoTime()` 单调时钟与可取消 `delay`（默认 4 次/秒）。所有响应校验 `result == "ok"` 并把 200 错误信封按状态映射；缺失 `data` 报 `Parse`；`pages` 在 `data`/`dataSaver` 间双向回退、过滤空文件名并做路径编码；映射器取首个有效 `cover_art`、用 Jsoup 反转义简介并兼容多种时间戳格式。

### 3.4 预览源

- **漫画社/再漫画/拷贝漫画**：从 Android 移植解析与请求规则到桌面 `ComicSource` 契约（`supportsTagWithQuery`、多标签、筛选能力驱动 UI）。预览图片域名匹配 `5um.net` 时自动附加站点 Referer；Provider 的 `imageRequestHeaders` 同时供 Coil 与下载器使用。
- **多线路池（`EndpointPool.kt`）**：`SourceEndpointPool` 按“持久化首选健康线路 → 其余健康线路配置顺序 → 冷却线路（最早到期优先）”尝试；每次尝试 8s（拷贝漫画网页回退 4s）/整次 20s（网页 8s）；`NotFound` 不冷却且不覆盖真实错误优先级；失败指数冷却 60s→10min；`CancellationException` 原样传播，`reset()` 递增代次防止在途请求回写。`FileEndpointPreferenceStore` 将各源键（`endpoint_pool_<sourceId>`）原子写入 `preview-source-endpoints.json`，I/O 失败静默降级，不存凭据。`ComicSource.networkResetLabel` 默认“线路”、JM 覆盖为“图床”，来源管理页据此显示重置文案。
- **各预览聚合源**：漫画社/再漫画/拷贝漫画默认使用主备公开线路（自定义 base URL 注入时收敛为单线路并保留旧测试隔离），把抓取、解析与结构校验放在同一池尝试内，只缓存验证通过的结果。拷贝漫画所有 API/网页请求显式使用桌面 Chrome User-Agent，`pages` 先尝试 API `chapter2`（空页记为解析失败并切换到备用 API），全部 API 失败后才走网页阅读器回退。再漫画关键词搜索改用同源 PC 目录端点（去除 `/app/v1` 后拼 `/api/v1/comic2/search`），解析器容错可空列表、`errno=2→NotFound`、缺失 data→Parse、总数为正后不被后续 0 覆盖，并用 16 槽分段互斥与原始行数推进分页。漫画社解析器优先 `data-src`/`data-original`/`data-lazy-src`/`srcset`、拒绝占位与危险 scheme、保留重复页图；页面缓存保存获胜线路 base URL 以解析相对资源；列表/页面/标签/详情结构校验防止错误页被缓存为空结果。来源诊断列出全部主备探针。
- **JMComic**：`JmDomainManager` 维护 API/图床候选健康度并原子持久化到 `preview-jm-domains.json`；`JmApi` 处理签名、Cookie、限流与 AES 解密；`JmImageDownloader` 做图床失败转移与条带解码；`jmimg://` URL 由 `JmImageFetcher` 在 Coil 中解码缓存。`isAdultContent=true`，`requiresAgeConfirmation=true`，`supportsDownload=false`，`supportsNetworkReset=true`，`networkResetLabel="图床"`。`JmcomicSource` 的 `resetNetworkState()` 调用域管理器重置图床健康度。
- **演示书库**：8 部完全原创的虚构作品、92 话、4 页/话、7 个筛选标签；封面/页面使用 `demoimg://`，由 `DemoImageFetcher` 从 classpath `/demo/demo_*.webp` 读取，不发网络请求。

### 3.5 错误与能力

错误统一映射为 `SourceException`：`Network / Timeout / RateLimited / Http / NotFound / Parse / Cancelled / Unknown`。`InterruptedIOException`（含 OkHttp callTimeout）映射为 `Timeout`；HTTP 404/410→`NotFound`、429→`RateLimited`（`Retry-After` 支持秒数与 RFC1123/HTTP-date，钳制 0–300s）、其余状态映射 `Http`，错误响应先按状态分类再有界读取片段；成功响应体上限 16 MiB，空 body、截断/超限、坏 JSON 映射 `Parse` 并有明确中文文案。分页 `hasMore / total / nextOffset` 基于实际返回/消费的原始行数而非过滤后的条目数，过滤章节时按已消费的原始 offset 前进，并防重复页/空过滤页停滞。`SourceCapabilities` 描述排序、状态/标签筛选（含带关键词时的可用性）、多选标签、作者/标签搜索、下载支持，驱动发现/搜索/详情 UI。

## 4. 本地数据

Windows 数据根目录：`%APPDATA%\Baimiao`（macOS `~/Library/Application Support/Baimiao`，Linux `$XDG_DATA_HOME/Baimiao` 或 `~/.local/share/Baimiao`）。

| 文件/目录 | 内容 |
| --- | --- |
| `baimiao.db` | `bookshelf`、`reading_history`、`chapter_progress`、`comic_cache`、`search_history`；`PRAGMA user_version` 当前为 1 |
| `downloads.db` | `download_tasks`、`download_pages`；`PRAGMA user_version` 当前为 1 |
| `settings.json` | 主题、默认来源、阅读设置（含亮度/章条数）、下载并发、`wifiOnlyDownloads`、`onboardingComplete`、`confirmedAdultSourceIds`、`lastUpdateCheck`、窗口大小/位置；临时文件 + 原子替换 |
| `webdav.json` | WebDAV 地址、用户名、远端目录、文件名与经 Windows DPAPI 加密的密码凭据；不含明文密码，不进入同步包、导出文件或日志 |
| `recovery/` | 覆盖导入前的本地恢复快照 `latest.json` / `previous.json`（同一 `baimiao-sync` v1 格式，仅保留最近两份） |
| `downloads/` | 离线页面（`<source>/<comic>/<chapter>/page_XXXX.ext`，扩展名按魔数确定）与临时 `.part` 文件 |
| `image-cache/` | Coil 磁盘缓存（256 MB） |
| `preview-jm-domains.json` | 仅预览版使用 JMComic 时出现的图床健康度缓存（无凭据/Cookie） |
| `preview-source-endpoints.json` | 仅预览版聚合源（漫画社/再漫画/拷贝漫画）最近成功线路的基础 URL 偏好（无凭据/Cookie） |
| `backups/` | 应用默认文件保存目录（同步包导出与旧版备份也可另存到任意位置） |

### 4.1 语义要点

- 书架与历史分离：移出书架只删除收藏行，保留历史/进度/缓存/下载。
- `completed` 为粘性：到达末页后回看旧页不会清除已读；单章“标记未读”显式重置；`markChaptersRead(comic, chapters, read)` 单事务批量标记未读/已读。
- 历史只在 `updatedAt` 不早于现有记录时更新，防止迟到的旧章节写入覆盖最新章节。
- 搜索历史去重置顶，最多保留 20 条，可单删或清空。
- `getReadingStats(nowMillis)` 返回书架数、已完成章节数、本周章节数与本周活跃天数（本地时区周一 00:00 起算）。
- 进度通过应用级 `ProgressCoordinator` 写入：同章节更新合并（conflation）、单飞 worker、`flush()` 等待全部落盘；切章前、应用退出/关窗前调用，退出不依赖协程 scope 是否已取消。
- 设置 `normalized()` 是持久化与运行时边界：亮度按 Android 约定归一（`<0/NaN` = 跟随系统，`0..1` 自定义）；章节条数 5–20；下载并发 1–4；默认源按版本允许白名单与成人确认状态归一（正式版永远回落到 `dongman`，未确认时 `jmcomic` 不保留为默认源）；非预览版清空成人确认记录。
- 旧版完整备份（`BackupEnvelope` schemaVersion 1）包含应用版本、导出时间、设置、书架、历史、章节进度、作品/章节缓存与搜索历史；离线图片文件不进入 JSON 备份，导入不会删除已有下载文件。该格式仅保留有限兼容导入，不参与跨端同步；新版导出/导入/WebDAV 统一使用 §5 的 `baimiao-sync` 三表同步包。

## 5. 数据同步与备份（`baimiao-sync` v1）

同步协议细节以 [`docs/SYNC_PROTOCOL.md`](SYNC_PROTOCOL.md) 为准；本节说明桌面端实现结构。

### 5.1 同步包与三表范围

- **同步范围**：仅 SQLite 的 `bookshelf`（书架收藏）、`reading_history`（浏览/阅读历史）、`chapter_progress`（每章进度与已读状态）三张表；协议 wire 表名为 `bookshelf`、`history`、`chapterProgress`。搜索历史 `search_history`、`settings.json`、`comic_cache`、下载任务/离线页面、图片缓存、成人预览源确认记录及 WebDAV 配置/凭据均不进入同步包。
- **信封**：`format = "baimiao-sync"`、`formatVersion = 1`、`source = "windows"`、`exportedAt`（Unix 毫秒）、`tables.{bookshelf,history,chapterProgress}` 与仅作展示的 `summary`；未知字段忽略。字段映射、枚举 wire string（`status`、`contentRating`、可选 `comicStatus`）与 Android 端字段差异遵循协议 §3。
- **校验**：`SyncPackageCodec` 在写入任何数据前完成整包校验：类型/必填字段/非负整数时间戳/页码边界/主键非空/合法枚举/数组元素字符串；未知枚举整包拒绝，不静默降级。`tables` 必须为对象，缺失表按空数组处理，存在但不是数组则拒绝；同表重复主键在校验全部结构后按出现顺序后者胜出，写入端按主键 Unicode 升序稳定排序且禁止重复键。原始 UTF-8 JSON 上限 **32 MiB**（导出、上传、文件读取与解析统一按该上限拒绝；需求沟通中的 30/32 MiB 口径以协议 32 MiB 为准），读取解析使用有界读取，超限直接拒绝且不改本地或云端。
- **模型**：`SyncModels` 定义信封、三表记录、`SyncTableCounts`、`SyncModelValidator` 与主键码点比较；`SyncPackageCodec` 负责序列化、严格解析/校验与与本地记录的转换。`LibraryRepository` 增加 `exportSyncTables`（从 `bookshelf`/`reading_history`/`chapter_progress` 读取并按协议映射，桌面端不持久化的 `mangaTitle`/`chapterTitle` 尽力从历史与 `comic_cache` 补齐，缺失写空串）、`mergeSyncTables`（单事务 SQL `ON CONFLICT ... WHERE excluded.updated_at > updated_at` LWW）、`replaceSyncTables`（单事务清空后按原值导入）与 `clearSyncTables`（单事务只清三表）。
- **文件写入**：导出采用同目录临时文件 + 原子替换（不支持原子移动时回退替换）；同步文件默认名 `baimiao-sync-YYYYMMDD-HHmm.json`。

### 5.2 LWW 合并与删除/并发语义

- **LWW**：按主键查找本地记录；不存在则插入；来源 `updatedAt` **严格大于** 本地 `updatedAt` 时整条 `REPLACE` 覆盖；相等、更旧或本地更新则保留本地（平局本地胜）。不做字段级合并或版本向量。合并只在单事务中写三表，失败回滚。
- **删除**：v1 无墓碑或删除集合。本地移除书架、隐藏/清空历史、清空进度或“清空本地同步数据”都是本地物理删除，不产生同步记录；云端仍存在的旧记录会在双向同步/下载合并时被重新导入（“复活”）。“上传云端”会用本地全量三表覆盖云端，云端独有记录被移除（破坏性操作，UI 二次确认）。
- **并发**：v1 不发送 ETag/`If-Match`/`If-None-Match`；多设备同时写入时后写者整份覆盖云端，可能丢失先写方改动。文档与 UI 明确提示此限制。
- **部分失败**：`synchronize` 的本地合并事务提交成功后，若目录创建或 PUT 失败不回滚本地合并结果；错误提示说明“本地已合并，但上传云端失败”，可重试“上传云端”或再次双向同步。下载合并失败、校验失败或文件 404 均不改动本地。

### 5.3 操作语义与恢复快照

`SyncService` 统一编排本地文件操作与 WebDAV 操作：

| 操作 | 语义 |
| --- | --- |
| 双向同步 `synchronize` | GET 云端包（404 视为云端空包并标记首次创建）→ 完整校验 → LWW 合并进本地单事务 → 导出合并后的本地全量包 → 递归 MKCOL → PUT 整份覆盖云端（200/201/204 成功）。 |
| 上传云端 `upload` | 直接导出本地三表全量包 → 递归 MKCOL → PUT 覆盖云端文件；不先 GET/合并，属破坏性操作，执行前二次确认。 |
| 下载合并 `downloadMerge` | GET 云端包（404 报错且不改本地）→ 校验 → LWW 合并进本地；**不回写云端**。 |
| 导出备份 | 从本地三表生成 `baimiao-sync` v1 JSON，经保存对话框写出（临时文件 + 原子替换）；不包含搜索、设置、下载、缓存、WebDAV 配置/密码。 |
| 导入合并 | 读取文件并完整校验 → 单事务 LWW 合并进本地三表；不修改云端；无效/版本过新/解析失败不改本地。 |
| 覆盖导入 | 二次确认后由 `SyncRecoveryStore` 先把当前本地三表写成 `recovery/latest.json`（旧 `latest.json` 轮换为 `previous.json`，保留最近两份；任一步失败立即中止且不改数据），再在单事务中清空三表并按文件内容导入；不影响搜索、设置、下载、缓存、WebDAV 配置、云端与恢复快照。 |
| 清空本地同步数据 | 独立入口与二次确认，仅单事务清空三张同步表；不删除 `comic_cache`、搜索、设置、下载、图片缓存、`webdav.json`、云端文件或 `recovery/` 快照。提示用户之后“上传云端”会以空三表覆盖云端、“双向同步”可能重新导入云端旧记录。 |

`SyncRecoveryStore` 保存的快照与同步包同格式（`baimiao-sync` v1），位于数据目录 `recovery/`，仅本机保存、不上传，仍受用户目录权限保护。旧版 `BackupService`（`BackupEnvelope` schemaVersion 1）保留为完整备份兼容导入入口，不参与跨端同步；UI 文案需与三表同步包区分。

### 5.4 WebDAV 路径规范化与本地凭据

- **`WebDavPaths`**：强制 `https://`，拒绝 `http://`、带 query/fragment/userinfo 的地址；`serverUrl` trim 并在路径末尾补 `/`、保留已有路径前缀；`remoteDir` 去首尾 `/`，允许为空，拒绝空段、`.`、`..`、`\` 与控制字符；`fileName` 非空，拒绝 `.`、包含 `..`、包含 `/` 或 `\` 及控制字符。拼接 URL 时对 `remoteDir` 各段和 `fileName` 按 UTF-8 做路径编码，不重复编码 `serverUrl` 已有前缀。
- **`WebDavConfigStore` / `DpapiSecretCipher`**：把规范化后的 `serverUrl`、用户名、密码密文（`passwordProtected`）、`remoteDir`、`fileName` 以 `version = 1` JSON 原子写入数据目录 `webdav.json`（临时文件 + 原子替换）；保存后后续操作自动复用，重启应用无需重输。密码经 `SecretCipher` 接口加密：Windows 上 `DpapiSecretCipher` 由 JNA Platform 调用 `Crypt32Util.cryptProtectData` / `cryptUnprotectData`（当前用户 DPAPI）并将密文 Base64 存入文件，不写明文；非 Windows 平台拒绝持久化密码并返回可读错误（不做可逆混淆冒充加密），测试可注入替代 `SecretCipher` 实现。界面密码掩码显示；配置与密码不进入同步包、导出文件、云端文件、错误提示或日志。
- **`WebDavClient`**：OkHttp 客户端禁用重定向（`followRedirects(false)`、`followSslRedirects(false)`，不跟随 3xx，避免把 `Authorization` 转发到其他地址）；收到 3xx 返回可读错误并提示修正地址。使用 HTTP Basic Auth（仅通过 HTTPS）、连接 15s / 读取 30s / 写入 60s / 整次调用 120s 超时；统一 `Accept: application/json`，PUT 使用 `Content-Type: application/json; charset=utf-8`。
- **测试连接**：仅对规范化 `serverUrl` 发送 `OPTIONS`（返回 405/501 时回退 `PROPFIND` + `Depth: 0`）；2xx/207 视为成功，401/403 提示认证/权限问题，其他状态提示可读错误；**不保存配置、不创建 `remoteDir`、不上传数据**。
- **GET/PUT/MKCOL**：GET 200 有界读取并校验 JSON，404 按操作语义处理（双向视为空、下载合并报错），其他状态失败不改数据；PUT 前先确保目录存在，逐级 `MKCOL`：`201` 成功、`405` 视为已存在、`409` 先递归创建父目录后重试（单级最多重试一次），`401/403` 直接报认证/权限错误；PUT 返回 `200/201/204` 成功，其他状态失败。v1 不使用 WebDAV `DELETE`。

### 5.5 AppContainer 装配与 UI

- `AppContainer` 创建 `webDavConfigStore`、`webDavClient`、`syncRecoveryStore` 与 `syncService`（使用 `library`、`webDavConfigStore`、`webDavClient`、`syncRecoveryStore` 及路径），与既有 `settingsStore`、`library`、`backupService` 一同供界面使用；同步仅由用户操作触发，没有后台协程或定时调度。
- `ui/screens/sync/` 提供“数据同步与备份”页面（从设置中的“数据同步与备份”入口或“我的”中的“数据同步”快捷入口进入）：WebDAV 配置表单（保存配置、“测试连接”使用当前表单输入验证且不保存配置/不建目录、密码掩码输入、已保存配置提示）、三项 WebDAV 操作按钮（双向同步、上传云端、下载合并）与结果/错误提示、文件操作（导出备份、导入合并、覆盖导入、清空本地同步数据）；上传云端、覆盖导入与清空本地同步数据均有二次确认与风险说明，同一时刻只运行一个操作。`SettingsScreen` 提供同步页入口，不再提供旧版完整备份导出/导入按钮；旧版完整备份导入入口（`Ctrl+O`）保留兼容，不参与跨端同步，也不属于 `baimiao-sync` 三表流程。预览版/正式版共用同一同步实现，无预览专属同步数据。

## 6. 下载状态机与后台

`QUEUED → DOWNLOADING → COMPLETED`，可暂停为 `PAUSED`、失败为 `FAILED`；恢复/重试回到 `QUEUED`。所有状态迁移使用 SQL CAS（`WHERE state IN (...)`）。

- 启动时把遗留 `DOWNLOADING` 归一为 `QUEUED` 并清理 `.part`，实现重启恢复。
- `pause` 先 CAS 落库再取消协程与 OkHttp Call；worker 捕获取消后不写状态，不会把 `PAUSED` 覆盖回 `DOWNLOADING`。
- 页面写 `.part` 后校验图片魔数（JPEG/PNG/GIF/WebP/AVIF），按实际格式选扩展名再原子重命名，再在事务中标记 `DONE` 并更新进度；重试/重启跳过已验证页面。非图片数据抛 `FatalDownloadException` 不重试并清理临时文件。
- `settings.downloadConcurrency`（1–4）实时控制并发：调大立即多领任务，调小把多余活动任务安全回队后取消，不留死配置。
- **仅 Wi-Fi / 非计费网络下载**：`DownloadNetworkPolicy` 可用 fake 注入测试。`SystemDownloadNetworkPolicy` 在 Windows 上优先通过 JNA 调用 `INetworkCostManager::GetCost`（`CLSID_NetworkListManager` / `IID_INetworkCostManager`）读取默认连接计费位，仅 `NLM_CONNECTION_COST_UNRESTRICTED` 且无超限/接近上限/漫游/拥塞标志时放行；读取失败回退到 `NetworkInterface` 枚举（忽略 loopback/点对点/明显蜂窝接口），枚举异常保守放行。`wifiOnlyDownloads=true`（默认）且计费时只暂停领取 `QUEUED`，不中断已在 `DOWNLOADING` 的任务；轮询或设置变更解除阻塞后自动调度。
- 磁盘空间预检：入队/恢复/重试时 `QUEUED` 任务若可用空间低于 32 MB 直接失败并写入可读文案；worker 取到页面清单后要求 `max(8 MB, 页数 × 512 KB)`，每页下载前再检查；存储类异常归类为不可重试。
- 自动重试：`DownloadRetryPolicy` 默认最多 4 次尝试、初始 5s、2 倍指数退避、上限 60s；可重试 `SourceException.isRetryable`（Network/Timeout/RateLimited/Http 408/5xx）、HTTP 429 与未映射 `IOException`；404、Parse、NotFound、非图片、磁盘/只读/ENOSPC 等不可重试。仅 retry 计数与退避等待可被 pause/delete/shutdown 取消且不写回状态；每页与页面清单各自独立预算。
- 图片请求头：`OkHttpPageDownloader.extraHeaders(url)` 先设置默认 `User-Agent`/`Accept`，再叠加 `AppContainer` 注入的 `previewProvider.imageRequestHeaders(url)`（例如漫画社 5um.net Referer）；同名时以额外头为准。
- 下载页清单持久化在 `download_pages`；阅读器优先使用已验证本地文件，缺失页回退远程 URL，因此断网时已下载章节仍可读。
- 应用关闭/托盘：当有 `QUEUED`/`DOWNLOADING` 任务且系统托盘可用时，关闭主窗口改为保存窗口状态、隐藏窗口并最小化到托盘，`DownloadManager` 继续工作；隐藏期间任务完成/失败用 `TrayIcon.displayMessage` 通知。托盘菜单“退出”或没有托盘/活动任务时执行安全退出：释放防休眠、`flushProgress`、`DownloadManager.shutdown()` 保存并回队活动任务、关闭图片缓存与数据库。

## 7. 阅读器

- **状态与身份**：章节/页面以 `chapterId + pageIndex` 稳定标识定位，不用列表整数下标作为业务身份；条目 key 为 `page:<chapterId>:<pageIndex>` 与 `divider:<chapterId>`。`ReaderSessionController` 管理页面缓存、章节切换、预加载与进度记录。
- **进度条**：`SeekBarMath` 移植 Android 的拖动语义：拖动只更新草稿并实时显示“第 N 页 / 共 M 页”，逐页吸附；松手才提交；pending 预览仅在到达真实页、外部翻页或切章时清理。无声音/震动。
- **缩放与手势**：1–5 倍；`Ctrl+滚轮` 以鼠标位置为焦点缩放；多指捏合以 centroid 为锚点（`pinchZoomTarget` + `calculateZoom/calculatePan/calculateCentroid`，在 Initial pass 消费多指事件）；双击在 1x 与 2.5x 间切换，200ms 动画，可被新手势/滚轮/翻页打断；翻页/切章/seek 直接复位不播动画。
- **纵向**：LazyColumn 连续滚动；接近当前章节末尾时请求下一话页面清单，合并后插入分隔条目，并用同一 Coil `ImageLoader` 主动预取下一话前 2 张远程图片；接近首个已加载章节开头时自动加载并 prepend 上一话（`shouldPreloadPreviousVertical`），失败保留当前内容并可重试/关闭阻断；`trimLoadedSections` 控制窗口。位置上报用 `rememberUpdatedState(entries)` 避免 prepend 后旧索引配新列表误切章。
- **左右翻页**：LTR/RTL；翻页/快捷键/点击左右区域；接近末尾按 `preloadPages`（0–4）预取下一话图片，靠近开头预取上一话清单（`shouldPreloadHorizontalPrevious`）；未缩放时支持触控板横向滚动（180ms 冷却、累计阈值 1.0）与单指/鼠标横向拖拽（>64dp）翻页，方向按 LTR/RTL 镜像。
- **恢复**：保存章节、页索引与纵向滚动偏移；重新进入时按稳定键定位。切章后视图同步完成前不上报位置，避免旧索引写错新章。
- **亮度**：`readerBrightnessDimAlpha` 将 0–1 亮度映射为 `(1 - brightness) * 0.80` 的页面区黑色遮罩，位于内容之上、chrome/抽屉之下，不拦截指针；`-1/NaN` 为跟随系统（无遮罩）。设置抽屉提供“跟随系统”chip 与自绘亮度滑杆（点击/拖动、方向键 5% 步进、Home/End、语义进度）。
- **目录**：章节抽屉带 `BasicTextField` 搜索（匹配 `displayTitle` 与 `number`，忽略大小写），保留当前章高亮与已读标记。
- **控制栏**：约 3.2 秒自动隐藏，拖动进度条/打开目录/设置时保持显示；顶部返回、目录、设置，底部章节切换、进度条、页码。`resolveReaderTap` 在按下时捕获控制栏可见性：隐藏时任何点击只（或同时按分区翻页）重新显示，不会再被同一手势立即翻回隐藏；按 `H` 可切换控制栏；实际鼠标移动在 Initial pass 唤醒并在可见时限频 250ms 重置自动隐藏计时（忽略静止/合成 Move 事件）；顶部/底部栏用无焦点/无语义合并的 `pointerInput` 消费空白区点击，避免穿透翻页；控制栏隐藏时恢复阅读器根焦点，保证键盘快捷键持续有效。
- **设置**：纵向/左右、LTR/RTL、背景（纸色/夜色/纯黑）、图片适配（宽度/高度/原始）、页间距、常亮、省流、页码、预加载页数 0–4、亮度，即时生效并持久化；设置页与抽屉共用同一份 `ReaderSettings`。常亮仅在窗口可见且开启设置时持有，隐藏到托盘时释放。
- **离线与快捷键**：已下载章节优先读取本地文件；加载中、失败、重试有明确页内状态。`Space/PageDown` 下一页、`PageUp` 上一页、方向键按模式/方向翻页、`Home/End` 首末页、`Esc` 关闭浮层/目录/设置或退出全屏、`F11` 全屏、`H` 显示/隐藏控制栏、`[`/`]` 上下话、`+`/`-`/`0` 缩放。

## 8. UI 与主题

- 纸墨设计令牌来自 Android `DESIGN.md`：冷纸 `#F2F1EA/#0F1110`、墨色、靛蓝 `#263A57/#AFC2D8`、朱砂 `#A8342A/#E4765D`、0.6dp 细线、3–6dp 小圆角、无阴影卡片墙；桌面端最小字号 12sp，交互控件默认 32–38dp 高并带悬停底色/描边与手形光标。
- 桌面内容布局：首页/发现/书架/搜索结果共用 `ui/screens/common/DesktopLayout.kt` 的 `GridCells.Adaptive(140.dp)`、16dp 列距、24dp 行距与 1480dp 最大内容宽度（默认 1240 窗口约 6 列、860 窄窗 4 列、宽屏 8–9 列）；首页不再使用强制三列网格或横向隐藏内容的 rail。历史/下载使用 1120dp 居中桌面列表与带文字标签的行内操作；设置/我的/关于为宽屏双栏、窄屏单栏；`BaimiaoScrollableLazyGrid`/`BaimiaoScrollableLazyColumn` 为主网格与历史/下载列表加桌面细滚动条（右侧留 12dp 内边距），`ScrollableColumn`、`SettingsSubpage` 与侧栏导航同样带滚动条。设置页不再内嵌重复的完整阅读控件，改为进入独立阅读设置页；同步/隐私/风险确认保留必要说明，移除重复小字提示与常驻提示横幅；同步结果只显示单一内联 live-region 提示，不再与 Snackbar 重叠；更新检查不自动打开浏览器，只在通知/按钮点击后打开发布页；历史行只显示时刻（日期在分组标题）且“上次检查”使用中文相对日期；侧栏使用 `selectable`+`selectableGroup` 暴露选中语义，版本号在展开/图标栏一致。
- 文字栅格：`ui/theme/CrispText.kt` 定义 `FontRasterizationSettings(AntiAlias, Full hinting, subpixelPositioning=false)` 并通过 `ParagraphStyle` 合并到全部 `BaimiaoType` 样式，避免 Compose 1.8.2 Windows 默认亚像素定位导致小字发虚；CrispText 独立文件避免 `BaimiaoType` 与 `ThemeKt` 初始化环。Skiko 在 Windows 可能把 hinting 归一为 Normal；如缩放仍偏软可用 `SKIKO_RENDER_API=OPENGL` 诊断对比 Direct3D。
- 品牌衬线字体 `baimiao_serif.otf` 来自 Android 项目（SIL OFL 1.1，许可证见 `licenses/OFL-BaimiaoSerif.txt`），仅 Normal 字重；界面控件用系统 Sans。
- 应用图标与 Android 自适应启动图标对齐：同一靛蓝底、打开的书与朱砂印章；`src/main/resources/icon.png`（512×512 PNG）与 `icon.ico`（16–256 多尺寸 ICO）由 Android 的 `ic_launcher_foreground` + `launcher_background` 生成，用于窗口图标、关于页/界面品牌标识以及 Windows 安装器与快捷方式（`build.gradle.kts` 的 `iconFile` 读取 `icon.ico`）。
- 首次启动由 `settings.onboardingComplete` 门禁进入 `OnboardingScreen`（两步：欢迎/翻页模式与方向/主题；预览版显示预览声明）；完成后或“先逛逛”跳过才进入主壳。
- 主壳左侧为响应式 7 个根标签：**首页 / 发现 / 书架 / 历史 / 下载 / 我的 / 设置**，扩展宽 208dp（分组标题：浏览 / 书库 / 应用），窄于 1120dp 或用户按 `Ctrl+B`/点击折叠按钮时收为 68dp 图标栏（悬停提示包含名称与 `Ctrl+1..7`，保留可访问名称与 `sidebar_tab_<TAB>` 测试标记）；预览版显示“预览版”印记。侧栏底部保留版本号、全屏按钮（`sidebar_fullscreen`）与折叠按钮（`sidebar_toggle`），移除“本地优先”等小字说明；导航区可滚动，保证小屏仍可操作。子页使用 Overlay 栈（详情、阅读器、搜索结果、阅读设置、内容源、测速、数据同步与备份、关于、隐私与许可），`Esc`/返回逐级弹栈，侧栏根页与 Overlay 不混用状态。
- 窗口（`Main.kt` + `core/reader/WindowGeometry.kt`）：`Window(resizable = true)`；屏幕矩形取扣除任务栏/停靠栏后的工作区，`effectiveMinimumWindowSize` 取 860×560 与所有屏幕最小边长的较小值，保证高 DPI/小屏仍可缩放；浮动窗口边界由 `FloatingBoundsHolder`/`WindowPlacementTracker` 独立记录（通过 `snapshotFlow` 监听尺寸/位置，避免拖动缩放触发整棵界面重组），最大化或全屏时不会写入保存值；启动时 `resolveRestoredWindowGeometry` 按重叠面积/最近屏幕把保存位置钳制到可见工作区（含负坐标多屏、任务栏偏移与显示器移除回退）。全屏退出若先前为最大化，先切到 Floating 待状态稳定后再恢复 Maximized（规避 Compose 1.8.2 `Fullscreen -> Maximized` 直接切换失败）；`F11` 在所有根页面与浮层生效，`Esc` 在根页面且无弹窗时退出全屏，根页面全屏用侧栏“退出全屏”按钮，非阅读器浮层全屏时右下角显示 `window_exit_fullscreen` 退出胶囊（不遮挡顶部操作栏），旧版备份导入遮罩消费指针点击。
- 明暗主题跟随设置/系统；启动时同步读取设置避免闪白。
- 可访问性与交互：所有按钮/图标有中文可访问名称、2dp 焦点边框；弹层（搜索历史、筛选、确认、目录、设置）有固定头/底部操作区与 `Esc` 层级关闭；`BaimiaoConfirmDialog` 带 `baimiao_confirm_dialog` 测试标记；侧栏项带 `sidebar_tab_<TAB>` 测试标记，便于 Compose UI 测试。
- 确认弹层：清除缓存/搜索/阅读数据、覆盖导入、（同步页）上传云端、清空本地同步数据、恢复旧版备份、切换成人源、删除下载等破坏性操作都有二次确认；成人源确认记录保存到 `confirmedAdultSourceIds`。
- Snackbar 显式使用 `paperRaised + rule + ink`，不依赖 Material 默认反色。

## 9. 云端构建与发布

本地不执行任何 Gradle 构建；全部校验在 GitHub Actions `.github/workflows/windows.yml`：

1. `windows-latest` + Temurin 21 + Gradle wrapper 8.10.2。
2. Release 源码集：`./gradlew test` → `createReleaseDistributable packageReleaseDistributionForCurrentOS` → `verify-edition-isolation.ps1 -Edition release` → 尽力生成 SPDX SBOM → `package-windows.ps1 -Edition release` 生成 `Baimiao-0.5.0-windows-x64-{portable.zip,msi,exe}`、SBOM 副本与 `SHA256SUMS.txt`。
3. Preview 源码集：`./gradlew clean test -Pbaimiao.edition=preview` → 构建/打包 → `verify-edition-isolation.ps1 -Edition preview` → `package-windows.ps1 -Edition preview` 追加 `Baimiao-0.5.0-preview-windows-x64-{portable.zip,msi,exe}` 并重算 `SHA256SUMS.txt`。
4. 供应链（非 PR，best-effort）：`actions/attest@v4` 生成 provenance 与 SBOM 证明；私有仓库不支持时不影响交付。
5. 发布通过手动 `workflow_dispatch`（`release_tag` 输入或标签 ref）执行，在同一 Windows job 内用 `gh release create/upload` 发布 `dist/*`（不依赖 Actions artifact）；`push.tags` 已移除，避免与 `main` 同提交双跑。`v0.1.0` 等旧标签与资产不覆盖。不写 `dist/*` artifact，仅失败时上传测试报告（保留 1 天）；非 PR job 结束前按 Gradle 缓存前缀仅保留最近 2 份旧缓存，防止 repo cache 持续膨胀。
6. WiX MSI/EXE 的安装器元数据（description/copyright/menuGroup）保持 ASCII，避免 1252 代码页错误；应用 UI 为中文。ProGuard release 保持禁用，避免 jsoup/JNA 反射告警导致构建失败。
7. 独立工作流 `.github/workflows/live-smoke.yml` 仅手动触发，以 `BAIMIAO_LIVE_SMOKE=1` 运行 `OfficialSourcesLiveSmokeTest`（普通 CI 中该测试 skip；`cache-read-only: true` 不新增缓存）。

## 10. 已知限制

- 无可信 Authenticode 代码签名证书；SmartScreen 未知发布者提示无法消除，未伪造签名；SBOM/attestation 尽力而为。
- 更新检查只做 GitHub Releases API 提示 + 打开浏览器，不做静默安装；仓库私有/未发布时 404 走可读提示；`lastUpdateCheck` 只记录最近检查时间，不后台自动轮询。
- 预览源为非官方公开页面/API 适配，可能随站点变化；JMComic 为成人内容预览源且不支持离线下载；演示书库为原创离线示例。正式版编译期不包含任何预览代码/端点/密钥。
- 数据同步仅覆盖书架、历史、章节进度三表，不含搜索记录、设置、`comic_cache`、下载、图片缓存、成人确认或 WebDAV 配置；旧版完整备份（`BackupEnvelope` schemaVersion 1）只保留有限兼容导入，不参与跨端同步，导入旧备份不改动本机 `downloads.db` 与已有离线文件。
- 同步为 v1 手动操作：无后台/定时自动同步、无客户端加密（HTTPS 上的明文 JSON）、无 ETag/`If-Match` 并发保护（多设备同时写入可能后写覆盖先写）、无墓碑/删除传播（本机删除或清空后云端旧记录可能在双向同步/下载合并时复活）；“上传云端”为破坏性全量覆盖，UI 需二次确认。
- WebDAV 密码仅本机 DPAPI 加密保存，不进入同步包/导出文件/云端文件/日志；换 Windows 用户或重装后需重新输入密码。真实 WebDAV 服务的连接与端到端同步需手工验收，自动化测试仅使用本地 MockWebServer/夹具。
- 不提供 CBZ/EPUB 本地导入、账号、后台自动同步、客户端加密同步、评论、OCR/翻译。
- 图片以原始分辨率加载，大图占用内存较多；离线图片下载支持 JPEG/PNG/GIF/WebP/AVIF 魔数识别，但阅读器渲染仍由 Coil/Skiko 决定格式支持。
- 在线来源页面结构/接口可能随官网改版变化；解析器有夹具单测，但无法保证第三方站点永久不变。
- Windows 实机触摸屏多指捏合、真实计费网络切换、托盘通知、WebDAV 真实服务（Nextcloud/坚果云等应用密码）端到端连接与同步建议人工走查；CI 覆盖纯逻辑、假策略、MockWebServer/okhttp-tls 本地 HTTPS 与 offscreen UI 测试，不访问外网。
