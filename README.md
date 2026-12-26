# 白描 · Baimiao 桌面版（Windows）

> 故事，从一条线开始。中文优先、本地优先的 Windows 10/11 x64 漫画阅读器。

白描桌面版把发现、追更、离线下载与沉浸阅读收进一本安静的书里：没有账号，没有广告，没有社交信息流，也没有统计或崩溃分析 SDK。桌面版相对手机端只强不弱：手机端的发现/首页/搜索筛选/详情/书架/历史/阅读器/下载/设置能力已对齐，并补充了桌面侧的托盘后台下载、目录与筛选、批量已读、来源测速、更新提示、亮度与捏合缩放等能力。可选的手动 WebDAV 三表同步（书架、历史、章节阅读进度）默认关闭，仅在你自行配置服务器并主动点击操作时运行；不自动同步，也不上传搜索记录、设置、下载、图片缓存或成人确认。

`0.5.0` 提供两个**显式构建、编译期隔离**的版本：

| 版本 | 包名 / 可执行文件 | 内容源 | 安装身份 |
| --- | --- | --- | --- |
| **正式版 Release**（默认） | `Baimiao` / `Baimiao.exe` | 仅官方源：**咚漫（默认）**、**MangaDex** | `upgradeUuid` 独立；不包含任何预览源码、端点、密钥、服务文件或图片 fetcher |
| **预览版 Preview** | `BaimiaoPreview` / `BaimiaoPreview.exe` | 官方源 + 非官方预览源：漫画社、再漫画、拷贝漫画、JMComic（成人，需年龄确认）、原创演示书库 | 独立包名、安装目录与 `upgradeUuid`，不会覆盖正式版 |

本仓库是独立的 Kotlin/JVM + Compose Multiplatform Desktop 项目；Android 版位于只读参考目录 `/home/admin/app/baimiao`，本项目未修改它。

## 当前状态

- 版本：`0.5.0`
- 平台：Windows 10/11 x64（安装包 MSI / EXE，另提供自带运行时的便携 zip）
- 构建方式：**只通过 GitHub Actions 云端构建**（`windows-latest`），本地不执行 Gradle 构建
- 正式版：仅咚漫、MangaDex；预览版：额外包含 5 个预览源
- 预览源隔离：预览源码位于 `src/preview` 与 `src/previewTest`，只有 `-Pbaimiao.edition=preview` 才加入编译与打包；CI 会扫描正式版产物断言不含预览类、ServiceLoader 入口、端点与 `jmimg://` 等标记
- 应用图标：已与 Android 自适应启动图标对齐（同一靛蓝底 + 打开的书 + 朱砂印章），由 Android `ic_launcher_foreground` + `launcher_background` 生成多尺寸 `icon.png` / `icon.ico`（512×512 PNG、16–256 ICO），用于窗口、界面关于页与 Windows 安装器/快捷方式

### 发布验证

