# Third-Party Notices / 第三方声明

白描桌面版使用以下开源组件。版本固定在 `build.gradle.kts`。

| 组件 | 用途 | 许可证 |
| --- | --- | --- |
| Kotlin, kotlinx.coroutines, kotlinx.serialization | 语言、异步、JSON | Apache-2.0 |
| Compose Multiplatform Desktop (JetBrains) | 桌面 UI 与打包 | Apache-2.0 |
| OkHttp, Okio (Square) | HTTP 客户端与缓冲 | Apache-2.0 |
| Coil 3 (Coil Contributors) | 图片加载与磁盘/内存缓存 | Apache-2.0 |
| Jsoup (Jonathan Hedley) | HTML 解析 | MIT |
| sqlite-jdbc (Xerial) | 本地 SQLite 持久化 | Apache-2.0 |
| JNA (Java Native Access) | 调用 Windows `SetThreadExecutionState` | Apache-2.0 或 LGPL-2.1（按 Apache-2.0 使用） |
| JUnit 4, MockWebServer (测试) | 单元测试与 HTTP 夹具 | EPL-1.0 / Apache-2.0 |

## 品牌字体

`src/main/resources/fonts/baimiao_serif.otf` 取自白描 Android 项目，基于 Noto Serif SC 2.003 的子集，按 SIL Open Font License 1.1 分发。许可证全文见 `licenses/OFL-BaimiaoSerif.txt`。

## 参考来源

桌面端的领域模型、来源解析规则、章节排序、视觉令牌与阅读器进度条/缩放数学参考自 `/home/admin/app/baimiao`（Android 版白描，MIT License）。桌面端重新实现了 JVM 数据层、UI 与桌面交互，不包含 Android 项目中的实验内容源、调试密钥或 Android 专用代码。
