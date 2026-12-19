# 白描桌面版 · 架构说明

> 本文描述 `/home/admin/app/baimiao-desktop` 的实际结构。Android 项目 `/home/admin/app/baimiao` 只读参考其模型、解析规则、视觉令牌、阅读器数学与预览源实现；桌面端是独立的 Kotlin/JVM + Compose Multiplatform Desktop 工程，不依赖 Android SDK。

## 1. 技术栈

| 层 | 选型 |
| --- | --- |
| 语言 / 运行时 | Kotlin 2.1.21，JVM 21（GitHub Actions `windows-latest` 上由 Temurin 21 打包） |
| UI | Compose Multiplatform Desktop 1.8.2（Material 3 仅作基础组件，视觉全部走白描纸墨令牌） |
| 异步 | kotlinx.coroutines 1.10.2（Core + Swing） |
| 网络 | OkHttp 4.12.0 + Jsoup 1.18.3 + kotlinx.serialization 1.8.1 |
| 图片 | Coil 3.2.0（Compose + OkHttp fetcher），内存缓存 + 256 MB 磁盘缓存；预览版额外注册 `jmimg://` 与 `demoimg://` fetcher |
| 持久化 | SQLite JDBC 3.49.1.0，`PRAGMA user_version` 显式版本；JSON 设置原子写入 |
| 原生集成 | JNA 5.17.0（`kernel32!SetThreadExecutionState` 防休眠）+ JNA Platform（COM `INetworkCostManager` 读取 Windows 计费网络状态） |
| 打包 | Compose Desktop `nativeDistributions`（jpackage MSI / EXE + 便携 zip），仅在 GitHub Actions 构建；正式版包名 `Baimiao`、预览版 `BaimiaoPreview` |
| 测试 | JUnit 4 + kotlinx-coroutines-test + MockWebServer + Compose Desktop UI Test JUnit4（offscreen） |
| 供应链 | CI 尽力生成 SPDX SBOM（Syft/Anchore action）与 `actions/attest@v4` 来源/SBOM 证明 |

## 2. 目录结构

```
src/main/kotlin/com/baimiao/desktop/
  Main.kt                     应用入口、窗口状态、系统托盘、后台下载通知、关窗策略
  App.kt                      RootTab 侧栏、Overlay 栈、Onboarding 门禁、全局快捷键、备份导入与 Snackbar
  AppContainer.kt             唯一装配点：设置/数据库/来源注册表/预览 SPI/Coil/下载/进度/Catalog/备份/防休眠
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
    backup/                   本地 JSON 备份导出/导入
    download/                 downloads.db CAS 状态机、DownloadManager、DownloadNetworkPolicy + WindowsNetworkCost、DownloadRetryPolicy、ImageSignature、OkHttp 单页下载
    update/                   UpdateChecker（GitHub Releases API 元数据检查）
    CatalogService.kt         来源 + 本地优先缓存 + 已下载页面解析 + 进度桥接
  ui/
    theme/                    纸墨色板、字体层级、阅读器绝对色板
    components/               品牌、按钮、芯片、封面占位、空/错/加载态、确认弹窗、SelectableCopyText、Snackbar
    screens/                  home、onboarding、discover、search、detail、library、history、downloads、profile、settings/*、reader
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

- Release：只编译 `src/main` 与 `src/test`，`app.properties` 展开为 `edition=release`、`displayVersion=0.2.0`，包名 `Baimiao`。
- Preview：额外把 `src/preview/kotlin`、`src/preview/resources` 加入 main 源码集，把 `src/previewTest/kotlin` 加入 test 源码集；`app.properties` 展开为 `edition=preview`、`displayVersion=0.2.0-preview`，包名 `BaimiaoPreview`，使用独立 `upgradeUuid`。

主工程只定义 SPI 契约 `PreviewSourceProvider`（`createSources`、`configureImageLoader`、`imageRequestHeaders`）、`PreviewSourceDependencies` 与 `PreviewSourceProviderLoader`；Loader 在 `AppInfo.isPreview == false` 时直接返回 null，不读取 ServiceLoader。预览源码集提供 `DesktopPreviewSourceProvider` 与 `META-INF/services/...PreviewSourceProvider`。`SourceRegistry` 再以 `AppInfo.isPreview` 做第二层防御，即使误传 provider 到 Release 也不会注册预览源。

CI 产物隔离校验 `scripts/verify-edition-isolation.ps1` 打开 app-image 内应用 JAR：

- Release：断言不含 `com/baimiao/desktop/preview/` 类、预览源类名、`PreviewImageLoader`、ServiceLoader 描述文件，以及 `jmimg://`、`com.JMComic3.app`、`311s.com`、`5um.net`、`v4api.zaimanhua.com`、`api.copy4000.com`、`copy4000.com`、`mangafunb.fun` 等字符串标记；
- Preview：断言 ServiceLoader 描述与预览类确实存在。