- `v0.1.0`、`v0.2.0`、`v0.3.0`、`v0.4.0` 已发布并保留原标签与资产，不被 `0.5.0` 覆盖。
- `0.5.0` 的正式版与预览版共用 `v0.5.0` Release 标签，各自提供便携 zip、MSI 与 EXE；每次推送与手动发布触发的 CI 结果、测试数量与发布资产请以 [Actions](https://github.com/zsao9809/comic-app-desktop/actions) 与 [Releases](https://github.com/zsao9809/comic-app-desktop/releases) 为准。
- CI 不再上传 `dist/*` 安装包为 Actions artifact（单次约 690 MB，会超过账号 500 MB artifact/package 配额）；**正式交付以 GitHub Release 资产为准**。仅失败时上传测试报告 artifact，保留 1 天；测试数量每次 CI 由 `scripts/test-summary.py` 自动写入 Step Summary。Gradle 缓存按前缀每组仅保留最近 2 份。

## 下载与校验

从 [Releases](https://github.com/zsao9809/comic-app-desktop/releases) 下载 `v0.5.0`：

| 文件 | 说明 |
| --- | --- |
| `Baimiao-0.5.0-windows-x64.msi` | 正式版 Windows 安装包（WiX / jpackage） |
| `Baimiao-0.5.0-windows-x64.exe` | 正式版 Windows 可执行安装包（jpackage） |
| `Baimiao-0.5.0-windows-x64-portable.zip` | 正式版便携包，解压后运行顶层 `Baimiao.exe`，无需另装 Java |
| `Baimiao-0.5.0-preview-windows-x64.msi` | 预览版安装包（`BaimiaoPreview`） |
| `Baimiao-0.5.0-preview-windows-x64.exe` | 预览版可执行安装包 |
| `Baimiao-0.5.0-preview-windows-x64-portable.zip` | 预览版便携包，解压后运行顶层 `BaimiaoPreview.exe` |
| `Baimiao-windows-x64-sbom.spdx.json` | 正式版 app-image 的 SPDX SBOM（仅 CI 非 PR 构建尽力生成） |
| `SHA256SUMS.txt` | 与上述全部资产文件名一致的 SHA-256 校验和 |

在 PowerShell 中校验：

```powershell
Get-FileHash .\Baimiao-0.5.0-windows-x64.msi -Algorithm SHA256
Get-FileHash .\Baimiao-0.5.0-preview-windows-x64-portable.zip -Algorithm SHA256
Get-Content .\SHA256SUMS.txt
```

## 功能

| 模块 | 已实现 |
| --- | --- |
| 首次引导 | 两步引导（欢迎 → 翻页方式/方向、界面主题、版本与内容声明）；预览版显示预览源声明；完成后写入设置；可“先逛逛”跳过 |
| 首页 | 紧凑继续阅读 Hero（阅读历史/进度线）、最近上架、书架更新、最近更新与热门统一为随窗口宽度自适应的桌面网格（默认 1240 窗口约 6 列，宽屏 8–9 列）；骨架屏；刷新保留旧内容；目录/本地失败独立降级 |
| 发现 | 来源能力驱动的来源切换（正式版 2 个官方源；预览版追加 5 个预览源，成人源需弹窗确认）；热门 / 最新分页；关键词搜索；按能力启用排序/状态/多标签筛选；搜索历史（最近 20 条、单删/清空）；刷新保留旧结果；加载更多失败按当前 offset 重试 |
| 搜索结果 | 独立结果页与分页/筛选面板；来源能力裁剪无效筛选；作者/标签/选区文本跳转搜索（`SelectableCopyText` 支持选中复制与搜索） |
| 作品详情 | 靛蓝封面页头、封面/标题/作者/简介/状态/标签/来源；加入/移出书架；章节正倒序、已读/未读标记、批量标记已读/未读、每页章节条数（5–20）、跳页与分页；单章下载/重试/暂停/删除（不支持下载的来源隐藏入口）；离线可打开已缓存详情与已下载章节 |
| 书架 | 本地收藏与阅读进度合并；最近阅读/最近加入/标题排序；全部/在读/未开始筛选；继续/开始阅读；手动检查更新；单本/批量移除（保留历史与下载） |
| 历史 | 按日期分组；续读入口；仅隐藏历史（保留进度）或清除历史与进度；清空全部历史与进度 |
| 阅读器 | 纵向连续滚动 / 左右翻页（LTR / RTL）；`Ctrl+滚轮` 以鼠标为焦点缩放（1–5 倍）；多指捏合缩放与平移；双击 200ms 缩放/还原；纵向/横向触控板滚动翻页与单指横向拖拽翻页（64dp 阈值）；进度条实时预览、逐页吸附、松手提交；跨话连续阅读与下一话预加载（纵向前 2 张 / 横向按 0–4 页），上一话自动预加载与失败重试；目录搜索；亮度调节（跟随系统或 0–100% 压暗）；精确恢复章节/页/滚动偏移；已下载章节离线优先；加载/失败/重试状态；控制栏 3.2 秒自动隐藏后，单击/按下任一鼠标键、移动鼠标或按 `H` 立即重新显示（顶部/底部栏空白处点击不再穿透到底层翻页），隐藏时自动把键盘焦点归还阅读器 |
| 阅读设置 | 纵向/左右、LTR/RTL、背景（纸色/夜色/纯黑）、图片适配（宽度/高度/原始）、页间距、保持常亮（Windows API）、省流图片、显示页码、预加载页数、亮度、章节每页条数；即时生效并持久化；设置页与阅读器抽屉共用 |
| 离线下载 | 单章队列；暂停/继续/重试/删除；并发数 1–4 真实生效；**仅 Wi-Fi / 非计费网络下载**（Windows Network List Manager 计费检测 + JNA COM，回退网卡枚举，可注入策略测试）；磁盘空间预检（入队 32 MB、worker 按页数估算 8 MB 起）；图片魔数校验（JPEG/PNG/GIF/WebP/AVIF，按实际格式决定扩展名）；自动指数退避重试（5s 起，最多 4 次，可重试网络/5xx/408/429，非图片/404/磁盘错误不重试）；已验证页面不重下；`.part` + 原子重命名；失败/取消清理；启动恢复；退出时安全回队；按 URL 注入预览源图片请求头 |
| 托盘与后台 | 有排队/进行中下载时关闭主窗口会最小化到系统托盘继续下载；后台完成/失败发托盘通知；右键托盘可显示或退出；无托盘或无头环境安全退出；退出前刷新进度并释放防休眠 |
| 我的 | 阅读统计（书架数、已完成章节、本周章节/活跃天数）、历史/下载摘要、阅读设置/设置/内容源/数据同步/关于与检查更新快捷入口、版本与预览声明 |
| 设置与数据 | 主题（跟随系统/浅色/深色）；内容源管理入口；完整阅读设置页；下载并发数与 Wi-Fi 限制；清除图片缓存/搜索记录/阅读记录与进度；数据同步与备份入口；旧版完整备份导入入口保留兼容（`Ctrl+O`，`BackupEnvelope` v1，不参与跨端同步）；应用更新检查（只在明确点击后打开浏览器，不自动安装）；隐私与许可、第三方声明、版本信息 |
| 数据同步与备份 | 可选 WebDAV（默认关闭，仅手动触发，无后台/定时自动同步）：仅同步书架 `bookshelf`、浏览/阅读历史 `history`、章节进度 `chapterProgress` 三表；双向同步（GET 云端 → LWW 合并 → 上传合并结果）、上传云端（本地全量覆盖云端，破坏性二次确认）、下载合并（云端 LWW 合并进本地，不回写）；强制 HTTPS + Basic Auth，测试连接只发 `OPTIONS`（必要时 `PROPFIND Depth: 0`）且不建目录，写入前递归 `MKCOL` 自动创建远端目录；LWW 规则为云端 `updatedAt` 严格更新才整条覆盖、平局本地胜、无墓碑删除不传播；`baimiao-sync` v1 JSON 原始上限 32 MiB（30/32 MiB 口径统一按协议 32 MiB 执行，超限拒绝且不改本地/云端）；搜索记录、设置、下载、图片缓存、`comic_cache` 与成人确认不同步；凭据仅本地加密保存（Windows DPAPI），保存后无需重输；v1 无 ETag/`If-Match` 并发保护 |
| 文件导入导出 | 导出备份（`baimiao-sync` v1 三表全量 JSON，默认名 `baimiao-sync-YYYYMMDD-HHmm.json`，临时文件 + 原子替换）；导入合并（完整校验后按 LWW 合并进本地，不改云端）；覆盖导入（二次确认，先原子写入本地恢复快照 `recovery/latest.json` 并轮换 `previous.json`，再清空并导入三表）；清空本地同步数据（仅清空三表，不动云端、配置、搜索、设置、下载、缓存与恢复快照）；旧版完整备份使用 `BackupEnvelope`（schemaVersion 1），与新同步包区分 |
| 内容源管理 | 来源列表（官方/预览分组）、切换默认源（成人源二次确认并记录确认）、来源官网外链、端点测速页（含备用线路）、并发探测与延迟/状态显示、预览聚合源多线路冷却/持久化偏好/重置、JMComic 图床健康度重置；正式/预览来源的错误页校验、HTTP 响应上限、Retry-After、桌面 UA 与分页防漂移 |
| 窗口 | 可自由缩放；首选最小 860×560，屏幕更小时自动把 AWT 最小尺寸与恢复尺寸收缩到屏幕内（适配 1366×768 @150% 等小逻辑屏）；独立记忆浮动窗口大小/位置与最大化状态（最大化/全屏尺寸不会覆盖浮动尺寸）；启动时按可见显示器钳制坐标（支持负坐标多屏与显示器移除回退）；主页面与浮层均可用 `F11` / 侧栏按钮切换全屏，非阅读器浮层全屏时右下角提供“退出全屏”按钮，退出全屏后恢复先前最大化状态；工作区按屏幕可用区域（扣除任务栏）计算；高 DPI 下使用 dp/sp 与自适应网格 |

## 键盘与手势

| 场景 | 按键/手势 | 行为 |
| --- | --- | --- |
| 全局 | `Ctrl+O` | 选择旧版完整备份 JSON（`BackupEnvelope` v1），确认后恢复书架、历史、进度、缓存、搜索记录与设置；该入口仅保留兼容，不参与跨端同步（新版同步页的导出/导入/覆盖导入使用 `baimiao-sync` 三表包） |
| 全局 | `Esc` | 关闭当前浮层/弹窗/目录/设置；返回上一级；在无浮层的根页面退出全屏（阅读器保持自身 `Esc` 层级） |
| 阅读器 | 移动鼠标 / 任意单击（控制栏隐藏时） | 立即重新显示顶部标题与底部进度栏，不意外翻页；显示后单击中间 36%（纵向/缩放模式任意处）可再次隐藏 |
| 全局 | `F11` | 在主页面或任意浮层（含阅读器）切换窗口全屏；也可用侧栏“进入全屏/退出全屏”按钮、阅读器顶栏按钮或非阅读器全屏时右上角的“退出全屏”按钮 |
| 主页面 | `Ctrl+1` … `Ctrl+7` | 按侧栏顺序切换到 首页 / 发现 / 书架 / 历史 / 下载 / 我的 / 设置 |
| 主页面 | `Ctrl+B` | 折叠 / 展开侧栏（窄于 1120dp 时默认折叠为 68dp 图标栏，悬停显示提示与快捷键） |
| 搜索框 | `Enter` | 提交搜索 |
| 搜索框 | `Esc` | 收起搜索历史/清除焦点 |
| 阅读器 · 纵向 | `Space` / `PageDown` / `↓` | 向下滚动（`Space`/`PageDown` 约一屏，方向键小步滚动） |
| 阅读器 · 纵向 | `PageUp` / `↑` | 向上滚动 |
| 阅读器 · 左右 | `Space` / `PageDown` / 方向键 | 按 LTR/RTL 翻到下一页（RTL 时左方向键为下一页） |
| 阅读器 · 左右 | `PageUp` / 另一侧方向键 | 翻到上一页 |
| 阅读器 · 左右 | 横向滚动/触控板轻扫、横向拖拽（>64dp） | 按 LTR/RTL 翻页；缩放时不触发 |
| 阅读器 | 多指捏合 / 放大后拖拽 | 以捏合中心缩放（1–5x）并平移；鼠标 `Ctrl+滚轮` 同样以指针为焦点缩放 |
| 阅读器 | `Home` / `End` | 当前章第一页 / 最后一页 |
| 阅读器 | `[` / `]` | 上一话 / 下一话 |
| 阅读器 | `+` / `-` / `0` | 放大 / 缩小 / 还原 |
| 阅读器 | `Esc` | 先关闭目录/设置或进度拖动；否则退出全屏（未全屏时返回作品详情） |
| 阅读器 | `M` 或 `T` | 打开/关闭章节目录（支持输入关键词过滤标题/话数） |
| 阅读器 | `S` | 打开/关闭阅读设置（含亮度滑杆） |
| 阅读器 | `H` | 显示/隐藏顶部标题栏与底部进度栏 |
| 阅读器 | 单击左/右 32% 区域 | 左右模式下上一页/下一页（按阅读方向镜像）；中间 36% 切换控制栏；控制栏隐藏时任何单击先重新显示控制栏 |
| 阅读器 | 双击 | 1x ↔ 2.5x，200ms 动画，焦点跟随鼠标 |

## 数据同步、数据位置与隐私

应用数据默认只保存在本机 `%APPDATA%\Baimiao`（macOS 为 `~/Library/Application Support/Baimiao`，Linux 为 `$XDG_DATA_HOME/Baimiao`）：

- `baimiao.db`：书架、历史、章节进度与已读标记、作品/章节缓存、搜索历史
- `downloads.db` 与 `downloads/`：离线任务与页面
- `settings.json`：主题、阅读设置（含亮度、章条数）、默认来源、下载并发与仅 Wi-Fi 下载、首次引导完成状态、成人预览源确认记录、上次检查更新时间、窗口状态
- `webdav.json`：WebDAV 地址、用户名、远端目录、文件名与经 Windows DPAPI 加密保护的凭据（不含明文密码；不进入同步包、导出文件、云端文件或日志）
- `recovery/`：覆盖导入前自动生成的本地恢复快照 `latest.json` / `previous.json`（`baimiao-sync` v1 格式，只保留最近两份，不上传云端）
- `image-cache/`：图片缓存（上限 256 MB）
- `preview-jm-domains.json`（仅预览版且使用 JMComic）：图床候选健康度缓存，不含 Cookie 或账号凭据
- `preview-source-endpoints.json`（仅预览版）：聚合源最近可用的线路偏好（仅 URL 字符串，不含 Cookie/账号/凭据）
- `backups/`：默认文件保存目录（同步包导出与旧版备份也可另存任意位置）

没有账号或遥测，也不会自动上传数据。数据同步默认关闭：只有你在「设置 → 数据同步与备份」中自行配置 WebDAV 并主动点击“双向同步/上传云端/下载合并”时，应用才会通过 HTTPS + Basic Auth 访问你指定的 WebDAV 服务器，传输范围仅限书架、历史与章节阅读进度三表；“测试连接”只对规范化地址发 `OPTIONS`（必要时退回 `PROPFIND Depth: 0`），不建目录、不上传数据。`上传云端` 会用本地三表整份覆盖云端文件并移除云端独有记录（破坏性操作，需二次确认）；v1 无 ETag/`If-Match` 并发保护，多设备同时写入可能后写覆盖先写，且无墓碑/删除传播——本机删除或清空后，云端旧记录可能在双向同步/下载合并时被重新导入。同步包是 HTTPS 上的明文 JSON（原始上限 32 MiB，30/32 MiB 口径以 32 MiB 为准；v1 无客户端加密）。WebDAV 密码仅本机 Windows DPAPI 加密保存（非 Windows 平台拒绝持久化凭据、不明文落盘），保存后无需重输，不进入同步包、导出文件、云端文件、错误提示或日志。搜索记录、设置、主题、默认来源、下载任务与页面、图片缓存、`comic_cache` 及成人内容确认不同步。

新版导出/导入统一使用 `baimiao-sync` v1 三表 JSON，不包含离线图片文件与下载任务；导入合并按 LWW 更新本地且不改云端；覆盖导入先写 `recovery/` 本地快照再清空并导入三表；失败不改动现有数据。旧版桌面完整备份（`BackupEnvelope` schemaVersion 1，含设置、书架、历史、进度、缓存与搜索历史）仅保留有限兼容导入入口，不参与跨端同步。检查更新只请求 GitHub Releases API 的版本标签与发布页链接，不读取或执行远程文件；若仓库为私有或未发布导致 404，会给出可读提示并引导打开发布页。详见 [docs/PRIVACY.md](docs/PRIVACY.md)。

## 构建（仅 GitHub Actions 云端）

本地不运行 Gradle 构建。CI 工作流 [`.github/workflows/windows.yml`](.github/workflows/windows.yml) 在 `windows-latest` 上执行：

1. **正式版**：`./gradlew --no-daemon --stacktrace test`（默认 release 源码集）→ 发布测试摘要 → `createReleaseDistributable packageReleaseDistributionForCurrentOS` → `verify-edition-isolation.ps1 -Edition release` 扫描应用 JAR 断言无预览类、ServiceLoader 文件、预览端点/密钥与 `jmimg://` 标记 → 尽力生成 SPDX SBOM → `package-windows.ps1 -Edition release` 产出正式版 3 个资产与校验和
2. **预览版**：`./gradlew --no-daemon --stacktrace clean test -Pbaimiao.edition=preview`（加入 `src/preview` 与 `src/previewTest`）→ 发布测试摘要 → 同样构建并打包 → `verify-edition-isolation.ps1 -Edition preview` 断言预览 provider 与预览类确实存在 → 追加预览版 3 个资产并刷新 `SHA256SUMS.txt`
3. **供应链**：非 PR 构建尝试 `actions/attest@v4` 生成构建来源与 SBOM 证明（私有仓库可能不支持，设为 `continue-on-error`）；校验 `dist/SHA256SUMS.txt` 与实际文件一致
4. **发布**：`push` 只监听 `main`，`v*` 标签不再自动触发第二条 Windows CI；发布时手动 `workflow_dispatch` 指定 `release_tag`（或从标签 ref 触发），在同一 Windows job 内直接把 `dist/*` 发布到对应 GitHub Release（不覆盖旧版本标签与资产）。`dist/*` 上传为 Actions artifact 的步骤已移除，仅失败时上传测试报告（`retention-days: 1`）。

触发方式：推送到 `main`、提交 Pull Request、手动 `workflow_dispatch`（可填 `release_tag` 发布已有标签，如 `v0.5.0`）。发布命令示例：`gh workflow run windows.yml -R zsao9809/comic-app-desktop -f release_tag=v0.5.0`。另有手动触发的 [`.github/workflows/live-smoke.yml`](.github/workflows/live-smoke.yml)（已移除每日定时计划），在设置 `BAIMIAO_LIVE_SMOKE=1` 时对真实官方源执行最小线上冒烟，普通 CI 中该测试被跳过。

若在允许本地构建的环境中自行开发，可参考以下等价命令（本项目交付过程未在本地执行）：

```powershell
.\gradlew.bat test
.\gradlew.bat clean test -Pbaimiao.edition=preview
.\gradlew.bat createReleaseDistributable packageReleaseDistributionForCurrentOS
.\gradlew.bat createReleaseDistributable packageReleaseDistributionForCurrentOS -Pbaimiao.edition=preview
.\scripts\package-windows.ps1 -Edition release
.\scripts\package-windows.ps1 -Edition preview
```

## 测试

测试分为 `src/test/kotlin`（正式版）与 `src/previewTest/kotlin`（仅预览版编译），覆盖：

- 来源：咚漫/MangaDex 解析与 MockWebServer 行为、分页、错误映射、诊断端点、来源限流；正式版/预览版来源注册边界测试；预览源（漫画社、再漫画、拷贝漫画、JMComic、演示书库）解析/请求/域名健康度/JM 图片解码与 fetcher；预览源端点与 `META-INF/services` 仅预览版存在
- 存储与服务：SQLite 持久化、书架/历史/进度/批量已读、阅读统计（本周/活跃天数）、搜索历史、旧版备份兼容往返、设置归一化（亮度、默认源白名单、成人确认、旧 JSON 兼容）、来源测速、更新检查（含 404 降级、版本比较、不泄露错误 body）
- 同步与 WebDAV：`data/sync/` 覆盖同步包 codec 严格校验（格式/版本/字段类型/枚举/非负整数时间戳/页码/主键/重复主键/排序/大小上限）、三表 LWW 合并（严格更新覆盖、平局本地胜、删除不传播）、导出/导入/覆盖导入恢复快照轮换与失败中止、清空三表范围、SyncService 双向/上传/下载合并语义；`data/sync/webdav/` 覆盖 URL/远端目录/文件名规范化与非 HTTPS 拒绝、配置凭据加密存储（测试可注入加解密实现）、MockWebServer 本地 HTTPS 测试（测试连接 OPTIONS/PROPFIND 不建目录、递归 MKCOL 201/405/409、GET/PUT 状态码、不跟随 3xx、大小上限、错误提示不含凭据）。同步测试全部使用本地 MockWebServer/夹具，不需要外网；真实服务验收见 [docs/TESTING.md](docs/TESTING.md)
- 下载：SQLite CAS 状态机、暂停/恢复、失败重试只补缺失页、并发数实时生效、计量网络阻塞与放行、磁盘空间预检、图片魔数校验、自动退避重试与不可重试分类、`.part` 清理、离线本地页面解析、按 URL 图片请求头、Windows 计费位判定
- 阅读器纯逻辑与 UI 数学：缩放/焦点/进度条/跨话条目/前后话预取/亮度曲线/手势翻页/捏合缩放/目录过滤/进度写入；窗口生命周期与托盘隐藏条件
- UI 自动化：Compose Desktop offscreen `runComposeUiTest` 冒烟测试（芯片选择、禁用按钮、确认弹窗与 Esc、计数点击）
- 预览版专属：JMComic 核心（请求签名、AES、域名管理、映射、解码、图片下载失败转移）、PreviewImageLoader 工厂注册、演示书库数据与资源；`BAIMIAO_LIVE_SMOKE=1` 线上冒烟（默认跳过）

每次 CI 由 `scripts/test-summary.py` 按正式版/预览版分别统计并写入 Step Summary；不要手写“最新测试数量”到文档中，以最近一次 Actions 的 `Test summary` 为准。架构细节见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)，测试矩阵见 [docs/TESTING.md](docs/TESTING.md)。

## 项目结构

```
src/main/kotlin/com/baimiao/desktop/
  Main.kt, App.kt, AppContainer.kt   入口、窗口/托盘、导航、依赖装配
  core/model/                        模型、分页、来源异常、章节排序、来源测速端点
  core/reader/                       缩放/进度条/条目/预取/进度写入/窗口几何纯逻辑
  core/power/                        Windows 防休眠
  core/                              AppInfo（版本/版本类型）、ExternalLinks、WindowLifecycle 等
  data/sync/                         同步包模型/codec、LWW、恢复快照与 SyncService（导入导出/覆盖导入/清空/WebDAV 操作编排）
  data/sync/webdav/                  WebDavConfig/WebDavPaths、WebDavConfigStore、WebDavClient、DpapiSecretCipher（DPAPI；路径规范化、本地凭据加密、HTTPS/Basic Auth/递归 MKCOL）
  data/settings/                     设置模型与原子 JSON 存储
  data/source/                       官方来源、来源注册表、预览 SPI、限流、测速
  data/db/                           SQLite schema 与 LibraryRepository
  data/download/                     downloads.db、下载管理器、网络策略、重试/魔数/单页下载、Windows 计费检测
  data/update/                       GitHub Releases 更新检查
  data/backup/                       旧版完整备份（BackupEnvelope，仅保留有限兼容导入）
  data/CatalogService.kt             来源 + 本地优先缓存 + 已下载页面解析
  ui/theme/, ui/components/          纸墨设计系统、共享组件、可选文本复制
  ui/screens/                        首页/发现/搜索/详情/书架/历史/下载/我的/设置子页/引导/阅读器
  ui/screens/sync/                   数据同步与备份页（WebDAV 配置/测试连接/三项操作、导出/导入合并/覆盖导入/清空本地同步数据）
src/main/resources/icon.png, icon.ico  与 Android 自适应启动图标对齐的桌面图标（512×512 PNG + 16–256 多尺寸 ICO）
src/preview/kotlin/com/baimiao/desktop/preview/   仅预览源码集：预览源、JMComic、图片 fetcher、演示书库、ServiceLoader provider
src/preview/resources/              预览资源：演示 WebP、ServiceLoader 描述
src/previewTest/kotlin/             预览源码集专属测试
src/main/resources/legal/           应用内隐私/第三方/OFL 文本
docs/                               ARCHITECTURE.md、PRIVACY.md、TESTING.md、SYNC_PROTOCOL.md
scripts/                            Windows 打包、双版本隔离扫描、测试摘要
.github/workflows/windows.yml       云端双版本测试、打包、隔离扫描、SBOM/证明与发布
.github/workflows/live-smoke.yml    线上官方源冒烟（仅手动触发）
```

## 内容源与版权

- **正式版仅两个官方来源**：
  - **咚漫**：只读取 `m.dongmanmanhua.cn` 公开免费页面（榜单、日更、搜索、详情、viewer），不绕过登录、付费或地区限制。
  - **MangaDex**：只请求公共 API 的安全内容分级与中文/繁中章节，不发送 API Key 或 Cookie。
- **预览版额外包含非官方预览源**（仅供个人调试；正式版不编译、不打包、不注册）：
  - **漫画社**（`www.311s.com` / `311s.com` 主备线路及 `5um.net` 图片 CDN，图片带站点 Referer）
  - **再漫画**（`v4api.zaimanhua.com` / `v3api.zaimanhua.com` 公开 API、PC 目录搜索端点、`www.zaimanhua.com` 与图床）
  - **拷贝漫画**（`api.copy202601.com` / `api.copy202602.com` / `api.copy4000.com` / `api.manga2026.xyz` / `api.mangacopy.com` 主备 API，`www.copy4000.com` / `www.mangacopy.com` / `www.copy202601.com` / `www.copy202602.com` 网页线路及接口返回图床）
  - **JMComic**（非官方移动端接口；成人内容，首次选择需确认成年；不支持离线下载；仅预览版提供）
  - **演示书库**（完全原创的离线虚构示例，内置 12 张 WebP，不发起网络请求）
- 白描不托管漫画；在线内容版权归原作者与内容源所有。离线下载仅用于个人本机阅读。预览源为第三方站点公开页面/API 适配，站点与接口可能随时变化；公开发布或商用前应移除。JMComic 为成人内容源，不会自动成为默认源，仅在她/他主动确认后可用；请勿向未成年人提供。

## 已知限制

- **代码签名**：当前没有可信 Authenticode 代码签名证书，Windows SmartScreen 可能对安装器/便携包给出未知发布者提示；未伪造签名。CI 仅尽力提供 build provenance/SBOM attestation。
- **更新检查**：只做 GitHub Releases API 提示与打开浏览器，不做静默下载/安装；仓库若为私有或尚未发布，未认证 API 会返回 404，此时显示可读降级提示与“打开发布页”入口。
- **Actions 配额与缓存**：账号 artifact/package 共享配额只有 500 MB；CI 不上传 `dist/*` 安装包，正式交付依赖 GitHub Release 资产。仅失败测试报告以 1 天保留上传；Gradle 缓存每组仅保留最近 2 份，避免 10 GB 仓库缓存持续膨胀；Windows job 只在 `main`/PR/手动触发时运行，Live smoke 改为纯手动。
- **Windows 文字渲染**：Compose 1.8.2 在 Windows 默认使用灰度抗锯齿 + 亚像素定位，全应用字号（12–42sp）已统一改为灰度抗锯齿 + 整数像素定位（`CrispText.kt`）以减轻小字发虚；Skiko 在 Windows 可能把 hinting 归一为 Normal，因此主要收益来自关闭亚像素定位。若 125%/150% 缩放仍觉发软，可用环境变量 `SKIKO_RENDER_API=OPENGL` 启动新版对比 Direct3D（默认）与 OpenGL；这是驱动/缩放相关的已知平台限制，不是界面缩放或系统 DPI 未感知。
- **数据同步范围**：WebDAV/导出仅覆盖书架、历史、章节阅读进度三表；搜索记录、设置、主题、默认来源、下载任务与页面、图片缓存、`comic_cache`、成人确认与 WebDAV 配置/凭据不同步；换机后的离线图片需重新下载。
- **同步为 v1 手动操作**：无后台或定时自动同步，只有点击对应按钮才执行；无客户端加密，同步包是 HTTPS 上的明文 JSON；无 ETag/`If-Match` 并发保护，多设备同时写入时后写覆盖先写，可能丢失先写方改动。
- **删除与覆盖**：“上传云端”是破坏性操作，会用本地三表覆盖云端并移除云端独有记录（界面二次确认）；无墓碑/删除传播，本机删除或清空三表后，云端旧记录可能在双向同步或下载合并时复活；覆盖导入与清空本地同步数据只影响本机对应范围，详见 [docs/PRIVACY.md](docs/PRIVACY.md)。
- **旧版备份与 WebDAV 兼容**：旧版完整备份导入入口保留兼容（`Ctrl+O`，`BackupEnvelope` v1，含设置、缓存与搜索记录），不参与跨端同步；新版导出/导入/覆盖导入与 WebDAV 统一使用 `baimiao-sync` 三表包。WebDAV 凭据由 Windows DPAPI 在本机加密保存，换 Windows 用户或重装后需重新输入密码。
- **安装器语言**：安装包说明与版权元数据保持英文 ASCII（WiX MSI/EXE 数据库使用 1252 代码页），应用内界面与文案全部为中文。
- **图片加载**：图片以在线原始分辨率加载并缓存（上限 256 MB），未做逐页降采样；很大或很长的条漫页会占用更多内存。
- **预览源稳定性**：预览源依赖第三方站点/接口，可能失效或变更；解析器有夹具测试但不能保证永久可用。JMComic 不含离线下载；演示书库仅预览版。
- **平台验证**：Windows 10/11 实机安装/升级、Windows 触屏多指捏合、Windows 计费网络真实切换与托盘通知仍建议手工走查；真实 WebDAV 服务（Nextcloud/坚果云等应用密码）端到端同步需手工验证，自动化测试使用本地 MockWebServer 与夹具，不访问外网；CI 以夹具、纯逻辑与 offscreen UI 测试为主。仅提供中文界面；无 CBZ/EPUB 本地导入、账号、后台自动同步、客户端加密同步、评论、OCR/翻译。测试与打包结果以 [Actions](https://github.com/zsao9809/comic-app-desktop/actions) 最新一次运行及 Release 资产为准。

## 许可

代码采用 [MIT License](LICENSE)。品牌字体 Baimiao Serif 来自 Android 项目（基于 Noto Serif SC 子集，SIL OFL 1.1），许可证见 `licenses/OFL-BaimiaoSerif.txt`；第三方组件见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。领域模型、解析规则、视觉令牌、阅读器数学与预览源参考自 Android 版白描并在本仓库重新实现。
