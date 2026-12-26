# 测试与验证

本项目不在本地执行 Gradle 构建，全部测试与打包在 GitHub Actions `windows-latest` 上运行（见 `.github/workflows/windows.yml` 与 `.github/workflows/live-smoke.yml`）。

## 双版本测试流

| 阶段 | 命令 | 说明 |
| --- | --- | --- |
| Release | `./gradlew --no-daemon --stacktrace test` | 默认源码集 `src/main` + `src/test`；`test-summary.py --label "Release edition"` 输出摘要 |
| Release 打包与隔离 | `./gradlew createReleaseDistributable packageReleaseDistributionForCurrentOS` → `verify-edition-isolation.ps1 -Edition release` → `package-windows.ps1 -Edition release` | 产出正式版资产并扫描 JAR 断言无预览类/端点/ServiceLoader/`jmimg://` |
| Preview | `./gradlew --no-daemon --stacktrace clean test -Pbaimiao.edition=preview` | 额外编译 `src/preview` 与 `src/previewTest`；`test-summary.py --include-preview --label "Preview edition"` |
| Preview 打包与隔离 | 构建/打包 `-Pbaimiao.edition=preview` → `verify-edition-isolation.ps1 -Edition preview` → `package-windows.ps1 -Edition preview` | 断言预览 provider/类存在，追加预览资产并刷新 `SHA256SUMS.txt` |
| 线上冒烟（可选） | `BAIMIAO_LIVE_SMOKE=1 ./gradlew test --tests "com.baimiao.desktop.live.OfficialSourcesLiveSmokeTest"` | 仅在 `live-smoke.yml` 手动触发；普通 CI 中 `assumeTrue` 跳过 |

CI 还会运行脚本校验 `dist/SHA256SUMS.txt` 与实际文件一致，并尽力执行 `actions/attest@v4`（`continue-on-error`，私有仓库可能不支持）。

## 自动化测试矩阵（Release 源码集，`src/test/kotlin/com/baimiao/desktop/`）