### 3.2 来源注册与顺序

`SourceRegistry` 暴露 `official`、`previewSources`、`all`、`selectable`。默认顺序固定为：`dongman`、`mangadex`，预览版追加 `manhuashe`、`zaimanhua`、`copymanga`、`jmcomic`、`demo`。`AppContainer` 将 `sources.all` 注入 `DownloadManager` 与 `CatalogService`（通过 SourceRegistry），让目录、详情、下载认识当前版本可用来源；Release 实际只有两个官方源。

### 3.3 官方来源

1. **咚漫**（`dongman`，默认）：`https://m.dongmanmanhua.cn` 的 `ranking`、`dailySchedule`、`searchResult`（POST Form）、`episodeList`、`viewer`。HTML 用 Jsoup，搜索 JSON 用 kotlinx.serialization。60 秒 TTL 缓存（榜单/最新/详情 LRU 4），带 epoch 防止清缓存期间旧请求回填。`diagnosticEndpoints()` 提供 API/IMAGE 探针元数据。
2. **MangaDex**（`mangadex`）：`https://api.mangadex.org` 的 `/manga`、`/manga/{id}`、`/manga/{id}/feed`、`/at-home/server/{id}`、`/manga/tag`。固定 `contentRating[]=safe`、`availableTranslatedLanguage[]=zh,zh-hk`、`hasAvailableChapters=true`，章节 feed 固定排除外链、空页、未上线与不可用章节。请求限流使用 `System.nanoTime()` 单调时钟与可取消 `delay`（默认 4 次/秒）。

### 3.4 预览源

- **漫画社/再漫画/拷贝漫画**：从 Android 移植解析与请求规则到桌面 `ComicSource` 契约（`supportsTagWithQuery`、多标签、筛选能力驱动 UI）。预览图片域名匹配 `5um.net` 时自动附加站点 Referer；Provider 的 `imageRequestHeaders` 同时供 Coil 与下载器使用。
- **JMComic**：`JmDomainManager` 维护 API/图床候选健康度并原子持久化到 `preview-jm-domains.json`；`JmApi` 处理签名、Cookie、限流与 AES 解密；`JmImageDownloader` 做图床失败转移与条带解码；`jmimg://` URL 由 `JmImageFetcher` 在 Coil 中解码缓存。`isAdultContent=true`，`requiresAgeConfirmation=true`，`supportsDownload=false`，`supportsNetworkReset=true`。`JmcomicSource` 的 `resetNetworkState()` 调用域管理器重置图床健康度。
- **演示书库**：8 部完全原创的虚构作品、92 话、4 页/话、7 个筛选标签；封面/页面使用 `demoimg://`，由 `DemoImageFetcher` 从 classpath `/demo/demo_*.webp` 读取，不发网络请求。

### 3.5 错误与能力

错误统一映射为 `SourceException`：`Network / Timeout / RateLimited / Http / NotFound / Parse / Cancelled / Unknown`。`InterruptedIOException`（含 OkHttp callTimeout）映射为 `Timeout`；HTTP 404/429/5xx 与空 body、坏 JSON 都有明确分类和中文文案。分页 `hasMore / total / nextOffset` 基于实际返回/消费的切片，过滤章节时按已消费的原始 offset 前进。`SourceCapabilities` 描述排序、状态/标签筛选（含带关键词时的可用性）、多选标签、作者/标签搜索、下载支持，驱动发现/搜索/详情 UI。

