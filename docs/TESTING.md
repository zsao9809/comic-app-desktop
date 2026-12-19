# 测试与验证

本项目不在本地执行 Gradle 构建，全部测试与打包在 GitHub Actions `windows-latest` 上运行（见 `.github/workflows/windows.yml`）。

## 自动化测试矩阵

| 范围 | 测试文件（`src/test/kotlin/com/baimiao/desktop/`） | 覆盖要点 |
| --- | --- | --- |
| 来源解析 | `data/source/DongmanParserTest.kt`、`MangaDexMapperTest.kt` | 咚漫搜索 JSON / 榜单 / 详情 / viewer 的夹具解析；MangaDex 标题优先级、描述清洗、标签过滤与中文化、章节标题回退、@Home 夹具 |
| 来源行为 | `data/source/DongmanSourceTest.kt`、`MangaDexSourceTest.kt`、`SourceRateLimiterTest.kt` | MockWebServer 验证端点/请求头/参数/分页 offset/缓存 TTL/清缓存防旧请求回填/取消及时；MangaDex 安全过滤参数、章节过滤、data-saver 回退、429 Retry-After、404/408/503、坏 JSON；单调时钟限流与可取消等待 |
| 模型与分页 | `core/model/ChapterOrderingTest.kt` | 章节去重优先级、小数话数排序、无编号章节尾部、显示标题去重、分页 `hasMore/total/nextOffset`、客户端过滤后 offset 一致 |
| 数据库与仓库 | `data/db/AppDatabaseTest.kt`、`LibraryRepositoryTest.kt` | schema 版本与重开持久化、未来版本拒绝、事务回滚、书架增删/重复加入/排序/过滤、进度完成粘性/历史保护/旧时间戳不覆盖、单章已读/未读、历史隐藏/删除/清空、搜索历史去重置顶/20 条/删清、缓存、快照 |
| 备份 | `data/backup/BackupServiceTest.kt` | 导出导入往返（设置 + 书架 + 历史 + 进度 + 搜索历史 + 缓存）、文件原子导出、损坏/缺字段/未来版本备份不修改现有数据 |
| 下载与防休眠 | `data/download/DownloadStoreTest.kt`、`DownloadManagerTest.kt`、`DownloadManagerFakeDownloaderTest.kt`、`core/power/KeepAwakeControllerTest.kt` | 状态机 CAS、暂停不被 worker 写回、失败重试续传、并发数实时生效、启动恢复、`.part` 清理、离线本地页解析、取消及时、Windows 防休眠幂等与异常降级 |
| 阅读器逻辑 | `core/reader/ZoomMathTest.kt`、`SeekBarMathTest.kt`、`ReaderEntriesTest.kt`、`ProgressCoordinatorTest.kt`、`WindowGeometryTest.kt`、`ui/screens/reader/ReaderInteractionMathTest.kt` | 缩放焦点/边界/插值、双击 200ms 目标；进度条实时预览/逐页吸附/松手提交/pending 保持与清理/稳定 `chapterId+pageIndex`/代次令牌；跨话条目与分隔页、裁剪窗口、下一话 2 图预取与横向 0–4 预取、进度合并/单飞/flush/错误回调；窗口坐标钳制；点击区域 LTR/RTL/缩放映射与预取阈值 |

## 结果同步

`scripts/test-summary.py` 在每次 CI 中：

1. 统计 `src/test/kotlin` 中声明的 `@Test` 数量与测试类数（按来源/阅读器/下载/存储/模型分区）；
2. 解析 JUnit XML（`build/test-results/test/TEST-*.xml`）得到实际执行数、失败、错误、跳过数；
3. 写入 GitHub Actions Step Summary 与 `build/test-summary.md`（随 `test-report` artifact 上传）。

因此不要手写“最新测试数量”到文档中；以最近一次 [Actions](https://github.com/zsao9809/comic-app-desktop/actions) 的 `Test summary` 为准。

## 云端验收清单

每次推送 `main` 或发布标签时，CI 必须通过：

- `./gradlew test` 全部通过；
- `./gradlew createReleaseDistributable packageReleaseDistributionForCurrentOS` 产出 app-image、MSI、EXE；
- `scripts/package-windows.ps1` 找到安装包与便携 zip，生成文件名匹配的 `SHA256SUMS.txt`；
- artifact `baimiao-desktop-windows-x64` 可下载且包含 `SHA256SUMS.txt`、`*.msi`、`*.exe`、`*-portable.zip`。

## 未自动化 / 手工验证建议

- Windows 10/11 实机安装 MSI/EXE、开始菜单快捷方式与升级安装（`upgradeUuid` 固定）。
- 多显示器不同 DPI 下的窗口位置/大小恢复（窗口坐标钳制纯函数已测）。
- 真实咚漫 / MangaDex 网络下的首屏、搜索、阅读与下载（CI 使用 MockWebServer 夹具，不依赖外网可用性）。
- 触摸板双指缩放、Windows 高对比度/NVDA 读屏完整走查。
- Baimiao Serif 字体在 jpackage 运行时中的渲染效果。