| 范围 | 测试文件 | 覆盖要点 |
| --- | --- | --- |
| 来源解析/行为 | `data/source/DongmanParserTest.kt`、`MangaDexMapperTest.kt`、`DongmanSourceTest.kt`、`MangaDexSourceTest.kt`、`SourceRateLimiterTest.kt` | 咚漫搜索 JSON/榜单/详情/viewer 夹具、分页 offset、缓存 TTL/epoch、错误页校验、viewer 转义/懒加载封面、原始行数分页去重、数字 ID 校验、HTTP 状态先于响应体、有界响应体、`Retry-After` 秒/HTTP-date、截断错误响应仍按状态分类；MangaDex 安全过滤、章节过滤、@Home 省流/双向回退、429/404/408/503、坏 JSON、200 错误信封/缺失 data、封面映射/实体反转义/时间戳兼容；单调时钟限流与取消 |
| 来源注册/诊断/测速 | `data/source/SourceRegistryEditionTest.kt`、`SourceDiagnosticsTest.kt`、`SourceSpeedTesterTest.kt` | Release 只注册两个官方源且忽略 provider；Preview package ServiceLoader、注册全部 5 个预览源、JM 成人/无下载/可重置网络属性、漫画社 CDN Referer；官方与预览诊断端点元数据；测速 200/4xx/5xx/超时/失败映射、不等待慢 body、取消及时 |
| 模型/分页/文本 | `core/model/ChapterOrderingTest.kt`、`core/TextSearchTest.kt`、`core/WindowLifecycleTest.kt` | 章节去重/排序、分页 offset；选区文本与搜索高亮纯逻辑；有活动下载且托盘可用且非退出时才隐藏到托盘 |
| 设置 | `data/settings/SettingsTest.kt` | 默认值（亮度 -1、章节 7、Wi-Fi-only true、引导未完成）；亮度归一；条数/并发边界；默认源白名单按版本与成人确认；设置字段持久化与旧 JSON 兼容；损坏 JSON 回落 |
| 数据库/仓库/服务 | `data/db/AppDatabaseTest.kt`、`LibraryRepositoryTest.kt`、`ReadingStatsTest.kt`、`data/backup/BackupServiceTest.kt` | schema 版本与重开、事务回滚、书架/历史/进度完成粘性/单章与批量已读；阅读统计本周一边界/活跃天数/本地时区；旧版完整备份兼容往返与损坏数据不破坏原数据 |
| 同步包与本地操作 | `data/sync/SyncPackageCodecTest.kt`、`SyncRecoveryStoreTest.kt`、`SyncServiceTest.kt`、`data/db/SyncRepositoryTest.kt` | `baimiao-sync` v1 编解码往返、字段类型/枚举/时间戳/页码/主键/重复主键/排序/未知字段/32 MiB 上限校验；三表导出映射与 wire 枚举、进度标题回退空串、LWW（严格更新覆盖、平局本地胜、整条覆盖、删除不传播）；导出/导入合并与失败不改本地；覆盖导入 `recovery/latest.json` 写入与 `previous.json` 轮换及失败中止；清空本地同步数据仅清三表（保留搜索/缓存/下载）；`SyncService` 配置读写、双向同步（404 创建、GET→合并→PUT、无效云端不改本地不上传、PUT 失败保留本地合并结果并提示、取消透传）、上传云端覆盖、下载合并只读不回写、404 不改本地、错误包装不泄露密码 |
| WebDAV 客户端与配置 | `data/sync/webdav/WebDavPathsTest.kt`、`WebDavConfigStoreTest.kt`、`WebDavClientTest.kt` | `serverUrl`/`remoteDir`/`fileName` 规范化与非法值拒绝、非 HTTPS 硬拒绝、路径编码不重复编码；`webdav.json` 原子读写、缺省值、损坏/无效文件返回空、密文不含明文密码（测试注入 `SecretCipher`；Windows 上验证默认 DPAPI 往返，非 Windows 断言拒绝保存且不落盘明文）；本地 HTTPS MockWebServer（okhttp-tls 测试证书）覆盖测试连接 `OPTIONS`/405·501 回退 `PROPFIND Depth: 0` 不建目录、递归 `MKCOL` 201/405/409 与根目录跳过、GET 200/404/其他状态、PUT 200/201/204 与其他错误、不跟随 3xx 且不向其他主机转发 `Authorization`、Content-Length 与流式大小上限、401/403 可读错误、网络/超时/取消、密码不出现在错误消息 |
| 更新检查 | `data/update/UpdateCheckerTest.kt` | 请求路径/header/UA、版本比较（preview 基础版本、段数值）、404 可读降级、非 2xx 不泄露响应 body、坏 JSON/缺字段、取消及时 |
| 下载 | `data/download/DownloadStoreTest.kt`、`DownloadManagerTest.kt`、`DownloadManagerFakeDownloaderTest.kt`、`DownloadNetworkPolicyTest.kt`、`DownloadSpaceTest.kt`、`DownloadRetryTest.kt`、`DownloadHeadersTest.kt`、`ImageSignatureTest.kt`、`WindowsNetworkCostTest.kt`、`core/power/KeepAwakeControllerTest.kt` | SQL CAS 状态机与 QUEUED→FAILED；暂停/取消不写回；并发实时生效；启动恢复/.part 清理；计量网络阻塞排队、设置关闭立即放行、活动任务不被打断；32 MB 入队与按页数/每页空间预检、磁盘异常不重试；魔数识别与扩展名、非图片拒绝且清理；指数退避与可重试/不可重试分类；每页独立预算与退避中取消；额外图片请求头叠加与覆盖；Windows 计费位判定；防休眠幂等与降级 |
| 阅读器逻辑 | `core/reader/ZoomMathTest.kt`、`SeekBarMathTest.kt`、`ReaderEntriesTest.kt`、`ProgressCoordinatorTest.kt`、`WindowGeometryTest.kt`、`ui/screens/reader/ReaderInteractionMathTest.kt` | 缩放焦点/边界/双击 200ms；进度条预览/吸附/pending/代次令牌；跨话条目/裁剪窗口/下一话预取/上一话纵向预加载与横向边界；亮度遮罩曲线与滑杆标签；滑动/滚动翻页 LTR/RTL 镜像；捏合锚点/平移/边界；目录过滤；进度合并/单飞/flush/错误回调；窗口坐标钳制、多屏/负坐标/工作区选择、恢复几何、动态最小尺寸、浮动边界与全屏→最大化状态机；控制栏隐藏时点击/分区翻页/连续点击显隐、鼠标移动限频与合成事件过滤 |
| UI/格式化 | `ui/UiSmokeTest.kt`、`core/FormattersTest.kt` | Compose Desktop offscreen `runComposeUiTest`：芯片选择语义、禁用按钮不触发、确认弹窗确认/取消/面板点击不穿透/Esc 关闭、连续点击计数、最小字号可读性、图标/文字按钮启用与点击、`ScrollableColumn`/滚动条包裹的 Lazy 列表与网格渲染、空态按钮点击；中文相对日期格式（今天/昨天/日期）与时间戳边界 |
| 线上冒烟 | `live/OfficialSourcesLiveSmokeTest.kt` | 默认跳过；`BAIMIAO_LIVE_SMOKE=1` 时访问真实咚漫/MangaDex，取榜单/最新/章节/首图并校验图片可访问 |

## 预览源码集测试（`src/previewTest/kotlin/com/baimiao/desktop/preview/`，仅 `-Pbaimiao.edition=preview` 编译）

