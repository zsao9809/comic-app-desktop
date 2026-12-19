# 白描桌面版 · 架构说明

> 本文描述 `/home/admin/app/baimiao-desktop` 的实际结构。Android 项目 `/home/admin/app/baimiao` 只读参考其模型、解析规则、视觉令牌与阅读器数学；桌面端是独立的 Kotlin/JVM + Compose Multiplatform Desktop 工程，不依赖 Android SDK。

## 1. 技术栈

| 层 | 选型 |
| --- | --- |
| 语言 / 运行时 | Kotlin 2.1.21，JVM 21（GitHub Actions `windows-latest` 上由 Temurin 21 打包） |
| UI | Compose Multiplatform Desktop 1.8.2（Material 3 仅作基础组件，视觉全部走白描纸墨令牌） |
| 异步 | kotlinx.coroutines 1.10.2（Core + Swing） |
| 网络 | OkHttp 4.12.0 + Jsoup 1.18.3 + kotlinx.serialization 1.8.1 |
| 图片 | Coil 3.2.0（Compose + OkHttp fetcher），内存缓存 + 256 MB 磁盘缓存 |
| 持久化 | SQLite JDBC 3.49.1.0，`PRAGMA user_version` 显式版本；JSON 设置原子写入 |
| 打包 | Compose Desktop `nativeDistributions`（jpackage MSI / EXE + 便携 zip），仅在 GitHub Actions 构建 |
| 测试 | JUnit 4 + kotlinx-coroutines-test + MockWebServer |
| 防休眠 | JNA 调用 Windows `SetThreadExecutionState`，非 Windows 或失败时静默降级 |

## 2. 目录结构

```
src/main/kotlin/com/baimiao/desktop/
  Main.kt                     应用入口、窗口状态、关窗落盘、导入备份快捷键
  App.kt                      AppContainer、CatalogService、导航壳与 Snackbar
  core/
    AppInfo.kt                版本（来自 app.properties）
    AppPaths.kt               %APPDATA%/Baimiao 等数据目录解析
    model/                    Comic/Chapter/分页/筛选/来源异常/章节排序
    reader/                   缩放、进度条、条目/预取、窗口几何纯函数 + ProgressCoordinator
    power/                    KeepAwakeController
  data/
    settings/                 设置模型、默认值、JSON 原子存储
    source/                   官方来源：咚漫（默认）与 MangaDex + HTTP/限流工具
    db/                       SQLite schema、LibraryRepository（书架/历史/进度/搜索历史/缓存）
    backup/                   本地 JSON 备份导出/导入
    download/                 downloads.db、可恢复下载器、状态机、OkHttp 单页下载
  ui/
    theme/                    纸墨色板、字体层级、阅读器绝对色板
    components/               品牌、按钮、芯片、封面占位、空/错/加载态、Snackbar
    screens/                  发现、详情、书架、历史、下载、设置、阅读器
```

## 3. 正式来源边界

`SourceRegistry` 只注册两个来源：

1. **咚漫**（`dongman`，默认）：`https://m.dongmanmanhua.cn` 的 `ranking`、`dailySchedule`、`searchResult`（POST Form）、`episodeList`、`viewer`。HTML 用 Jsoup，搜索 JSON 用 kotlinx.serialization。60 秒 TTL 缓存（榜单/最新/详情 LRU 4），带 epoch 防止清缓存期间旧请求回填。
2. **MangaDex**（`mangadex`）：`https://api.mangadex.org` 的 `/manga`、`/manga/{id}`、`/manga/{id}/feed`、`/at-home/server/{id}`、`/manga/tag`。固定 `contentRating[]=safe`、`availableTranslatedLanguage[]=zh,zh-hk`、`hasAvailableChapters=true`，章节 feed 固定排除外链、空页、未上线与不可用章节。请求限流使用 `System.nanoTime()` 单调时钟与可取消 `delay`（默认 4 次/秒）。

正式构建不包含 JMComic 等实验来源、调试密钥、Cookie 或 `jmimg://` 图片 fetcher。

错误统一映射为 `SourceException`：`Network / Timeout / RateLimited / Http / NotFound / Parse / Cancelled / Unknown`。`InterruptedIOException`（含 OkHttp callTimeout）映射为 `Timeout`；HTTP 404/429/5xx 与空 body、坏 JSON 都有明确分类和中文文案。分页 `hasMore / total / nextOffset` 基于实际返回/消费的切片，过滤章节时按已消费的原始 offset 前进。

