# 白描跨端同步方案（WebDAV 三表同步包）v1

> 状态：需求对齐并已回复 Android 端问题清单（A1–A10 / B1–B9，见 §10），可直接作为两端实现依据。
> 范围：仅定义跨端同步与同步文件的导入/导出约定；不包含离线下载、图片缓存同步。
> 参考：交易记录项目 `android-data-sync-operations.md` 的同步包结构、LWW 合并规则与操作布局。

## 1. 目标与非目标

### 1.1 目标

- 在桌面端（Windows）与 Android 端之间通过 **WebDAV 上的单个 JSON 文件**同步阅读数据。
- 提供三种 WebDAV 操作：
  1. **双向同步**：下载云端 → 与本地合并 → 上传合并结果。
  2. **上传云端**：用本地数据整体覆盖云端同步文件。
  3. **下载合并**：下载云端 → 与本地按 LWW 合并，不上传。
- 提供文件操作：
  - **导出备份**：把当前数据按同一同步包格式导出为 JSON 文件。
  - **导入合并**：从文件导入并 LWW 合并。
  - **覆盖导入**：覆盖前自动生成本地恢复快照，再清空并导入。
  - **清空本地同步数据**：只清空三张同步表，不删除云端、配置、下载与缓存。
- WebDAV 配置与账号密码只保存在本机；保存后后续操作自动复用，不需要重复输入。

### 1.2 非目标（v1 不做）

- 同步搜索记录、应用/阅读设置、主题、默认来源、窗口状态、下载并发/Wi-Fi 设置。
- 同步成人内容确认记录。
- 同步作品/章节缓存 `comic_cache`。
- 同步离线下载任务、下载页面文件、图片缓存。
- 同步 WebDAV 账号、密码或配置。
- 墓碑/删除传播（见第 4 节）。
- ETag/If-Match 并发保护、版本历史、云端文件轮转（见第 8 节）。
- 后台自动同步（启动时/修改后自动触发）；v1 由用户手动点击按钮触发。
- 客户端加密同步包（v1 为 HTTPS 上的明文 JSON）。
- 旧版桌面完整备份（`BackupEnvelope` v1）与手机端的互通；旧格式只由桌面端自行决定是否保留兼容导入。

## 2. 同步数据范围

只同步以下三张表：

| 同步表名 | 业务含义 | 主键（合并键） | LWW 时间列 |
| --- | --- | --- | --- |
| `bookshelf` | 书架收藏 | `(sourceId, mangaId)`，其中 `mangaId == comic.id` | `updatedAt` |
| `history` | 浏览/阅读历史（每部作品最近阅读位置） | `(sourceId, mangaId)` | `updatedAt` |
| `chapterProgress` | 每章阅读进度与已读状态 | `(sourceId, chapterId)` | `updatedAt` |

明确不进入同步包：

- 搜索记录 `search_history`（各端本地独立）
- `settings` / DataStore / `settings.json`
- 成人内容确认
- `downloads` / `downloads.db` / 下载文件 / 图片缓存
- `comic_cache`（作品与章节元数据缓存）
- WebDAV 配置与凭据

> 来源 ID 两端已统一：`dongman`、`mangadex`、`manhuashe`、`zaimanhua`、`copymanga`、`jmcomic`、`demo`。同步直接使用各来源的 `mangaId` / `chapterId` 字符串；实现时需保证两端解析出的作品/章节 ID 一致。
> 预览源记录（如 `manhuashe`/`jmcomic`）按普通记录同步；未安装预览源的一端保留数据但不要求能打开对应来源。

## 3. 同步包 JSON 格式（`baimiao-sync` v1）

### 3.1 信封结构

```json
{
  "format": "baimiao-sync",
  "formatVersion": 1,
  "source": "windows",
  "exportedAt": 1766123456789,
  "tables": {
    "bookshelf": [],
    "history": [],
    "chapterProgress": []
  },
  "summary": {
    "bookshelf": 0,
    "history": 0,
    "chapterProgress": 0
  }
}
```

字段约定（与 Android 端问题清单 A6–A10 对齐）：