| 范围 | 测试文件 | 覆盖要点 |
| --- | --- | --- |
| 预览源解析 | `sources/ManhuasheParserTest.kt`、`ZaimanhuaParserTest.kt`、`CopyMangaParserTest.kt` | 页面/API 夹具解析、URL 归一化、章节/图片列表边界 |
| 预览源行为 | `sources/ManhuasheSourceTest.kt`、`ZaimanhuaSourceTest.kt`、`CopyMangaSourceTest.kt`、`EndpointPoolTest.kt` | MockWebServer 请求/搜索/标签/章节/页、分页与设备头、来源能力与主备诊断探针、Referer/Accept-Language/UA/错误映射、缓存与在途不写回、5um.net Referer 注入；多线路池顺序/冷却/指数退避/NotFound 不冷却/真实错误优先/单次与总超时/外部取消/代次 reset/JSON 偏好持久化；CopyManga 全请求桌面 UA、API 优先与备用/网页回退、空页失败切换、分页防停滞；再漫画 PC 搜索端点、errno/缺失 data、rawCount 防漂移、总数保留、16 槽互斥与 canRead 过滤；漫画社懒加载图片/保留重复页、验证缓存获胜线路与无内容错误页不缓存 |
| 演示书库 | `demo/DemoSourceTest.kt` | 离线原创虚构数据、分页/筛选/章节/页面、无网络与 `demoimg://` 资源、12 张 WebP 存在 |
| JM 核心 | `jm/JmCoreCryptoTest.kt`、`JmCoreQueryTest.kt`、`JmCoreImageUrlTest.kt`、`JmCoreMapperTest.kt`、`JmCoreStripRulesTest.kt`、`JmCoreRateLimiterTest.kt`、`JmCoreDomainManagerTest.kt`、`JmCoreApiTest.kt`、`JmCoreSourceTest.kt` | 请求签名/AES 加解密、查询参数、条带规则、图片 URL/域名候选、映射、限流与超时、域名健康度持久化/排序/冷却/发现、API 错误与 cookie 隔离、来源能力/无下载/重置网络 |
| JM 图片 | `jm/PreviewJmImageCodecTest.kt`、`PreviewJmImageDownloaderTest.kt`、`PreviewJmImageFetcherTest.kt`、`image/PreviewImageLoaderTest.kt` | 条带重排解码（真实小图夹具）、失败转移/Cookie 与请求头隔离、Coil fetcher 工厂注册顺序与 `jmimg://`/`demoimg://`/http 路由 |

## 结果同步

`scripts/test-summary.py` 在每次 CI 中：

1. 统计对应源码集（Release 只 `src/test`；Preview 加 `src/previewTest`）声明的 `@Test` 数量、测试类数与分区；
2. 解析 JUnit XML（`build/test-results/test/TEST-*.xml`）得到实际执行数、失败、错误、跳过数；
3. 写入 GitHub Actions Step Summary 与 `ci-artifacts/test-summary-{release,preview}.md`；仅当 job 失败时上传测试报告 artifact（保留 1 天），不上传 `dist/*` 安装包 artifact。