## 4. 本地数据

Windows 数据根目录：`%APPDATA%\Baimiao`（macOS `~/Library/Application Support/Baimiao`，Linux `$XDG_DATA_HOME/Baimiao` 或 `~/.local/share/Baimiao`）。

| 文件/目录 | 内容 |
| --- | --- |
| `baimiao.db` | `bookshelf`、`reading_history`、`chapter_progress`、`comic_cache`、`search_history`；`PRAGMA user_version` 当前为 1 |
| `downloads.db` | `download_tasks`、`download_pages`；`PRAGMA user_version` 当前为 1 |
| `settings.json` | 主题、默认来源、阅读设置（含亮度/章条数）、下载并发、`wifiOnlyDownloads`、`onboardingComplete`、`confirmedAdultSourceIds`、`lastUpdateCheck`、窗口大小/位置；临时文件 + 原子替换 |
| `downloads/` | 离线页面（`<source>/<comic>/<chapter>/page_XXXX.ext`，扩展名按魔数确定）与临时 `.part` 文件 |
| `image-cache/` | Coil 磁盘缓存（256 MB） |
| `preview-jm-domains.json` | 仅预览版使用 JMComic 时出现的图床健康度缓存（无凭据/Cookie） |
| `backups/` | 应用默认导出的备份目录（也可另存到任意位置） |

### 4.1 语义要点

- 书架与历史分离：移出书架只删除收藏行，保留历史/进度/缓存/下载。
- `completed` 为粘性：到达末页后回看旧页不会清除已读；单章“标记未读”显式重置；`markChaptersRead(comic, chapters, read)` 单事务批量标记未读/已读。
- 历史只在 `updatedAt` 不早于现有记录时更新，防止迟到的旧章节写入覆盖最新章节。
- 搜索历史去重置顶，最多保留 20 条，可单删或清空。
- `getReadingStats(nowMillis)` 返回书架数、已完成章节数、本周章节数与本周活跃天数（本地时区周一 00:00 起算）。
- 进度通过应用级 `ProgressCoordinator` 写入：同章节更新合并（conflation）、单飞 worker、`flush()` 等待全部落盘；切章前、应用退出/关窗前调用，退出不依赖协程 scope 是否已取消。
- 设置 `normalized()` 是持久化与运行时边界：亮度按 Android 约定归一（`<0/NaN` = 跟随系统，`0..1` 自定义）；章节条数 5–20；下载并发 1–4；默认源按版本允许白名单与成人确认状态归一（正式版永远回落到 `dongman`，未确认时 `jmcomic` 不保留为默认源）；非预览版清空成人确认记录。
- 备份为 JSON（schemaVersion 1，含应用版本、导出时间、设置、书架、历史、章节进度、作品/章节缓存与搜索历史）。离线图片文件不进入 JSON 备份；导入不会删除已有下载文件。

## 5. 下载状态机与后台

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

## 6. 阅读器

