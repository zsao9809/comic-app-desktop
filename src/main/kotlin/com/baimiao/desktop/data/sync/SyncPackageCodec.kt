package com.baimiao.desktop.data.sync

import java.math.BigInteger
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Strict `baimiao-sync` v1 encoder/decoder (protocol §3).
 *
 * Decoding is performed manually over [JsonElement] trees so no default-value coercion, lenient
 * number parsing, boolean/string coercion or enum fallback can let a malformed package reach a
 * merge. Encoding always writes the full envelope and all optional record fields, sorted by
 * primary key in Unicode code point order, with `summary` recomputed from the actual tables.
 */
class SyncPackageCodec {

    fun encode(pkg: SyncPackage): String {
        SyncModelValidator.validatePackageForWrite(pkg)
        val sortedTables = SyncTables(
            bookshelf = pkg.tables.bookshelf.sortedWith { a, b ->
                compareSyncKeys(a.comic.sourceId, a.comic.id, b.comic.sourceId, b.comic.id)
            },
            history = pkg.tables.history.sortedWith { a, b ->
                compareSyncKeys(a.sourceId, a.mangaId, b.sourceId, b.mangaId)
            },
            chapterProgress = pkg.tables.chapterProgress.sortedWith { a, b ->
                compareSyncKeys(a.sourceId, a.chapterId, b.sourceId, b.chapterId)
            },
        )
        val exportedAt = pkg.exportedAt ?: System.currentTimeMillis()
        if (exportedAt < 0L) throw SyncException("同步包无效：exportedAt 不能为负数")
        val root = buildJsonObject {
            put("format", SYNC_FORMAT)
            put("formatVersion", SYNC_FORMAT_VERSION)
            put("source", pkg.source)
            put("exportedAt", exportedAt)
            putJsonObject("tables") {
                put("bookshelf", JsonArray(sortedTables.bookshelf.map(::encodeBookshelf)))
                put("history", JsonArray(sortedTables.history.map(::encodeHistory)))
                put("chapterProgress", JsonArray(sortedTables.chapterProgress.map(::encodeProgress)))
            }
            putJsonObject("summary") {
                put("bookshelf", sortedTables.bookshelf.size)
                put("history", sortedTables.history.size)
                put("chapterProgress", sortedTables.chapterProgress.size)
            }
        }
        val text = root.toString()
        if (text.toByteArray(Charsets.UTF_8).size.toLong() > MAX_SYNC_BYTES) throw tooLarge()
        return text
    }

    fun decode(text: String): SyncPackage {
        if (text.length.toLong() > MAX_SYNC_BYTES) throw tooLarge()
        if (text.toByteArray(Charsets.UTF_8).size.toLong() > MAX_SYNC_BYTES) throw tooLarge()
        rejectExcessiveNesting(text)
        val rootElement = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            throw SyncException("同步文件格式错误：不是有效的 JSON", e)
        } catch (e: IllegalArgumentException) {
            throw SyncException("同步文件格式错误：不是有效的 JSON", e)
        } catch (e: StackOverflowError) {
            throw SyncException("同步文件格式错误：JSON 嵌套层级过深", e)
        }
        val root = rootElement as? JsonObject ?: fail("顶层必须是 JSON 对象")

        val formatElement = root["format"] ?: fail("缺少 format")
        val format = formatElement.strictStringOrNull()
        if (format != SYNC_FORMAT) fail("format 必须为 \"$SYNC_FORMAT\"")

        val versionElement = root["formatVersion"] ?: fail("缺少 formatVersion")
        val version = versionElement.strictIntegerBigIntegerOrNull() ?: fail("formatVersion 必须是整数")
        if (version > BigInteger.ONE) throw SyncException("同步文件来自更新版本的应用，请先升级。")
        if (version != BigInteger.ONE) fail("不支持的 formatVersion：$version")

        val source = root.requiredNonBlankString("source", "同步包")
        val exportedAt = if (!root.containsKey("exportedAt")) {
            null
        } else {
            root.getValue("exportedAt").longValue("exportedAt", nonNegative = true)
        }

        val tablesElement = root["tables"] ?: fail("缺少 tables")
        val tablesObject = tablesElement as? JsonObject ?: fail("tables 必须是 JSON 对象")

        val bookshelfArray = tableArray(tablesObject, "bookshelf")
        val historyArray = tableArray(tablesObject, "history")
        val chapterProgressArray = tableArray(tablesObject, "chapterProgress")