因此不要手写“最新测试数量”到文档中；以最近一次 [Actions](https://github.com/zsao9809/comic-app-desktop/actions) 的 `Test summary` 为准。

同步相关测试（`data/sync/`、`data/sync/webdav/`）全部使用临时目录、本地 MockWebServer 与 okhttp-tls 本地测试证书（或注入假实现），**不需要外网或真实 WebDAV 账号**；测试是否通过以 Actions 最近一次运行结果为准，文档不预写未执行的通过结论。真实 WebDAV 服务验收取下方手工清单。

## 云端验收清单

每次推送 `main` 或发布标签时，CI 必须通过：

- Release 与 Preview 两套 `test` 全部通过，测试摘要无失败/错误；
- 两套发行构建生成 app-image、MSI、EXE，`package-windows.ps1` 产出 6 个版本化资产 + SBOM + 一致的 `SHA256SUMS.txt`；
- `verify-edition-isolation.ps1 -Edition release` 无违规且无预览类/服务文件；`-Edition preview` 确认预览 provider 与类存在；
- 发布通过手动 `workflow_dispatch`（`release_tag=vX.Y.Z` 或标签 ref）执行一次，不再因 `main` 与 `v*` 同提交双跑而消耗双倍 Windows 分钟；Release 包含正式版与预览版的 `{msi,exe,portable.zip}`、`Baimiao-windows-x64-sbom.spdx.json` 与 `SHA256SUMS.txt`，GitHub 资产摘要与 `SHA256SUMS.txt` 一致；
- 旧版本标签（如 `v0.1.0`）及资产保持不变；
- 每次非 PR Windows job 结束后清理旧 Actions caches（每个 Gradle 缓存前缀保留最近 2 份）；失败测试报告 artifact 保留 1 天；`live-smoke.yml` 仅手动触发。

## Actions 存储与配额维护

- 账号级私有仓库共享配额为 500 MB（Actions artifacts + Packages）；Release 资产不计入该 artifact 上传配额。不要在 CI 中把 `dist/*` 安装包上传为 artifact；正式交付走 Release。成功构建不产生 artifact，失败测试报告保留 1 天。
- 仓库 Actions cache 上限 10 GB；`windows.yml` 每次非 PR job 结束前按 Gradle 缓存族（`gradle-dependencies`、`gradle-transforms`、`gradle-wrapper-zips`、`gradle-home` 等）各保留最近 2 份。需要全量清理时使用有 `actions:write` 权限的令牌：`gh cache delete --all -R zsao9809/comic-app-desktop`（或网页 Settings → Actions → Caches 逐个删除后复核 `GET /repos/.../actions/cache/usage`）。
- 发布仅通过一次手动 `workflow_dispatch`（`release_tag` 或标签 ref）执行，避免 `main` 与 `v*` 标签同提交双跑；`live-smoke.yml` 仅手动触发。计算配额耗尽时先改工作流/清理存储，不要循环重跑或重复 dispatch。

## 未自动化 / 手工验证建议

- Windows 10/11 实机安装正式版与预览版 MSI/EXE、开始菜单快捷方式、两版本并存/独立升级（`upgradeUuid` 独立）。
- 多显示器不同 DPI 下的窗口位置/大小恢复、任务栏工作区扣除、窄屏（如 1366×768 @150%）缩放与最小窗口 860×560 布局走查；主页面/浮层 `F11` 全屏切换与浮层右下角“退出全屏”、最大化返回路径。
- Windows 100%/125%/150% 缩放下文字清晰度（灰度抗锯齿 + 整数像素定位）对比；若仍偏软用 `SKIKO_RENDER_API=OPENGL` 对比 Direct3D。
- 阅读器控制栏自动隐藏后单击鼠标、移动鼠标、按 `H` 唤出；点击顶部/底部栏空白不穿透翻页；控制栏隐藏后键盘快捷键仍有效。
- 预览版聚合源手动断网/切换主备线路/重置网络状态，确认 `preview-source-endpoints.json` 仅含基础 URL、备用线路相对封面/页面按获胜主机解析、错误/占位页不被缓存为空结果。
- 真实咚漫 / MangaDex / 预览源网络下的首屏、搜索、阅读与下载；`live-smoke.yml` 仅覆盖两个官方源，预览源受第三方站点变化影响不做定时线上断言。
- Windows 真实计费网络切换（Wi-Fi 设为按流量计费 / 蜂窝热点）下仅 Wi-Fi 下载阻塞与恢复；托盘图标、关窗隐藏、后台完成/失败通知、托盘退出。
- 托盘不可用/无头环境安全退出路径。
- 触摸屏多指捏合、触控板横向翻页、Windows 高对比度/NVDA 读屏完整走查；offscreen UI 测试只覆盖基础组件交互与弹窗。
- SMTP/代理环境下的更新检查 404 降级文案与“打开发布页”；Authenticode/SmartScreen 提示为已知外部限制。
- Baimiao Serif 字体在 jpackage 运行时中的渲染效果；JMComic 图片条带重排在真实 CDN 数据上的表现（测试使用夹具）。
- WebDAV 真实服务（Nextcloud / 坚果云等，使用应用专用密码）：在设置中保存规范化 HTTPS 地址与凭据后关闭并重开应用，确认无需重新输入密码；测试连接成功且不在远端创建 `remoteDir`，错误密码/403 显示可读认证/权限提示；双向同步在云端不存在时自动创建多级目录并写入文件、已有文件时合并后回写；上传云端用本地三表覆盖远端并二次确认；下载合并只改本地不回写云端；覆盖导入前生成 `recovery/latest.json` 并轮换旧 `previous.json`（失败时中止且不改数据）；清空本地同步数据只清三表且提示云端复活/覆盖风险；确认密码与 `Authorization` 不出现在同步包、导出文件、云端文件、错误提示或日志中；多设备同时写入时确认 v1 后写覆盖的已知风险提示；超大同步包（超过 32 MiB 上限）被拒绝且不改本地/云端。
- 旧版完整备份导入入口（`Ctrl+O`，`BackupEnvelope` v1）保留兼容，不参与跨端同步；确认设置页不再提供旧版备份导出/导入按钮，新版同步/文件操作统一在“数据同步与备份”页，且与 `baimiao-sync` 三表导入文案区分。
- 应用图标在窗口、关于页/界面品牌标识、安装器与快捷方式中的显示（与 Android 自适应启动图标一致：靛蓝底 + 打开的书 + 朱砂印章）。