- `format`：固定字符串 `"baimiao-sync"`。
- `formatVersion`：整数，当前固定为 `1`。缺失或非 `1` 必须拒绝；遇到更高版本提示“同步文件来自更新版本的应用，请先升级”，不得覆盖本地或云端。
- `source`：写入端固定输出 `"windows"`（桌面端）或 `"android"`（手机端）；读取端接受任意非空字符串（仅用于展示/日志，不参与合并且不得因未知平台拒绝）。
- `exportedAt`：非负整数（Unix 毫秒）；写入端始终输出；读取端允许缺失，缺失时不参与任何比较或合并。
- `tables`：**必须存在且为对象**；`bookshelf`、`history`、`chapterProgress` 三张表缺失时按空数组处理；如果某张表存在但不是数组，则整包无效并拒绝；未知 table 键忽略。
- `summary`：仅作信息展示；即使缺失、字段缺失或类型错误也不拒绝，读取端以实际 `tables` 数组重新统计。
- 未知字段忽略。
- 同一表内出现重复主键：**先完成整包所有记录的结构校验**，再按出现顺序后者覆盖前者；写入端禁止生成重复主键。
- **导出排序**：写入端按主键升序排序（`bookshelf`/`history` 按 `(sourceId, mangaId)`，`chapterProgress` 按 `(sourceId, chapterId)`，字符串 Unicode 码点序），保证同一数据生成稳定 JSON。
- **大小上限**：原始 UTF-8 JSON 字节数上限 **32 MiB**；超过时直接拒绝且不改本地/云端（先检查 `Content-Length`/文件长度，解析时也使用有界读取）。

### 3.2 时间戳与 JSON 类型

**统一使用 Unix 纪元毫秒（JSON 整数，UTC）**，两端现有数据库的 `updatedAt` / `addedAt` / `createdAt` 均已是该格式，可直接比较，无需 ISO-8601 转换。

- 所有 `updatedAt` / `addedAt` / `exportedAt`（如存在）必须为非负 JSON 整数；禁止字符串、小数、布尔值、负数。
- 缺失或非法时间戳的记录视为无效包，整包拒绝，不做部分导入。
- 排序与 LWW 比较均为数值比较，不使用字符串字典序。
- `chapterNumber`：字符串或 `null`。
- `year`、`followedCount`、`comic.updatedAt`：整数或 `null`；若为非 `null` 的 `comic.updatedAt` 必须是非负整数。
- 布尔字段只接受 JSON `true/false`，不接受 `0/1` 或字符串。

### 3.3 `bookshelf` 记录

```json
{
  "comic": {
    "sourceId": "dongman",
    "id": "12345",
    "title": "示例作品",
    "altTitle": null,
    "description": "简介",
    "coverUrl": "https://...",
    "author": "作者",
    "artist": null,
    "status": "ongoing",
    "contentRating": "safe",
    "tags": ["奇幻", "冒险"],
    "year": 2024,
    "originalLanguage": "zh",
    "availableLanguages": ["zh"],
    "latestChapter": "第 10 话",
    "followedCount": null,
    "updatedAt": 1766000000000
  },
  "addedAt": 1766000000000,
  "updatedAt": 1766100000000
}
```

- 主键：`(comic.sourceId, comic.id)`；`comic.sourceId`、`comic.id` 必须为非空字符串。
- **必填字段**：外层 `comic`（对象）、`addedAt`（非负整数）、`updatedAt`（非负整数）；`comic` 内 `sourceId`、`id`、`title`（字符串）、`status`、`contentRating`。
- **可选字段/默认值**（缺失或 `null` 时使用默认值；字段存在但类型不对时整包拒绝）：
  - `comic.altTitle`、`comic.description`、`comic.coverUrl`、`comic.author`、`comic.artist`、`comic.originalLanguage`、`comic.latestChapter`：字符串或 `null`，默认 `null`；
  - `comic.year`、`comic.followedCount`、`comic.updatedAt`：整数或 `null`，默认 `null`；
  - `comic.tags`、`comic.availableLanguages`：字符串数组，默认 `[]`。
- 外层 `addedAt` / `updatedAt` 是**书架收藏记录**的时间戳，LWW 使用外层 `updatedAt`。
- `comic.updatedAt` 是来源网站的元数据更新时间（可空）；**不是** LWW 冲突字段。
- 枚举值统一使用 wire string（**严格匹配，收到未知值整包拒绝，不降级为 `unknown/safe`**）：
  - `status`：`ongoing | completed | hiatus | cancelled | unknown`
  - `contentRating`：`safe | suggestive | erotica | pornographic`
- 手机端 `LibraryEntity` 映射：`mangaId -> comic.id`，`status`/`contentRating` 已是 wire string；`tags`/`availableLanguages` 为字符串数组；`mangaTitle`/`coverUrl` 等一一对应。Android 没有 `followedCount` 与 `comic.updatedAt`：导出固定写 `null`，导入忽略这两个字段、不报错；桌面端导出可带真实值。若 Android 记录因更新 `updatedAt` 胜出并再次导出，这两个字段会变为 `null`（接受的字段差异）。
- 桌面端 `BookshelfRecord` 直接对应外层 `comic` + `addedAt` + `updatedAt`；导出时需把内部枚举名转换为上述 wire string，导入时反向转换。

