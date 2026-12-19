# Third-Party Notices / 第三方声明

白描桌面版使用以下开源组件。版本固定在 `build.gradle.kts`。

| 组件 | 用途 | 许可证 |
| --- | --- | --- |
| Kotlin, kotlinx.coroutines, kotlinx.serialization | 语言、异步、JSON | Apache-2.0 |
| Compose Multiplatform Desktop (JetBrains) | 桌面 UI 与打包 | Apache-2.0 |
| Compose UI Test JUnit4 (JetBrains，仅测试) | 桌面 UI 自动化测试 | Apache-2.0 |
| OkHttp, Okio (Square) | HTTP 客户端与缓冲 | Apache-2.0 |
| Coil 3 (Coil Contributors) | 图片加载与磁盘/内存缓存 | Apache-2.0 |
| Jsoup (Jonathan Hedley) | HTML 解析 | MIT |
| sqlite-jdbc (Xerial) | 本地 SQLite 持久化 | Apache-2.0 |
| JNA / JNA Platform | Windows `SetThreadExecutionState`、网络计费状态与 WebDAV 凭据 DPAPI 加解密 | Apache-2.0 或 LGPL-2.1（按 Apache-2.0 使用） |
| JUnit 4, MockWebServer, okhttp-tls（测试） | 单元测试、HTTP 夹具与本地 HTTPS 测试证书 | EPL-1.0 / Apache-2.0 |
| Anchore SBOM Action / Syft (CI) | SPDX SBOM 生成（不随应用分发） | Apache-2.0 |

## 品牌字体

`src/main/resources/fonts/baimiao_serif.otf` 取自白描 Android 项目，基于 Noto Serif SC 2.003 的子集，按 SIL Open Font License 1.1 分发。许可证全文见 `licenses/OFL-BaimiaoSerif.txt`。

## 参考来源与预览源码

桌面端的领域模型、来源解析规则、章节排序、视觉令牌、阅读器进度条/缩放数学以及预览版来源（漫画社、再漫画、拷贝漫画、JMComic、演示书库）参考并改写自 `/home/admin/app/baimiao`（Android 版白描，MIT License）。桌面端重新实现了 JVM 数据层、UI 与桌面交互。

**预览版边界**：预览源码位于独立源码集 `src/preview`，仅在 `-Pbaimiao.edition=preview` 构建时编译并通过 ServiceLoader 提供；正式版（Release）编译期不包含这些类、资源、端点、密钥、Cookie 或 `jmimg://` 图片 fetcher，并由 CI 产物扫描验证。预览源为第三方站点的非官方公开页面/API 适配，仅供个人调试；相关站点、内容与商标归其各自权利人所有，公开发布或商用前应移除。JMComic 为成人内容源，仅预览版提供，选择前必须确认成年并自行遵守所在地区法律；演示书库为完全原创的虚构离线示例（12 张原创 WebP 资源），不含第三方作品。