## 4. 本地数据

Windows 数据根目录：`%APPDATA%\Baimiao`（macOS `~/Library/Application Support/Baimiao`，Linux `$XDG_DATA_HOME/Baimiao` 或 `~/.local/share/Baimiao`）。

| 文件/目录 | 内容 |
| --- | --- |
| `baimiao.db` | `bookshelf`、`reading_history`、`chapter_progress`、`comic_cache`、`search_history`；`PRAGMA user_version` 当前为 1 |
| `downloads.db` | `download_tasks`、`download_pages`；`PRAGMA user_version` 当前为 1 |
| `settings.json` | 主题、阅读设置、默认来源、下载并发数、窗口大小/位置；临时文件 + 原子替换 |
| `downloads/` | 离线页面（`<source>/<comic>/<chapter>/page_XXXX.ext`）与临时 `.part` 文件 |
| `image-cache/` | Coil 磁盘缓存（256 MB） |
| `backups/` | 应用默认导出的备份目录（也可另存到任意位置） |

### 4.1 语义要点

- 书架与历史分离：移出书架只删除收藏行，保留历史/进度/缓存/下载。
- `completed` 为粘性：到达末页后回看旧页不会清除已读；单章“标记未读”显式重置。
- 历史只在 `updatedAt` 不早于现有记录时更新，防止迟到的旧章节写入覆盖最新章节。
- 搜索历史去重置顶，最多保留 20 条，可单删或清空。
- 进度通过应用级 `ProgressCoordinator` 写入：同章节更新合并（conflation）、单飞 worker、`flush()` 等待全部落盘；切章前、应用退出/关窗前调用，退出不依赖协程 scope 是否已取消。
- 备份为 JSON（schemaVersion 1，含应用版本、导出时间、设置、书架、历史、章节进度、作品/章节缓存与搜索历史）。离线图片文件不进入 JSON 备份；导入不会删除已有下载文件。

## 5. 下载状态机

`QUEUED → DOWNLOADING → COMPLETED`，可暂停为 `PAUSED`、失败为 `FAILED`；恢复/重试回到 `QUEUED`。所有状态迁移使用 SQL CAS（`WHERE state IN (...)`）。

- 启动时把遗留 `DOWNLOADING` 归一为 `QUEUED` 并清理 `.part`，实现重启恢复。
- `pause` 先 CAS 落库再取消协程与 OkHttp Call；worker 捕获取消后不写状态，不会把 `PAUSED` 覆盖回 `DOWNLOADING`。
- 页面写 `.part` 后原子重命名，再在事务中标记 `DONE` 并更新进度；重试/重启跳过已验证页面。
- `settings.downloadConcurrency`（1–4）实时控制并发：调大立即多领任务，调小把多余活动任务安全回队后取消，不留死配置。
- 下载页清单持久化在 `download_pages`；阅读器优先使用已验证本地文件，缺失页回退远程 URL，因此断网时已下载章节仍可读。
- 应用关闭时：保存阅读进度、把活动下载改为 `QUEUED`、取消请求、清理临时文件后再退出。

## 6. 阅读器