### 3.4 `history` 记录

```json
{
  "sourceId": "dongman",
  "mangaId": "12345",
  "comicTitle": "示例作品",
  "comicAuthor": "作者",
  "comicCoverUrl": "https://...",
  "comicDescription": "简介",
  "comicStatus": "ongoing",
  "comicTags": ["奇幻"],
  "chapterId": "98765",
  "chapterTitle": "第 10 话",
  "chapterNumber": "10",
  "chapterIndex": 9,
  "pageIndex": 3,
  "pageCount": 20,
  "verticalOffset": 1200,
  "updatedAt": 1766100000000
}
```

- 主键：`(sourceId, mangaId)`；`sourceId`、`mangaId`、`chapterId` 必须为非空字符串。
- **必填字段**：`sourceId`、`mangaId`、`comicTitle`、`chapterId`、`chapterTitle`（字符串）、`pageIndex`、`pageCount`、`updatedAt`（非负整数，且 `pageIndex < pageCount` 当 `pageCount > 0`，否则 `pageIndex == 0`）。
- **可选字段/默认值**（缺失或 `null` 时使用默认值；存在但类型错误时整包拒绝）：
  - `comicAuthor`、`comicCoverUrl`、`comicDescription`：字符串或 `null`，默认 `null`；
  - `comicStatus`：合法 wire string（`ongoing | completed | hiatus | cancelled | unknown`），默认 `"unknown"`；存在但非法时整包拒绝；
  - `comicTags`：字符串数组，默认 `[]`；
  - `chapterNumber`：字符串或 `null`，默认 `null`；
  - `chapterIndex`、`verticalOffset`：非负整数，默认 `0`。
- 字段名映射：Android `mangaTitle -> comicTitle`、`coverUrl -> comicCoverUrl`。Android `HistoryEntity` 不包含 `comicAuthor`、`comicDescription`、`comicStatus`、`comicTags`、`chapterIndex`、`verticalOffset`：
  - 导出时缺失字段填上述默认值；
  - 导入时忽略 Android 存储不了的字段（不报错、不拒绝）；若 Android 记录因更新 `updatedAt` 胜出并再次导出，这些字段会回退为默认值，属于接受的跨端字段差异。
- 冲突时整条记录覆盖，不做字段级合并。

### 3.5 `chapterProgress` 记录

```json
{
  "sourceId": "dongman",
  "chapterId": "98765",
  "mangaId": "12345",
  "mangaTitle": "示例作品",
  "chapterTitle": "第 10 话",
  "pageIndex": 3,
  "pageCount": 20,
  "verticalOffset": 1200,
  "completed": false,
  "markedRead": false,
  "updatedAt": 1766100000000
}
```

- 主键：`(sourceId, chapterId)`；`sourceId`、`chapterId`、`mangaId` 必须为非空字符串。
- **必填字段**：`sourceId`、`chapterId`、`mangaId`、`mangaTitle`、`chapterTitle`（字符串，允许空串 `""`）、`pageIndex`、`pageCount`、`completed`（布尔）、`updatedAt`（非负整数，且 `pageIndex < pageCount` 当 `pageCount > 0`，否则 `pageIndex == 0`）。
- **可选字段/默认值**（缺失或 `null` 时使用默认值；存在但类型错误时整包拒绝）：
  - `verticalOffset`：非负整数，默认 `0`；
  - `markedRead`：布尔，默认 `false`。
- 字段映射：
  - 手机端没有 `verticalOffset`、`markedRead`：导出固定写 `0` / `false`；导入忽略这两个字段（能扩展数据库则保留）。桌面端必须将缺失或 `0/false` 视为合法记录。
  - 桌面端不持久化 `mangaTitle`、`chapterTitle`：导出时必须输出字符串字段（尽力从 `comic_cache` / 历史记录补齐，缺失填 `""`）；导入时忽略这两个字段。手机端导入时接受空串 `""`（可在空串时保留本地已有标题，但不作为拒绝条件）。
  - `completed` 表示读完；`markedRead` 表示手动标记已读；各端按自身语义保留，不把 `markedRead` 擅自转为 `completed`。
- 冲突时整条记录覆盖，不做字段级合并；若 Android 记录因更新 `updatedAt` 胜出并再次导出，`verticalOffset`/`markedRead` 会回退为 `0/false`，属于接受的跨端字段差异。

### 3.6 校验要求

读取同步包时先完成全部校验（包括所有表的所有记录的结构与枚举值），再进入事务合并；任何错误都不能修改本地数据或上传云端：