- **状态与身份**：章节/页面以 `chapterId + pageIndex` 稳定标识定位，不用列表整数下标作为业务身份；条目 key 为 `page:<chapterId>:<pageIndex>` 与 `divider:<chapterId>`。`ReaderSessionController` 管理页面缓存、章节切换、预加载与进度记录。
- **进度条**：`SeekBarMath` 移植 Android 的拖动语义：拖动只更新草稿并实时显示“第 N 页 / 共 M 页”，逐页吸附；松手才提交；pending 预览仅在到达真实页、外部翻页或切章时清理。无声音/震动。
- **缩放与手势**：1–5 倍；`Ctrl+滚轮` 以鼠标位置为焦点缩放；多指捏合以 centroid 为锚点（`pinchZoomTarget` + `calculateZoom/calculatePan/calculateCentroid`，在 Initial pass 消费多指事件）；双击在 1x 与 2.5x 间切换，200ms 动画，可被新手势/滚轮/翻页打断；翻页/切章/seek 直接复位不播动画。
- **纵向**：LazyColumn 连续滚动；接近当前章节末尾时请求下一话页面清单，合并后插入分隔条目，并用同一 Coil `ImageLoader` 主动预取下一话前 2 张远程图片；接近首个已加载章节开头时自动加载并 prepend 上一话（`shouldPreloadPreviousVertical`），失败保留当前内容并可重试/关闭阻断；`trimLoadedSections` 控制窗口。位置上报用 `rememberUpdatedState(entries)` 避免 prepend 后旧索引配新列表误切章。
- **左右翻页**：LTR/RTL；翻页/快捷键/点击左右区域；接近末尾按 `preloadPages`（0–4）预取下一话图片，靠近开头预取上一话清单（`shouldPreloadHorizontalPrevious`）；未缩放时支持触控板横向滚动（180ms 冷却、累计阈值 1.0）与单指/鼠标横向拖拽（>64dp）翻页，方向按 LTR/RTL 镜像。
- **恢复**：保存章节、页索引与纵向滚动偏移；重新进入时按稳定键定位。切章后视图同步完成前不上报位置，避免旧索引写错新章。
- **亮度**：`readerBrightnessDimAlpha` 将 0–1 亮度映射为 `(1 - brightness) * 0.80` 的页面区黑色遮罩，位于内容之上、chrome/抽屉之下，不拦截指针；`-1/NaN` 为跟随系统（无遮罩）。设置抽屉提供“跟随系统”chip 与自绘亮度滑杆（点击/拖动、方向键 5% 步进、Home/End、语义进度）。
- **目录**：章节抽屉带 `BasicTextField` 搜索（匹配 `displayTitle` 与 `number`，忽略大小写），保留当前章高亮与已读标记。
- **控制栏**：约 3.2 秒自动隐藏，拖动进度条/打开目录/设置时保持显示；顶部返回、目录、设置，底部章节切换、进度条、页码。
- **设置**：纵向/左右、LTR/RTL、背景（纸色/夜色/纯黑）、图片适配（宽度/高度/原始）、页间距、常亮、省流、页码、预加载页数 0–4、亮度，即时生效并持久化；设置页与抽屉共用同一份 `ReaderSettings`。常亮仅在窗口可见且开启设置时持有，隐藏到托盘时释放。
- **离线与快捷键**：已下载章节优先读取本地文件；加载中、失败、重试有明确页内状态。`Space/PageDown` 下一页、`PageUp` 上一页、方向键按模式/方向翻页、`Home/End` 首末页、`Esc` 关闭浮层/目录/设置或退出全屏、`F11` 全屏、`[`/`]` 上下话、`+`/`-`/`0` 缩放。

## 7. UI 与主题

- 纸墨设计令牌来自 Android `DESIGN.md`：冷纸 `#F2F1EA/#0F1110`、墨色、靛蓝 `#263A57/#AFC2D8`、朱砂 `#A8342A/#E4765D`、0.6dp 细线、3–5dp 小圆角、无阴影卡片墙。
- 品牌衬线字体 `baimiao_serif.otf` 来自 Android 项目（SIL OFL 1.1，许可证见 `licenses/OFL-BaimiaoSerif.txt`），仅 Normal 字重；界面控件用系统 Sans。
- 首次启动由 `settings.onboardingComplete` 门禁进入 `OnboardingScreen`（两步：欢迎/翻页模式与方向/主题；预览版显示预览声明）；完成后或“先逛逛”跳过才进入主壳。
- 主壳左侧固定 7 个根标签：**首页 / 发现 / 书架 / 历史 / 下载 / 我的 / 设置**；预览版显示“预览版”印记。子页使用 Overlay 栈（详情、阅读器、搜索结果、阅读设置、内容源、测速、关于、隐私与许可），`Esc`/返回逐级弹栈，侧栏根页与 Overlay 不混用状态。
- 明暗主题跟随设置/系统；启动时同步读取设置避免闪白。
- 可访问性与交互：所有按钮/图标有中文可访问名称、2dp 焦点边框；弹层（搜索历史、筛选、确认、目录、设置）有固定头/底部操作区与 `Esc` 层级关闭；`BaimiaoConfirmDialog` 带 `baimiao_confirm_dialog` 测试标记；侧栏项带 `sidebar_tab_<TAB>` 测试标记，便于 Compose UI 测试。
- 确认弹层：清除缓存/搜索/阅读数据、恢复备份、切换成人源、删除下载等破坏性操作都有二次确认；成人源确认记录保存到 `confirmedAdultSourceIds`。
- Snackbar 显式使用 `paperRaised + rule + ink`，不依赖 Material 默认反色。