        // Validate every record in every table before resolving duplicate primary keys.
        val bookshelf = bookshelfArray.mapIndexed { index, element ->
            parseBookshelf(element, "tables.bookshelf[$index]")
        }
        val history = historyArray.mapIndexed { index, element ->
            parseHistory(element, "tables.history[$index]")
        }
        val chapterProgress = chapterProgressArray.mapIndexed { index, element ->
            parseProgress(element, "tables.chapterProgress[$index]")
        }

        val dedupedTables = SyncTables(
            bookshelf = dedupeLastWins(bookshelf) { it.comic.sourceId to it.comic.id },
            history = dedupeLastWins(history) { it.sourceId to it.mangaId },
            chapterProgress = dedupeLastWins(chapterProgress) { it.sourceId to it.chapterId },
        )
        return SyncPackage(
            format = SYNC_FORMAT,
            formatVersion = SYNC_FORMAT_VERSION,
            source = source,
            exportedAt = exportedAt,
            tables = dedupedTables,
            summary = SyncSummary(
                bookshelf = dedupedTables.bookshelf.size,
                history = dedupedTables.history.size,
                chapterProgress = dedupedTables.chapterProgress.size,
            ),
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Encoding helpers
    // ---------------------------------------------------------------------------------------------

    private fun encodeBookshelf(row: SyncBookshelfRow): JsonObject = buildJsonObject {
        val comic = row.comic
        putJsonObject("comic") {
            put("sourceId", comic.sourceId)
            put("id", comic.id)
            put("title", comic.title)
            put("altTitle", comic.altTitle.toJsonOrNull())
            put("description", comic.description.toJsonOrNull())
            put("coverUrl", comic.coverUrl.toJsonOrNull())
            put("author", comic.author.toJsonOrNull())
            put("artist", comic.artist.toJsonOrNull())
            put("status", comic.status)
            put("contentRating", comic.contentRating)
            put("tags", JsonArray(comic.tags.map(::JsonPrimitive)))
            put("year", comic.year.toJsonOrNull())
            put("originalLanguage", comic.originalLanguage.toJsonOrNull())
            put("availableLanguages", JsonArray(comic.availableLanguages.map(::JsonPrimitive)))
            put("latestChapter", comic.latestChapter.toJsonOrNull())
            put("followedCount", comic.followedCount.toJsonOrNull())
            put("updatedAt", comic.updatedAt.toJsonOrNull())
        }
        put("addedAt", row.addedAt)
        put("updatedAt", row.updatedAt)
    }

    private fun encodeHistory(row: SyncHistoryRow): JsonObject = buildJsonObject {
        put("sourceId", row.sourceId)
        put("mangaId", row.mangaId)
        put("comicTitle", row.comicTitle)
        put("comicAuthor", row.comicAuthor.toJsonOrNull())
        put("comicCoverUrl", row.comicCoverUrl.toJsonOrNull())
        put("comicDescription", row.comicDescription.toJsonOrNull())
        put("comicStatus", row.comicStatus)
        put("comicTags", JsonArray(row.comicTags.map(::JsonPrimitive)))
        put("chapterId", row.chapterId)
        put("chapterTitle", row.chapterTitle)
        put("chapterNumber", row.chapterNumber.toJsonOrNull())
        put("chapterIndex", row.chapterIndex)
        put("pageIndex", row.pageIndex)
        put("pageCount", row.pageCount)
        put("verticalOffset", row.verticalOffset)
        put("updatedAt", row.updatedAt)
    }

    private fun encodeProgress(row: SyncProgressRow): JsonObject = buildJsonObject {
        put("sourceId", row.sourceId)
        put("chapterId", row.chapterId)
        put("mangaId", row.mangaId)
        put("mangaTitle", row.mangaTitle)
        put("chapterTitle", row.chapterTitle)
        put("pageIndex", row.pageIndex)
        put("pageCount", row.pageCount)
        put("verticalOffset", row.verticalOffset)
        put("completed", row.completed)
        put("markedRead", row.markedRead)
        put("updatedAt", row.updatedAt)
    }

    private fun String?.toJsonOrNull(): JsonElement = this?.let(::JsonPrimitive) ?: JsonNull
    private fun Int?.toJsonOrNull(): JsonElement = this?.let(::JsonPrimitive) ?: JsonNull
    private fun Long?.toJsonOrNull(): JsonElement = this?.let(::JsonPrimitive) ?: JsonNull

    // ---------------------------------------------------------------------------------------------
    // Decoding helpers
    // ---------------------------------------------------------------------------------------------

    private fun tableArray(tables: JsonObject, name: String): JsonArray {
        if (!tables.containsKey(name)) return JsonArray(emptyList())
        val element = tables.getValue(name)
        return element as? JsonArray ?: fail("tables.$name 必须是数组")
    }

    private fun parseBookshelf(element: JsonElement, path: String): SyncBookshelfRow {
        val obj = element as? JsonObject ?: fail("$path 必须是 JSON 对象")
        val comicElement = obj["comic"] ?: fail("$path.comic 缺失")
        val comicObj = comicElement as? JsonObject ?: fail("$path.comic 必须是 JSON 对象")
        val comicPath = "$path.comic"
        val comic = SyncComic(
            sourceId = comicObj.requiredNonBlankString("sourceId", comicPath),
            id = comicObj.requiredNonBlankString("id", comicPath),
            title = comicObj.requiredString("title", comicPath),
            altTitle = comicObj.nullableString("altTitle", comicPath),
            description = comicObj.nullableString("description", comicPath),
            coverUrl = comicObj.nullableString("coverUrl", comicPath),
            author = comicObj.nullableString("author", comicPath),
            artist = comicObj.nullableString("artist", comicPath),
            status = comicObj.requiredEnum("status", comicPath, PUBLICATION_STATUS_WIRE_VALUES),
            contentRating = comicObj.requiredEnum("contentRating", comicPath, CONTENT_RATING_WIRE_VALUES),
            tags = comicObj.stringArray("tags", comicPath),
            year = comicObj.nullableInt("year", comicPath),
            originalLanguage = comicObj.nullableString("originalLanguage", comicPath),
            availableLanguages = comicObj.stringArray("availableLanguages", comicPath),
            latestChapter = comicObj.nullableString("latestChapter", comicPath),
            followedCount = comicObj.nullableInt("followedCount", comicPath),
            updatedAt = comicObj.nullableLong("updatedAt", comicPath, nonNegative = true),
        )
        return SyncBookshelfRow(
            comic = comic,
            addedAt = obj.requiredLong("addedAt", path, nonNegative = true),
            updatedAt = obj.requiredLong("updatedAt", path, nonNegative = true),
        )
    }

    private fun parseHistory(element: JsonElement, path: String): SyncHistoryRow {
        val obj = element as? JsonObject ?: fail("$path 必须是 JSON 对象")
        val sourceId = obj.requiredNonBlankString("sourceId", path)
        val mangaId = obj.requiredNonBlankString("mangaId", path)
        val comicTitle = obj.requiredString("comicTitle", path)
        val chapterId = obj.requiredNonBlankString("chapterId", path)
        val chapterTitle = obj.requiredString("chapterTitle", path)
        val pageIndex = obj.requiredInt("pageIndex", path, nonNegative = true)
        val pageCount = obj.requiredInt("pageCount", path, nonNegative = true)
        validatePageState(pageIndex, pageCount, path)
        return SyncHistoryRow(
            sourceId = sourceId,
            mangaId = mangaId,
            comicTitle = comicTitle,
            comicAuthor = obj.nullableString("comicAuthor", path),
            comicCoverUrl = obj.nullableString("comicCoverUrl", path),
            comicDescription = obj.nullableString("comicDescription", path),
            comicStatus = obj.optionalEnum("comicStatus", path, PUBLICATION_STATUS_WIRE_VALUES, "unknown"),
            comicTags = obj.stringArray("comicTags", path),
            chapterId = chapterId,
            chapterTitle = chapterTitle,
            chapterNumber = obj.nullableString("chapterNumber", path),
            chapterIndex = obj.optionalInt("chapterIndex", path, default = 0, nonNegative = true),
            pageIndex = pageIndex,
            pageCount = pageCount,
            verticalOffset = obj.optionalInt("verticalOffset", path, default = 0, nonNegative = true),
            updatedAt = obj.requiredLong("updatedAt", path, nonNegative = true),
        )
    }

    private fun parseProgress(element: JsonElement, path: String): SyncProgressRow {
        val obj = element as? JsonObject ?: fail("$path 必须是 JSON 对象")
        val sourceId = obj.requiredNonBlankString("sourceId", path)
        val chapterId = obj.requiredNonBlankString("chapterId", path)
        val mangaId = obj.requiredNonBlankString("mangaId", path)
        val mangaTitle = obj.requiredString("mangaTitle", path)
        val chapterTitle = obj.requiredString("chapterTitle", path)
        val pageIndex = obj.requiredInt("pageIndex", path, nonNegative = true)
        val pageCount = obj.requiredInt("pageCount", path, nonNegative = true)
        validatePageState(pageIndex, pageCount, path)
        return SyncProgressRow(
            sourceId = sourceId,
            chapterId = chapterId,
            mangaId = mangaId,
            mangaTitle = mangaTitle,
            chapterTitle = chapterTitle,
            pageIndex = pageIndex,
            pageCount = pageCount,
            verticalOffset = obj.optionalInt("verticalOffset", path, default = 0, nonNegative = true),
            completed = obj.requiredBoolean("completed", path),
            markedRead = obj.optionalBoolean("markedRead", path, default = false),
            updatedAt = obj.requiredLong("updatedAt", path, nonNegative = true),
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Strict JSON value readers
    // ---------------------------------------------------------------------------------------------

    private fun JsonObject.requiredString(key: String, path: String): String {
        val element = this[key] ?: fail("$path.$key 缺失")
        return element.strictStringOrNull() ?: fail("$path.$key 必须是字符串")
    }

    private fun JsonObject.requiredNonBlankString(key: String, path: String): String {
        val value = requiredString(key, path)
        if (value.isBlank()) fail("$path.$key 不能为空")
        return value
    }

    private fun JsonObject.nullableString(key: String, path: String): String? {
        if (!containsKey(key)) return null
        val element = getValue(key)
        if (element is JsonNull) return null
        return element.strictStringOrNull() ?: fail("$path.$key 必须是字符串或 null")
    }

    private fun JsonObject.requiredEnum(key: String, path: String, allowed: Set<String>): String {
        val value = requiredString(key, path)
        if (value !in allowed) fail("$path.$key 取值非法：$value")
        return value
    }

    private fun JsonObject.optionalEnum(
        key: String,
        path: String,
        allowed: Set<String>,
        default: String,
    ): String {
        if (!containsKey(key)) return default
        val element = getValue(key)
        if (element is JsonNull) return default
        val value = element.strictStringOrNull() ?: fail("$path.$key 必须是字符串或 null")
        if (value !in allowed) fail("$path.$key 取值非法：$value")
        return value
    }

    private fun JsonObject.stringArray(key: String, path: String): List<String> {
        if (!containsKey(key)) return emptyList()
        val element = getValue(key)
        if (element is JsonNull) return emptyList()
        val array = element as? JsonArray ?: fail("$path.$key 必须是字符串数组")
        return array.mapIndexed { index, item ->
            item.strictStringOrNull() ?: fail("$path.$key[$index] 必须是字符串")
        }
    }

    private fun JsonObject.requiredLong(key: String, path: String, nonNegative: Boolean): Long {
        val element = this[key] ?: fail("$path.$key 缺失")
        return element.longValue("$path.$key", nonNegative)
    }

    private fun JsonObject.nullableLong(key: String, path: String, nonNegative: Boolean): Long? {
        if (!containsKey(key)) return null
        val element = getValue(key)
        if (element is JsonNull) return null
        return element.longValue("$path.$key", nonNegative)
    }

    private fun JsonObject.requiredInt(key: String, path: String, nonNegative: Boolean): Int {
        val element = this[key] ?: fail("$path.$key 缺失")
        return element.intValue("$path.$key", nonNegative)
    }

    private fun JsonObject.optionalInt(key: String, path: String, default: Int, nonNegative: Boolean): Int {
        if (!containsKey(key)) return default
        val element = getValue(key)
        if (element is JsonNull) return default
        return element.intValue("$path.$key", nonNegative)
    }

    private fun JsonObject.nullableInt(key: String, path: String): Int? {
        if (!containsKey(key)) return null
        val element = getValue(key)
        if (element is JsonNull) return null
        return element.intValue("$path.$key", nonNegative = false)
    }

    private fun JsonObject.requiredBoolean(key: String, path: String): Boolean {
        val element = this[key] ?: fail("$path.$key 缺失")
        return element.strictBooleanOrNull() ?: fail("$path.$key 必须是布尔值")
    }

    private fun JsonObject.optionalBoolean(key: String, path: String, default: Boolean): Boolean {
        if (!containsKey(key)) return default
        val element = getValue(key)
        if (element is JsonNull) return default
        return element.strictBooleanOrNull() ?: fail("$path.$key 必须是布尔值")
    }

    private fun JsonElement.strictStringOrNull(): String? {
        val primitive = this as? JsonPrimitive ?: return null
        if (primitive is JsonNull || !primitive.isString) return null
        return primitive.content
    }

    private fun JsonElement.strictBooleanOrNull(): Boolean? {
        val primitive = this as? JsonPrimitive ?: return null
        if (primitive is JsonNull || primitive.isString) return null
        return when (primitive.content) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }

    private fun JsonElement.strictIntegerBigIntegerOrNull(): BigInteger? {
        val primitive = this as? JsonPrimitive ?: return null
        if (primitive is JsonNull || primitive.isString) return null
        val raw = primitive.content
        if (raw.isEmpty()) return null
        val start = if (raw[0] == '-') 1 else 0
        if (start == raw.length) return null
        for (index in start until raw.length) {
            if (raw[index] !in '0'..'9') return null
        }
        return try {
            BigInteger(raw)
        } catch (e: NumberFormatException) {
            null
        }
    }

    private fun JsonElement.longValue(field: String, nonNegative: Boolean): Long {
        val big = strictIntegerBigIntegerOrNull()
            ?: fail("$field 必须是整数" + if (nonNegative) "（非负）" else "")
        if (nonNegative && big < BigInteger.ZERO) fail("$field 不能为负数")
        if (big < LONG_MIN || big > LONG_MAX) fail("$field 超出整数范围")
        return big.toLong()
    }

    private fun JsonElement.intValue(field: String, nonNegative: Boolean): Int {
        val big = strictIntegerBigIntegerOrNull()
            ?: fail("$field 必须是整数" + if (nonNegative) "（非负）" else "")
        if (nonNegative && big < BigInteger.ZERO) fail("$field 不能为负数")
        if (big < INT_MIN || big > INT_MAX) fail("$field 超出整数范围")
        return big.toInt()
    }

    private fun validatePageState(pageIndex: Int, pageCount: Int, path: String) {
        if (pageIndex < 0) fail("$path.pageIndex 不能为负数")
        if (pageCount < 0) fail("$path.pageCount 不能为负数")
        if (pageCount > 0) {
            if (pageIndex >= pageCount) fail("$path.pageIndex 必须小于 pageCount")
        } else if (pageIndex != 0) {
            fail("$path.pageCount 为 0 时 pageIndex 必须为 0")
        }
    }

    private fun <T, K> dedupeLastWins(items: List<T>, key: (T) -> K): List<T> {
        val map = LinkedHashMap<K, T>()
        for (item in items) map[key(item)] = item
        return map.values.toList()
    }

    private fun tooLarge(): SyncException =
        SyncException("同步文件过大，超过 32 MiB 上限，已拒绝处理。")

    private fun fail(detail: String): Nothing = throw SyncException("同步文件格式错误：$detail")

    /**
     * Cheap pre-scan so deeply nested JSON cannot overflow the parser stack before validation.
     * Braces/brackets inside strings and escaped characters are ignored.
     */
    private fun rejectExcessiveNesting(text: String) {
        var depth = 0
        var inString = false
        var escaped = false
        for (ch in text) {
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{', '[' -> {
                    depth += 1
                    if (depth > MAX_JSON_DEPTH) {
                        throw SyncException("同步文件格式错误：JSON 嵌套层级过深")
                    }
                }
                '}', ']' -> if (depth > 0) depth -= 1
            }
        }
    }

    companion object {
        const val MAX_BYTES: Long = MAX_SYNC_BYTES
        private const val MAX_JSON_DEPTH: Int = 64

        private val json = Json {
            isLenient = false
            allowSpecialFloatingPointValues = false
            ignoreUnknownKeys = false
        }

        private val INT_MIN: BigInteger = BigInteger.valueOf(Int.MIN_VALUE.toLong())
        private val INT_MAX: BigInteger = BigInteger.valueOf(Int.MAX_VALUE.toLong())
        private val LONG_MIN: BigInteger = BigInteger.valueOf(Long.MIN_VALUE)
        private val LONG_MAX: BigInteger = BigInteger.valueOf(Long.MAX_VALUE)
    }
}