- `format == "baimiao-sync"` 且 `formatVersion == 1`；`source` 为非空字符串；`exportedAt` 如存在则为非负整数；
- `tables` 必须存在且为对象；三张表缺失按空数组处理，存在则必须是数组；`summary` 忽略；
- 每条记录必要字段存在且类型正确，可选字段若存在类型必须正确；
- 主键字符串非空；
- 所有枚举字段（`status`、`contentRating`、可选的 `comicStatus`）必须匹配合法 wire string；未知值**整包拒绝**，不静默降级；
- 所有时间戳为非负 JSON 整数（不允许字符串、小数、布尔、负数）；
- `pageIndex >= 0`、`pageCount >= 0`、`verticalOffset >= 0`、`chapterIndex >= 0`；
- `pageCount > 0` 时 `pageIndex < pageCount`；`pageCount == 0` 时允许 `pageIndex == 0`；
- 数组字段（`tags`、`availableLanguages`、`comicTags`）元素为字符串；
- 原始 UTF-8 JSON 大小上限 **32 MiB**，超出时给出可读错误，不尝试解析；
- 同一表重复主键在校验结构后按出现顺序后者覆盖前者（写入端禁止重复主键）。

## 4. 冲突合并规则（LWW）

所有导入/下载/双向同步共用同一套规则，与参考文档一致：

1. 按主键在目标表中查找对应记录；
2. 目标不存在 → **插入云端/包内记录**；
3. 目标存在且**来源记录 `updatedAt` 严格大于本地 `updatedAt`** → 用来源记录整条覆盖（`REPLACE`）；
4. 否则（来源更旧、相等、或本地更新）→ **跳过，本地胜出**（平局本地保留）；
5. 不做字段级合并，不做版本向量，不做删除比较。

合并伪代码：

```text
for each table in [bookshelf, history, chapterProgress]:
    localMap = load local rows keyed by primary key
    for row in package.rows(table):
        key = primaryKey(row)
        current = localMap[key]
        if current == null:
            insert(row)
        else if row.updatedAt > current.updatedAt:
            replace(row)
        else:
            keep(current)
```

### 4.1 删除行为（与参考文档一致）

- 本地删除书架、删除/隐藏历史、清空历史或清空进度都是**本地物理删除**，不会产生同步包记录或墓碑。
- 因此双向同步/下载合并时，云端仍存在的旧记录会被重新导入（“复活”）。
- “上传云端”会用本地全量覆盖云端，云端独有记录会被抹掉；但其他旧设备再次同步时仍可能把旧记录带回。
- 这是 v1 明确接受的行为；后续若需要删除传播再增加墓碑/集合清空时间并升级格式版本。

## 5. WebDAV 约定

### 5.1 配置项

| 配置 | 默认值/说明 |
| --- | --- |
| WebDAV 地址 `serverUrl` | 例如 `https://dav.example.com/remote.php/dav/files/username/`；必须以 `/` 结尾规范化 |
| 用户名 | Basic Auth 用户名 |
| 密码/应用专用密码 | 仅本机保存，界面掩码显示 |
| 远程目录 `remoteDir` | 默认 `Baimiao`（位于 `serverUrl` 下，可配置） |
| 文件名 `fileName` | 默认 `baimiao-sync.json` |

WebDAV 配置卡提供“保存配置”和“测试连接”：

- 保存后 URL/用户名/密码/目录/文件名持久化在本机；之后点击任何同步/上传按钮都直接使用已保存凭据，不再要求输入密码。
- 提供“测试连接”：只对规范化后的 `serverUrl` 发起 `OPTIONS` 请求（若返回 `405/501` 可退回 `PROPFIND` + `Depth: 0`）验证认证与可达性；**测试连接不会创建 `remoteDir`**。`200..299`（含 `207`）视为成功；`401/403` 提示账号密码或应用密码/权限错误；其他状态提示可读网络/服务端错误。真正写入前才递归 `MKCOL remoteDir`。
- 凭据不得进入同步包、导出文件、日志、错误提示或崩溃信息。

### 5.2 认证、地址规范化与传输