## 8. 云端构建与发布

本地不执行任何 Gradle 构建；全部校验在 GitHub Actions `.github/workflows/windows.yml`：

1. `windows-latest` + Temurin 21 + Gradle wrapper 8.10.2。
2. Release 源码集：`./gradlew test` → `createReleaseDistributable packageReleaseDistributionForCurrentOS` → `verify-edition-isolation.ps1 -Edition release` → 尽力生成 SPDX SBOM → `package-windows.ps1 -Edition release` 生成 `Baimiao-0.2.0-windows-x64-{portable.zip,msi,exe}`、SBOM 副本与 `SHA256SUMS.txt`。
3. Preview 源码集：`./gradlew clean test -Pbaimiao.edition=preview` → 构建/打包 → `verify-edition-isolation.ps1 -Edition preview` → `package-windows.ps1 -Edition preview` 追加 `Baimiao-0.2.0-preview-windows-x64-{portable.zip,msi,exe}` 并重算 `SHA256SUMS.txt`。
4. 供应链（非 PR，best-effort）：`actions/attest@v4` 生成 provenance 与 SBOM 证明；私有仓库不支持时不影响交付。
5. 推送 `v*` 标签时在同一 Windows job 内用 `gh release create/upload` 发布 `dist/*`（不依赖 Actions artifact）；`v0.1.0` 等旧标签与资产不覆盖。artifact 上传为尽力而为。
6. WiX MSI/EXE 的安装器元数据（description/copyright/menuGroup）保持 ASCII，避免 1252 代码页错误；应用 UI 为中文。ProGuard release 保持禁用，避免 jsoup/JNA 反射告警导致构建失败。
7. 独立工作流 `.github/workflows/live-smoke.yml` 每日/手动以 `BAIMIAO_LIVE_SMOKE=1` 运行 `OfficialSourcesLiveSmokeTest`（普通 CI 中该测试 skip）。

## 9. 已知限制

- 无可信 Authenticode 代码签名证书；SmartScreen 未知发布者提示无法消除，未伪造签名；SBOM/attestation 尽力而为。
- 更新检查只做 GitHub Releases API 提示 + 打开浏览器，不做静默安装；仓库私有/未发布时 404 走可读提示；`lastUpdateCheck` 只记录最近检查时间，不后台自动轮询。
- 预览源为非官方公开页面/API 适配，可能随站点变化；JMComic 为成人内容预览源且不支持离线下载；演示书库为原创离线示例。正式版编译期不包含任何预览代码/端点/密钥。
- 备份只包含数据库与设置，不含离线图片文件与下载任务；导入不改动本机 `downloads.db` 与已有离线文件，换机后需重新下载离线章节。
- 不提供 CBZ/EPUB 本地导入、账号、云同步、评论、OCR/翻译。
- 图片以原始分辨率加载，大图占用内存较多；离线图片下载支持 JPEG/PNG/GIF/WebP/AVIF 魔数识别，但阅读器渲染仍由 Coil/Skiko 决定格式支持。
- 在线来源页面结构/接口可能随官网改版变化；解析器有夹具单测，但无法保证第三方站点永久不变。
- Windows 实机触摸屏多指捏合、真实计费网络切换与托盘通知交互建议人工走查；CI 覆盖纯逻辑、假策略、MockWebServer 与 offscreen UI 测试。
