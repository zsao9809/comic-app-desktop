# 白描 · Baimiao 桌面版（Windows）

> 故事，从一条线开始。中文优先、本地优先的 Windows 10/11 x64 漫画阅读器。

白描桌面版把发现、追更、离线下载与沉浸阅读收进一本安静的书里：没有账号，没有广告，没有社交信息流，也没有统计或崩溃分析 SDK。正式构建只包含两个官方来源：**咚漫（默认）** 与 **MangaDex**。

本仓库是独立的 Kotlin/JVM + Compose Multiplatform Desktop 项目；Android 版位于只读参考目录 `/home/admin/app/baimiao`，本项目未修改它。

## 当前状态

- 版本：`0.1.0`（MVP）
- 平台：Windows 10/11 x64（安装包 MSI / EXE，另提供自带运行时的便携 zip）
- 构建方式：**只通过 GitHub Actions 云端构建**（`windows-latest`），本地不执行 Gradle 构建
- 正式来源：咚漫、MangaDex；不包含 JMComic 等实验源、调试密钥或自定义图片 fetcher

### 最近一次发布验证（2026-12-19）

- `v0.1.0` 标签云端构建 [run 50450421605](https://github.com/zsao9809/comic-app-desktop/actions/runs/50450421605) 通过：`windows-latest` 上 **202 个单测全部通过（0 失败/0 错误/0 跳过）**，jpackage 生成 MSI、EXE 与 app-image，并发布 [Release v0.1.0](https://github.com/zsao9809/comic-app-desktop/releases/tag/v0.1.0)。
- Release 资产（`Baimiao-0.1.0-windows-x64.msi`、`Baimiao-0.1.0-windows-x64.exe`、`Baimiao-0.1.0-windows-x64-portable.zip`）的 GitHub SHA-256 摘要与 `SHA256SUMS.txt` 中的三条记录逐一比对一致；便携 zip 中央目录含顶层 `Baimiao.exe`、`app/` 与 `runtime/`。
- 说明：该账号的 Actions artifact 存储配额已满，因此 Actions artifact 上传仅作尽力而为；**正式交付以 GitHub Release 资产为准**。测试数量每次 CI 由 `scripts/test-summary.py` 自动写入 Step Summary。

## 下载与校验

从 [Releases](https://github.com/zsao9809/comic-app-desktop/releases) 下载对应版本的三类产物：

| 文件 | 说明 |
| --- | --- |
| `Baimiao-0.1.0-windows-x64.msi` | Windows 安装包（WiX / jpackage） |
| `Baimiao-0.1.0-windows-x64.exe` | Windows 可执行安装包（jpackage） |
| `Baimiao-0.1.0-windows-x64-portable.zip` | 便携版，解压后运行 `Baimiao.exe`，无需另装 Java |
| `SHA256SUMS.txt` | 与上述资产文件名一致的 SHA-256 校验和 |

在 PowerShell 中校验：

```powershell
Get-FileHash .\Baimiao-0.1.0-windows-x64.msi -Algorithm SHA256
Get-Content .\SHA256SUMS.txt
```

## 功能

| 模块 | 已实现 |
| --- | --- |
| 发现 | 官方来源切换（咚漫默认 / MangaDex）；热门 / 最新分页；关键词搜索；来源能力驱动筛选与排序；搜索历史（最近 20 条、去重置顶、单删/清空、固定头部+内部滚动浮层）；刷新保留旧结果；加载更多失败按当前 offset 重试且不清空列表 |
| 作品详情 | 靛蓝封面页头、封面/标题/作者/简介/状态/标签/来源；加入/移出书架；章节正倒序、已读/未读标记、单章下载/重试/暂停/删除；离线可打开已缓存详情与已下载章节 |
| 书架 | 本地收藏与阅读进度合并；最近阅读/最近加入/标题排序；全部/在读/未开始筛选；继续/开始阅读；手动检查更新；单本或批量选择移除（保留历史与下载） |
| 历史 | 按日期分组；续读入口；仅隐藏历史（保留进度）或清除历史与进度；清空全部历史与进度 |
| 阅读器 | 纵向连续滚动 / 左右翻页（LTR / RTL）；滚轮滚动；`Ctrl+滚轮` 以鼠标为焦点缩放；拖拽平移；双击 200ms 缩放/还原（1–5 倍）；进度条实时预览、逐页吸附、松手提交、稳定 `chapterId+pageIndex` 目标；跨话连续阅读与下一话前 2 张图预取（横向按 0–4 预加载页数）；精确恢复章节/页/滚动偏移；已下载章节离线优先；加载/失败/重试状态；控制栏自动隐藏 |
| 阅读设置 | 纵向/左右、LTR/RTL、背景（纸色/夜色/纯黑）、图片适配（宽度/高度/原始）、页间距、保持常亮（Windows API）、省流图片、显示页码、预加载页数；即时生效并持久化 |
| 离线下载 | 单章队列；暂停/继续/重试/删除；进度与磁盘占用；并发数 1–4 真实生效；已验证页面不重下；`.part` 临时文件 + 原子重命名；失败/取消清理；退出时安全回队，下次启动恢复未完成任务；OkHttp 请求可取消 |
| 设置与数据 | 主题（跟随系统/浅色/深色）；默认内容源；阅读设置；下载并发数；清除图片缓存/搜索记录/阅读记录与进度；本地 JSON 备份导出/导入（`Ctrl+O` 导入）；隐私说明与版本信息 |
| 窗口 | 最小 960×640；记忆大小/位置/最大化；全屏阅读（`F11`）；多显示器坐标钳制；高 DPI 下使用 dp/sp 与自适应网格 |

## 键盘快捷键

| 场景 | 按键 | 行为 |
| --- | --- | --- |
| 全局 | `Ctrl+O` | 选择本地备份 JSON，确认后恢复书架、历史、进度与设置（不删除已下载图片） |
| 全局 | `Esc` | 关闭当前浮层/弹窗/目录/设置；退出全屏；或返回上一级（由当前页面按层级处理） |
| 全局 | `F11` | 在阅读器内切换窗口全屏（也可用阅读器顶栏按钮） |
| 搜索框 | `Enter` | 提交搜索 |
| 搜索框 | `Esc` | 收起搜索历史/清除焦点 |
| 阅读器 · 纵向 | `Space` / `PageDown` / `↓` | 向下滚动（`Space`/`PageDown` 约一屏，方向键小步滚动） |
| 阅读器 · 纵向 | `PageUp` / `↑` | 向上滚动 |
| 阅读器 · 左右 | `Space` / `PageDown` / 方向键 | 按 LTR/RTL 翻到下一页（RTL 时左方向键为下一页） |
| 阅读器 · 左右 | `PageUp` / 另一侧方向键 | 翻到上一页 |
| 阅读器 | `Home` / `End` | 当前章第一页 / 最后一页 |
| 阅读器 | `[` / `]` | 上一话 / 下一话 |
| 阅读器 | `+` / `-` / `0` | 放大 / 缩小 / 还原 |
| 阅读器 | `Esc` | 先关闭目录/设置或进度拖动；否则退出全屏（未全屏时返回作品详情） |
| 阅读器 | `M` 或 `T` | 打开/关闭章节目录 |
| 阅读器 | `S` | 打开/关闭阅读设置 |
| 阅读器 | 单击左/右 32% 区域 | 左右模式下上一页/下一页（按阅读方向镜像）；中间 36% 切换控制栏 |
| 阅读器 | 双击 | 1x ↔ 2.5x，200ms 动画，焦点跟随鼠标 |
| 阅读器 | `Ctrl+滚轮` | 以鼠标位置为焦点缩放（1–5x） |

## 数据位置与隐私

所有应用数据只保存在本机 `%APPDATA%\Baimiao`（macOS 为 `~/Library/Application Support/Baimiao`，Linux 为 `$XDG_DATA_HOME/Baimiao`）：

- `baimiao.db`：书架、历史、章节进度、作品/章节缓存、搜索历史
- `downloads.db` 与 `downloads/`：离线任务与页面
- `settings.json`：主题、阅读设置、默认来源、下载并发、窗口状态
- `image-cache/`：图片缓存（上限 256 MB）
- `backups/`：默认备份目录（也可另存任意位置）

没有账号、云同步或遥测。备份是本地 JSON（schemaVersion 1），包含设置、书架、历史、进度、作品/章节缓存与搜索历史；**不包含离线图片文件**。导入前需要确认，导入失败不会改动现有数据。详见 [docs/PRIVACY.md](docs/PRIVACY.md)。

## 构建（仅 GitHub Actions 云端）

本地不运行 Gradle 构建。CI 工作流 [`.github/workflows/windows.yml`](.github/workflows/windows.yml) 在 `windows-latest` 上执行：

1. `./gradlew --no-daemon --stacktrace test` — 全部 JUnit 单测
2. `python scripts/test-summary.py` — 汇总源码 `@Test` 数与 JUnit XML 实际执行数，写入 Actions Summary 与 `build/test-summary.md`
3. `./gradlew --no-daemon --stacktrace createReleaseDistributable packageReleaseDistributionForCurrentOS` — jpackage 生成 app-image、MSI、EXE
4. `./scripts/package-windows.ps1` — 生成带版本的便携 zip、安装包重命名与 `SHA256SUMS.txt`
5. 推送 `v*` 标签时直接把 `dist/*` 资产发布到 GitHub Release（`SHA256SUMS.txt` 与资产文件名一致，不依赖 Actions artifact 配额）；Actions artifact 上传为尽力而为

触发方式：推送到 `main`、提交 Pull Request、手动 `workflow_dispatch`，或推送版本标签（如 `v0.1.0`）。

若在允许本地构建的环境中自行开发，可参考以下等价命令（本项目交付过程未在本地执行）：

```powershell
.\gradlew.bat test
.\gradlew.bat run
.\gradlew.bat createReleaseDistributable packageReleaseDistributionForCurrentOS
.\scripts\package-windows.ps1
```

## 测试

测试位于 `src/test/kotlin/com/baimiao/desktop/`，覆盖：

- 来源：咚漫搜索 JSON/榜单/详情/viewer 解析与缓存、分页、HTTP 错误映射、MockWebServer 行为；MangaDex 映射/筛选/章节过滤/@Home 数据省流 URL/标签缓存/错误映射；单调时钟可取消限流器；章节排序与过滤分页
- 存储：SQLite schema 版本与重开持久化；书架 CRUD/排序/筛选；历史与进度事务；完成粘性、回看、历史保护、旧时间戳不覆盖；单章已读/未读；搜索历史 20 条上限与持久化；缓存；备份往返与损坏 JSON 不破坏原数据
- 下载：SQLite CAS 状态机；暂停不被 worker 写回；失败重试只补缺失页；并发数 1↔2 实时生效；启动恢复；`.part` 清理；离线本地页面解析
- 阅读器纯逻辑：缩放/焦点公式与边界；进度条拖动/吸附/实时预览/pending 保持与清理/稳定目标；跨话条目与分隔页；裁剪窗口；下一话前 2 张与横向 0–4 预取；`ProgressCoordinator` 合并、单飞、flush、错误回调；窗口坐标钳制
- 防休眠：JNA 调用幂等、异常静默降级

最近一次云端执行的测试数量以 Actions 的 `Test summary` 与 `test-report` artifact 为准，避免文档手写数字与代码漂移。架构细节见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

## 项目结构

```
src/main/kotlin/com/baimiao/desktop/
  Main.kt, App.kt, AppContainer.kt   入口、窗口、导航、依赖装配
  core/model/                        模型、分页、来源异常、章节排序
  core/reader/                       缩放/进度条/条目/预取/进度写入/窗口几何纯逻辑
  core/power/                        Windows 防休眠
  data/settings/                     设置模型与原子 JSON 存储
  data/source/                       咚漫、MangaDex 与 HTTP/限流
  data/db/                           SQLite schema 与 LibraryRepository
  data/download/                     downloads.db、下载管理器与单页下载
  data/backup/                       本地 JSON 备份
  data/CatalogService.kt             来源 + 本地优先缓存 + 已下载页面解析
  ui/theme/, ui/components/          纸墨设计系统与共享组件
  ui/screens/                        发现/详情/书架/历史/下载/设置/阅读器
docs/                                ARCHITECTURE.md、PRIVACY.md、TESTING.md
scripts/                             Windows 打包与测试汇总脚本
.github/workflows/windows.yml        云端测试、打包、发布
```

## 内容源与版权

- **咚漫**：只读取 `m.dongmanmanhua.cn` 公开免费页面（榜单、日更、搜索、详情、viewer），不绕过登录、付费或地区限制。
- **MangaDex**：只请求公共 API 的安全内容分级与中文/繁中章节，不发送 API Key 或 Cookie。
- 白描不托管漫画；在线内容版权归原作者与内容源所有。离线下载仅用于个人本机阅读。
- 本项目不包含 Android 版的实验来源、调试密钥、Cookie 或 `jmimg://` fetcher。

## 已知限制（MVP）

- 备份不包含离线图片文件与下载任务；导入不会删除本机 `downloads.db` 或已有离线文件，但换机/重装后需要重新下载离线章节。
- 安装包说明与版权元数据保持英文 ASCII（WiX MSI/EXE 数据库使用 1252 代码页），应用内界面与文案全部为中文。
- 图片以在线原始分辨率加载并缓存（上限 256 MB），未做逐页降采样；很大或很长的条漫页会占用更多内存。
- 阅读器左右模式以点击/键盘/按钮翻页为主，提供 200ms 双击缩放与拖拽平移；未做花哨的 3D 翻页动画。
- 桌面双指触摸板缩放/捏合未在 Windows 触屏实机验证；鼠标 `Ctrl+滚轮`、双击、拖拽已实现并有纯数学测试。
- 亮度/滤镜、e-ink、逐作品阅读方向覆盖、后台自动检查更新、系统通知不在 MVP 范围。
- 在线来源页面或接口随官网改版可能变化；解析器有夹具测试，但无法保证第三方站点永久不变。
- 仅提供中文界面；无 CBZ/EPUB 本地导入、账号、云同步、评论、OCR/翻译。

## 许可

代码采用 [MIT License](LICENSE)。品牌字体 Baimiao Serif 来自 Android 项目（基于 Noto Serif SC 子集，SIL OFL 1.1），许可证见 `licenses/OFL-BaimiaoSerif.txt`；第三方组件见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。领域模型、解析规则、视觉令牌与阅读器数学参考自 Android 版白描并在本仓库重新实现。