- **状态与身份**：章节/页面以 `chapterId + pageIndex` 稳定标识定位，不用列表整数下标作为业务身份；条目 key 为 `page:<chapterId>:<pageIndex>` 与 `divider:<chapterId>`。
- **进度条**：`SeekBarMath` 移植 Android 的拖动语义：拖动只更新草稿并实时显示“第 N 页 / 共 M 页”，逐页吸附；松手才提交；pending 预览仅在到达真实页、外部翻页或切章时清理。无声音/震动。
- **缩放**：1–5 倍；`Ctrl+滚轮` 以鼠标位置为焦点；双击在 1x 与 2.5x 间切换，200ms 动画，可被新手势/滚轮/翻页打断；翻页/切章/seek 直接复位不播动画。刻度阈值 1.01。
- **纵向**：LazyColumn 连续滚动；接近当前章节末尾时请求下一话页面清单，合并后插入分隔条目，并用同一 Coil `ImageLoader` 主动预取下一话前 2 张远程图片（直接取下一话 `pages` 清单，跳过分隔页/本地文件/空 URL）。上一话不预取，同话内不重复预取。
- **左右翻页**：LTR/RTL；翻页/快捷键/点击左右区域；接近末尾按 `preloadPages`（0–4）预取下一话图片。
- **恢复**：保存章节、页索引与纵向滚动偏移；重新进入时按稳定键定位。切章后视图同步完成前不上报位置，避免旧索引写错新章。
- **控制栏**：约 3.2 秒自动隐藏，拖动进度条/打开目录/设置时保持显示；顶部返回、目录、设置，底部章节切换、进度条、页码。
- **设置**：纵向/左右、LTR/RTL、背景（纸色/夜色/纯黑）、图片适配（宽度/高度/原始）、页间距、常亮、省流、页码、预加载页数 0–4，即时生效并持久化。
- **离线**：已下载章节优先读取本地文件；加载中、失败、重试有明确页内状态。
- **快捷键**：`Space/PageDown` 下一页、`PageUp` 上一页、方向键按模式/方向翻页、`Home/End` 首末页、`Esc` 关闭浮层/目录/设置或退出全屏、`F11`（或 `F`）全屏、`[`/`]` 上下话、`+`/`-`/`0` 缩放。

## 7. UI 与主题

- 纸墨设计令牌来自 Android `DESIGN.md`：冷纸 `#F2F1EA/#0F1110`、墨色、靛蓝 `#263A57/#AFC2D8`、朱砂 `#A8342A/#E4765D`、0.6dp 细线、3–5dp 小圆角、无阴影卡片墙。
- 品牌衬线字体 `baimiao_serif.otf` 来自 Android 项目（SIL OFL 1.1，许可证见 `licenses/OFL-BaimiaoSerif.txt`），仅 Normal 字重；界面控件用系统 Sans。
- 左侧导航（发现/书架/历史/下载/设置）用于顶层页；详情/历史/下载/设置/阅读器等子页有显式返回；阅读器全屏沉浸，不显示全局导航。
- 明暗主题跟随设置/系统；深色设置在任何窗口内容创建前同步读取，避免冷启动闪白。
- 所有按钮/图标有中文可访问名称与焦点样式；弹层（搜索历史、筛选、确认、目录、设置）有固定头/底部操作区和 `Esc` 层级关闭。
- Snackbar 显式使用 `paperRaised + rule + ink`，不依赖 Material 默认反色。

## 8. 云端构建与发布

本地不执行任何 Gradle 构建；全部校验在 GitHub Actions `.github/workflows/windows.yml`：

1. `windows-latest` + Temurin 21 + Gradle wrapper 8.10.2。
2. `./gradlew test`：所有单元测试。
3. `./gradlew createReleaseDistributable packageReleaseDistributionForCurrentOS`：jpackage 生成 app-image（便携 zip 来源）、MSI、EXE。
4. `scripts/package-windows.ps1`：生成 `Baimiao-<version>-windows-x64-portable.zip`、`.msi`、`.exe` 与 `SHA256SUMS.txt`（校验和文件名与资产一致）。
5. 推送 `v*` 标签时在同一 Windows job 内直接创建/更新对应 GitHub Release 并上传 `dist/*`（不依赖 Actions artifact）；artifact 上传为尽力而为。旧版本标签与资产不覆盖。
6. WiX MSI/EXE 的安装器元数据（description/copyright）保持 ASCII，避免 1252 代码页错误；应用 UI 为中文。

## 9. 已知限制（MVP）

- 只有官方内容源（咚漫、MangaDex）；不支持自定义源、账号、同步、评论、OCR/翻译。
- 备份只包含数据库与设置，不含离线图片文件与下载任务；导入不改动本机 `downloads.db` 与已有离线文件，换机后需重新下载离线章节。
- 不提供 CBZ/EPUB 本地导入。
- 垂直滚动与鼠标拖拽的缩放/平移交互以鼠标滚轮和双击为主；触屏双指手势未在 Windows 实机验证。
- 在线来源页面结构/接口可能随官网改版变化；解析器有夹具单测，但无法保证第三方站点永久不变。
- 亮度/滤镜、逐作品方向覆盖、e-ink 模式等 P1 功能未在 MVP 实现。