- 使用 **HTTPS + HTTP Basic Auth**；**硬性拒绝非 `https://` 地址**（给可读提示），不做“仅警告继续”。
- **地址规范化**（两端使用同一算法）：
  - `serverUrl`：trim 空白；必须能以 `https://` 解析且 host 非空；拒绝带 query、fragment、userinfo 的地址；保留路径前缀，路径末尾缺少 `/` 时补 `/`；
  - `remoteDir`：去掉首尾 `/`；允许为空（表示 `serverUrl` 根目录）；按 `/` 分段，拒绝空段、`.`、`..`、`\` 或控制字符；
  - `fileName`：非空字符串；拒绝等于 `.`、包含 `..`、包含 `/`、`\` 或控制字符；
  - 拼接请求 URL 时对每个 `remoteDir` 段和 `fileName` 按 UTF-8 做 URL 路径编码（不重复编码 `serverUrl` 已有的路径前缀）。
- **重定向**：不自动跟随任何 3xx；收到 3xx 直接报可读错误并提示用户修正 `serverUrl`，绝不把 `Authorization` 头转发到其他地址。
- 请求头：`Accept: application/json`；`PUT` 时 `Content-Type: application/json; charset=utf-8`。
- 建议超时：连接 15s、读取 30s、写入 60s。
- 统一可读错误类别（无需机器可读错误码）：认证失败（401）、权限不足（403）、找不到（404）、网络超时/连接失败、服务端错误（5xx）、响应/JSON 格式错误、同步包版本过新、HTTPS/地址校验失败。

### 5.3 自动建目录（递归 MKCOL）

v1 需要自动创建 `remoteDir`（含多级目录），不要求用户提前手建；**测试连接不建目录**：

1. 将 `remoteDir` 按 `/` 分段（空目录直接跳过）；
2. 从 `serverUrl` 开始逐级 `MKCOL` 每个目录；
3. 某级返回 `201 Created` → 创建成功继续；
4. 返回 `405 Method Not Allowed`（多数 WebDAV 服务对已存在目录返回）→ 视为已存在继续；
5. 返回 `409 Conflict`（父目录不存在）→ 先递归创建父目录后重试当前级；
6. `401/403` 直接报认证/权限错误；其他状态按可读错误提示；
7. 所有需要写入的操作（`双向同步` 的 PUT 阶段、`上传云端`）在 PUT 前确保目录存在。

### 5.4 文件操作

- **GET** `serverUrl + remoteDir + "/" + fileName`：
  - `200`：读取 JSON 并校验；
  - `404`：云端暂无同步文件；
  - 其他状态：失败，不改本地、不覆盖云端。
- **PUT** 同一路径：
  - 写完整 JSON 文本；
  - `200/201/204` 视为成功；其他状态失败并保留可读错误；
  - PUT 前必须按 §5.3 递归 `MKCOL`（201 成功、405 已存在、409 建父后重试）。
- 不使用 WebDAV `DELETE`（v1 无图片/远端附属文件）。
- **v1 不发送 `If-Match`/ETag**（与参考文档一致）：两台设备同时写入时后上传者整份覆盖云端，先传方改动可能丢失；该限制在文档和 UI 提示中明确，后续版本再增强并发保护。

## 6. 三项 WebDAV 操作规范

### 6.1 双向同步（`synchronize`）

1. `GET` 云端同步包；
   - `404`：记 `created = true`，把云端视为空包继续；其他 GET 错误直接失败；
   - 成功：先完成格式校验，校验失败直接失败（不改本地、不 PUT）。
2. 调用 LWW 合并（`replace = false`）把云端三表合并进本地；本地独有记录保留；单事务写入，失败回滚。
   - 如果合并提交成功但后续步骤失败：**保留已合并的本地数据，不回滚**；提示明确写出“本地已合并，但上传云端失败，可重试‘上传云端’或再次同步”。
3. 从本地导出合并后的完整同步包 `finalText`（三表全量）。
4. 确保远端目录存在（递归 MKCOL）。
5. `PUT finalText` 整份覆盖云端同步包；成功状态码 `200/201/204`。
6. 返回提示，例如：
   - 首次创建：“同步完成，已创建云端文件：书架 X，历史 Y，进度 Z”
   - 已有文件：“同步完成：书架 X，历史 Y，进度 Z”

正常结果：本地与云端都收敛为按主键的并集（LWW 后）；删除不传播（见第 4.1 节）。

### 6.2 上传云端（`upload`）

1. 直接从本地导出三表全量同步包 `finalText`（不需要先 GET/合并云端）；
2. 确保远端目录存在；
3. `PUT finalText` 整份覆盖云端同步文件；首次使用自动创建目录和文件；
4. 返回提示：“上传完成：书架 X，历史 Y，进度 Z”（或“云端文件不存在，已创建：…”）。

注意：这是破坏性操作，本地没有的云端记录会从云端消失；UI 必须先二次确认。

### 6.3 下载合并（`downloadMerge`）

1. `GET` 云端同步包；
   - `404`：视为错误/提示“云端尚无同步文件，未改动本地”，不修改本地；
   - 其他错误：失败；
   - 成功：完成格式校验。
2. 用 LWW 规则合并进本地（`replace = false`）：云端严格更新才覆盖，平局本地胜；本地独有记录保留；云端被删记录本地不知道。
3. **不上传、不回写云端**。
4. 返回提示：“下载合并完成：书架 X，历史 Y，进度 Z”。

## 7. 文件导入/导出操作规范

导出文件和云端同步文件使用**同一份 `baimiao-sync` v1 JSON**。

### 7.1 导出备份

- 系统保存文件对话框，默认文件名建议 `baimiao-sync-YYYYMMDD-HHmm.json`；
- 内容为当前本地三表全量同步包；
- 不包含搜索记录、设置、下载、缓存、WebDAV 配置/密码；
- 写入采用临时文件 + 原子替换（桌面端）或应用文件流安全写入（Android）；
- 成功提示“导出完成：书架 X，历史 Y，进度 Z”。

### 7.2 导入合并

- 系统选择文件对话框，读取 UTF-8 JSON；
- 完整校验后调用 LWW 合并（`replace = false`）写入本地单事务；不修改云端；
- 文件无效/版本不支持/解析失败时不改动本地数据；
- 提示“导入完成：书架 X，历史 Y，进度 Z”。

### 7.3 覆盖导入

- UI 先二次确认，例如：
  > “覆盖导入会清空本机书架、历史和阅读进度，再按文件内容导入。确定继续？”
- 确认后步骤：
  1. 先把当前本地三张同步表导出为**本地恢复快照**（与 `baimiao-sync` v1 同格式）写入应用数据目录 `recovery/latest.json`；旧的 `latest.json` 滚动到 `previous.json`（只保留最近两份）。写入和轮换必须原子且先确认成功：任何一步失败（包括 `previous.json` 轮换/覆盖失败）都中止整个覆盖导入，不修改当前数据；
  2. 在单事务中清空 `bookshelf`、`history`、`chapterProgress` 三张表；
  3. 按文件内容原样导入三张表（保留主键与时间戳）；
  4. 结构校验失败或事务内任何失败都回滚，不改动当前数据；不影响云端；
  5. 提示“覆盖导入完成：书架 X，历史 Y，进度 Z”。
- 覆盖导入不影响：搜索记录、设置、离线下载、图片缓存、`comic_cache`、WebDAV 配置、云端文件、恢复快照。
- 恢复快照与同步文件同格式，需要时可手工通过“导入合并/覆盖导入”恢复；位置：
  - 桌面端：`%APPDATA%\Baimiao\recovery\latest.json` / `previous.json`
  - Android：应用私有目录 `filesDir/recovery/latest.json` / `previous.json`

### 7.4 清空本地同步数据

- 独立于现有“清空历史/清除阅读记录与进度/清除搜索记录”等入口，放在同步页“更多操作”中，只清除三张同步表。
- UI 二次确认，例如：
  > “将清空本机书架、历史和阅读进度（不影响搜索记录、设置、离线下载、缓存和云端文件）。之后若执行上传云端，云端三表会被空数据覆盖；若执行双向同步，云端旧记录会重新导入本机。确定继续？”
- 单事务清空三张同步表；不删除 `comic_cache`、搜索记录、设置、下载、图片缓存、WebDAV 配置、云端同步文件、`recovery/` 快照。
- 现有各端本地清除历史/进度/搜索记录的操作保持原行为不变；v1 下这些删除不产生墓碑，云端旧记录之后可能被重新导入。清空三表后若用户再点“双向同步”：云端旧记录会按 LWW 被重新导入（复活）；若点“上传云端”：云端被空三表覆盖。行为与参考文档一致，需在 UI 明确提示。

## 8. 本地凭据与并发限制

- WebDAV 账号密码只保存本机：
  - 桌面端：Windows Credential Manager 或 DPAPI 加密后存本地；不得写入 `settings.json` 明文、备份文件、同步包或日志；
  - Android：应用私有存储/`EncryptedSharedPreferences` 优先；不得放入同步包或导出文件。
- 保存后凭据长期有效，后续同步操作无需再次输入；如认证失败（401/403）提示重新检查/编辑配置，不自动清空云端或本地数据。
- v1 无 ETag/并发锁：多设备同时同步可能出现后写覆盖先写；建议用户避免同时操作，后续版本可加 `If-Match`。
- `synchronize` 的部分失败语义：本地合并事务成功后若 PUT 失败或目录创建失败，本地保留已合并结果，不回滚；错误提示需说明“本地已合并，但上传云端失败，可重试上传云端或再次同步”。
- 网络/格式错误均为可读中文提示，不需要机器可读错误码；错误信息和日志不得包含密码或 `Authorization` 头。

## 9. 平台实现对照

### 9.1 桌面端（Windows）

- 现有库：
  - `LibraryRepository.exportSnapshot()` 现有 `LibrarySnapshot` 含 `bookshelf/history/progress/comicCache/searchHistory`；同步导出/导入只取前三项并转换为本协议字段。
  - 现有 `BackupService` 旧版完整备份不是本协议；若保留导入入口需与新的三表导入区分文案。新导出统一输出 `baimiao-sync` 三表包。
- 需要新增/调整：
  - WebDAV 设置与凭据本地保存、测试连接；
  - WebDAV 客户端（GET/PUT/递归 MKCOL/Basic Auth；无 ETag）；
  - `SyncPackage` 序列化、校验、LWW 合并、覆盖导入前 recovery 快照；
  - 设置页/同步页 UI 与确认文案、进度/错误提示；
  - 三表变更后本地导出能反映最新数据。

### 9.2 Android 端

- 现有 Room `baimiao.db` 表：
  - `library` → `bookshelf`（`mangaId -> comic.id`；`status`/`contentRating` 保持 wire string；`followedCount`/`comic.updatedAt` 导出固定 `null`，导入忽略）
  - `history` → `history`（`mangaTitle -> comicTitle`、`coverUrl -> comicCoverUrl`；缺失字段按 §3.4 默认值导出，导入忽略 Android 存储不了的字段）
  - `chapter_progress` → `chapterProgress`（`verticalOffset/markedRead` 导出固定 `0/false`，导入忽略或扩展保留；`mangaTitle/chapterTitle` 必须导出字符串）
  - 不导出 `downloads`、`search_history`；不导出 DataStore 与成人确认。
- 枚举严格校验：Android 导入时遇到非法 `status`/`contentRating`/`comicStatus` 必须整包拒绝，不静默降级。
- 需要新增：WebDAV 设置/凭据本地保存、WebDAV 客户端（自动 MKCOL、不跟随 3xx、仅 HTTPS）、同步包读写校验/LWW 合并、recovery 快照、同步页 UI。
- 现有本地清空历史/进度操作保留；同步页的“清空本地同步数据”是独立入口，只清三表。
- Android 端实现后应能直接读写桌面端导出的 `baimiao-sync` JSON，并可在同一 WebDAV 文件上与桌面端互相同步。

## 10. 与 Android 端问题清单（A1–A10 / B1–B9）的对齐结论

- **A1** 同意：Android 导出 `followedCount=null`、`comic.updatedAt=null`，导入忽略；桌面端可带真实值；Android 胜出后回退 `null` 为可接受字段差异。
- **A2** 同意：缺失字段按 §3.4 默认值；`mangaTitle -> comicTitle`、`coverUrl -> comicCoverUrl`；Android 胜出后字段回退默认值。
- **A3** 同意：Android 导出 `verticalOffset=0`、`markedRead=false`，导入忽略；桌面端接受缺失或 `0/false`；`completed` 与 `markedRead` 不互转。
- **A4** 同意：`status`/`contentRating`（及可选的 `comicStatus`）收到未知枚举值整包拒绝，不降级。
- **A5** 同意并明确：按 §3.3–§3.5 的必填/可选字段表校验；`chapterProgress.mangaTitle/chapterTitle` 必填但允许空串 `""`（桌面端尽力补齐，缺失写空串；Android 导入接受空串，可保留本地已有标题）。
- **A6** 同意：`chapterNumber` 为字符串或 `null`；`year`/`followedCount`/`comic.updatedAt` 为整数或 `null`；所有时间戳为非负 JSON 整数，不允许字符串/小数/负数。
- **A7** 同意：`tables` 必须存在且为对象；单表缺失按空数组处理，存在但不是数组则整包拒绝；`summary` 缺失/错误类型均忽略。
- **A8** 同意：先校验全部记录结构，再对同表重复主键按出现顺序后者覆盖前者；写入端禁止重复主键；导出按主键升序稳定排序。
- **A9** 同意：`source` 写入 `"windows"`/`"android"`，读取接受任意非空字符串；`exportedAt` 允许缺失，存在时必须是非负整数；写入端始终输出两者。
- **A10** 同意：原始 UTF-8 JSON 大小统一上限 **32 MiB**，超出拒绝且不改本地/云端。
- **B1** 同意：硬性要求 `https://`，拒绝 `http://`，不做仅警告继续。
- **B2** 同意：`serverUrl` 补尾 `/` 并保留路径前缀，拒绝 query/fragment/userinfo；`remoteDir` 去首尾 `/`，拒绝空段/`.`/`..`/`\`/控制字符；`fileName` 拒绝 `.`/`..`/`/`/`\`/控制字符；路径段 UTF-8 URL 编码后再拼接。
- **B3** 同意：测试连接仅对规范化 `serverUrl` 发 `OPTIONS`（405/501 时可退回 `PROPFIND Depth: 0`），2xx/207 成功，401/403 认证/权限错误，不创建目录；写入前才递归 `MKCOL`。
- **B4** 同意：不跟随任何 3xx；3xx 返回可读错误提示修正地址，绝不将 `Authorization` 转发到其他主机。
- **B5** 同意：`synchronize` 本地合并提交成功后 PUT 失败不回滚，保留已合并本地数据，并提示可重试“上传云端”或再次同步。
- **B6** 同意：PUT 成功码 `200/201/204`；PUT 前递归 `MKCOL`（201 成功、405 已存在、409 建父后重试）；v1 不发送 ETag/`If-Match`。
- **B7** 同意：统一可读错误类别（401 认证、403 权限、404 找不到、网络超时/连接失败、5xx 服务端、响应/JSON 格式错误、版本过新），不需要机器可读错误码；凭据不进入日志/错误。
- **B8** 同意：恢复快照使用同一 `baimiao-sync` v1 格式，路径为桌面 `%APPDATA%/Baimiao/recovery/latest.json`/`previous.json`、Android `filesDir/recovery/latest.json`/`previous.json`；轮换（含 `previous.json` 写入/覆盖）或新快照写入任一步失败都中止覆盖导入，不修改当前数据。
- **B9** 同意：现有本地清空历史/进度/搜索入口保持不变；另设独立「清空本地同步数据」入口，只清三张同步表，行为和风险提示按 §7.4。

## 11. 验收测试清单

- 同步包序列化/反序列化：三表完整往返；未知字段忽略；枚举 wire string 正确；导出按主键升序稳定排序；`source` 任意非空字符串、`exportedAt` 缺失/存在均可接受（存在时必须非负整数）。
- 校验：缺字段、类型错误、非法枚举值、非法时间戳（字符串/小数/负数/布尔）、非法页码、空主键、未知 `formatVersion`、`tables` 非对象、单表非数组、缺失表按空数组处理、`summary` 错误类型忽略、同表重复主键后者胜出、`tables` 32 MiB 超限，均在整包校验阶段失败且不修改本地数据。
- 校验细节：`bookshelf.comic` 必填字段缺失、`chapterProgress` 必填 `mangaTitle/chapterTitle` 缺失或非字符串、`history` 缺必填字段均拒绝；可选字段缺失/`null` 使用约定默认值；`verticalOffset/markedRead` 缺失或 `0/false` 合法。
- LWW 合并：
  - 云端/文件独有记录插入；
  - 来源 `updatedAt` 严格大于本地 → 覆盖；
  - 相等或更旧 → 本地保留；
  - 三张表独立按主键合并，无字段级合并。
- 双向同步：云端 404 首次创建；正常 GET→合并→PUT；GET/解析/网络失败不 PUT、不改本地；合并后导出再 PUT；本地/云端并集一致（删除不传播符合 v1 规则）；合并提交后 PUT 失败保留本地合并结果并提示可重试上传。
- 上传云端：直接 PUT 覆盖；本地不存在的云端记录被删除；自动创建多级目录（201/405/409 处理）；PUT 返回 200/201/204 成功。
- 下载合并：GET→本地合并、不 PUT；404 不修改本地并提示。
- WebDAV 配置/网络：非 HTTPS 地址硬拒绝；`serverUrl`/`remoteDir`/`fileName` 规范化与非法路径拒绝；不跟随 3xx；测试连接仅 OPTIONS/PROPFIND（不 MKCOL）；409 递归建父目录；v1 不发送 If-Match/ETag。
- 导出/导入合并：同一文件往返；导入失败不改本地；不包含搜索/设置/下载；导入后主键/时间戳保留。
- 覆盖导入：确认提示；先原子写 recovery `latest.json` 并将旧 `latest` 轮换为 `previous.json`（同 `baimiao-sync` v1 格式）；轮换或写入任一步失败中止导入且不改本地；清空三表后按原主键导入；事务失败回滚；不影响搜索/设置/下载/云端。
- 清空本地同步数据：独立入口且只清三表；后续上传/双向覆盖云端空三表符合提示；不删除配置/云端/缓存/搜索/下载/recovery；现有本地清空历史/进度/搜索入口行为不变。
- 凭据：保存后重启应用无需重新输入；凭据不出现在同步包/导出/日志/错误；错误密码得到可读认证失败提示。
- 跨端互通：桌面端导出文件/WebDAV 文件 → Android 导入合并；Android 导出/上传 → 桌面端下载合并/双向同步；两端导出的文件名与路径编码一致。
- 来源 ID/章节 ID 一致性：对官方源（咚漫、MangaDex）和预览源至少各取一条书架/历史/进度做两端往返验证。
