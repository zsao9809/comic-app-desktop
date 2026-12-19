package com.baimiao.desktop.data.db

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 数据库文件由更新版本的应用写入时抛出，避免旧版本误读写或破坏数据。 */
class UnsupportedDatabaseVersionException(
    val foundVersion: Int,
    val supportedVersion: Int,
) : IllegalStateException(
    "本地数据库版本过新（v$foundVersion），当前应用仅支持到 v$supportedVersion，请升级应用后再打开。",
)

/**
 * 本地 SQLite 数据库（单连接 + 可重入锁串行化）。
 *
 * - 所有公开读写方法都是 suspend，并在 [Dispatchers.IO] 上执行。
 * - 每个读/写块在锁内运行，因此多线程并发调用是安全的。
 * - schema 版本使用 `PRAGMA user_version` 显式管理，当前为 [SCHEMA_VERSION]。
 * - 迁移入口是 [migrate]：新增版本时在 `version < N` 分支里追加迁移并在事务内更新 user_version。
 */
class AppDatabase(val file: Path) {
    private val lock = ReentrantLock()
    private var closed: Boolean = false
    private val connection: Connection = openAndPrepare()

    init {
        try {
            migrate(connection)
        } catch (t: Throwable) {
            runCatching { connection.close() }
            closed = true
            throw t
        }
    }

    val schemaVersion: Int get() = SCHEMA_VERSION

    val isClosed: Boolean get() = lock.withLock { closed }

    /** 在 IO 线程 + 锁内执行只读块。块内不要调用其他 suspend 数据库方法。 */
    suspend fun <T> read(block: (Connection) -> T): T = execute(inTransaction = false, block = block)

    /** 在 IO 线程 + 锁内执行单个事务；块抛出异常时自动回滚。块内不要调用其他 suspend 数据库方法。 */
    suspend fun <T> transaction(block: (Connection) -> T): T = execute(inTransaction = true, block = block)

    suspend fun close() {
        withContext(Dispatchers.IO) {
            lock.withLock {
                if (closed) return@withLock
                closed = true
                connection.close()
            }
        }
    }

    private suspend fun <T> execute(inTransaction: Boolean, block: (Connection) -> T): T =
        withContext(Dispatchers.IO) {
            lock.withLock {
                check(!closed) { "本地数据库已关闭，无法继续操作。" }
                if (inTransaction) {
                    runInTransaction(connection, block)
                } else {
                    block(connection)
                }
            }
        }

    private fun openAndPrepare(): Connection {
        val absolute = file.toAbsolutePath()
        absolute.parent?.let { Files.createDirectories(it) }
        runCatching { Class.forName("org.sqlite.JDBC") }
        val conn = DriverManager.getConnection("jdbc:sqlite:$absolute")
        try {
            conn.createStatement().use { statement ->
                statement.execute("PRAGMA busy_timeout = $BUSY_TIMEOUT_MS")
                // journal_mode 返回一行结果，必须消费/关闭结果集
                statement.executeQuery("PRAGMA journal_mode = WAL").use { rs -> rs.next() }
                statement.execute("PRAGMA synchronous = NORMAL")
                statement.execute("PRAGMA foreign_keys = ON")
            }
            return conn
        } catch (t: Throwable) {
            runCatching { conn.close() }
            throw t
        }
    }

    /**
     * 显式版本迁移。
     *
     * 约定：
     * 1. 新版本先在 [createSchemaV1] 之后追加 `if (version < N) { migrateVxToVn(conn); version = N }`；
     * 2. 所有 DDL/数据迁移与 `PRAGMA user_version` 更新在同一事务中提交；
     * 3. 只允许逐级向前迁移；发现比当前应用更新的版本直接抛出 [UnsupportedDatabaseVersionException]。
     */
    private fun migrate(conn: Connection) {
        val current = readUserVersion(conn)
        if (current > SCHEMA_VERSION) {
            throw UnsupportedDatabaseVersionException(current, SCHEMA_VERSION)
        }
        if (current == SCHEMA_VERSION) return

        val previousAutoCommit = conn.autoCommit
        conn.autoCommit = false
        try {
            var version = current
            if (version < 1) {
                createSchemaV1(conn)
                version = 1
            }
            // 未来迁移示例：
            // if (version < 2) {
            //     migrateV1ToV2(conn)
            //     version = 2
            // }
            check(version == SCHEMA_VERSION) { "数据库迁移未达到目标版本：当前 v$version，目标 v$SCHEMA_VERSION" }
            writeUserVersion(conn, version)
            conn.commit()
        } catch (t: Throwable) {
            runCatching { conn.rollback() }
            throw t
        } finally {
            runCatching { conn.autoCommit = previousAutoCommit }
        }
    }

    private fun readUserVersion(conn: Connection): Int =
        conn.createStatement().use { statement ->
            statement.executeQuery("PRAGMA user_version").use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }

    private fun writeUserVersion(conn: Connection, version: Int) {
        // version 来自内部常量/循环，不是外部输入；PRAGMA 不支持占位符
        conn.createStatement().use { statement ->
            statement.execute("PRAGMA user_version = $version")
        }
    }

    private fun createSchemaV1(conn: Connection) {
        conn.createStatement().use { statement ->
            statement.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS bookshelf (
                    source_id TEXT NOT NULL,
                    manga_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    comic_json TEXT NOT NULL,
                    added_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (source_id, manga_id)
                )
                """.trimIndent(),
            )
            statement.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS reading_history (
                    source_id TEXT NOT NULL,
                    manga_id TEXT NOT NULL,
                    comic_title TEXT NOT NULL,
                    comic_author TEXT,
                    comic_cover_url TEXT,
                    comic_description TEXT,
                    comic_status TEXT NOT NULL,
                    comic_tags_json TEXT NOT NULL,
                    chapter_id TEXT NOT NULL,
                    chapter_title TEXT NOT NULL,
                    chapter_number TEXT,
                    chapter_index INTEGER NOT NULL,
                    page_index INTEGER NOT NULL,
                    page_count INTEGER NOT NULL,
                    vertical_offset INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (source_id, manga_id)
                )
                """.trimIndent(),
            )
            statement.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS chapter_progress (
                    source_id TEXT NOT NULL,
                    chapter_id TEXT NOT NULL,
                    manga_id TEXT NOT NULL,
                    page_index INTEGER NOT NULL,
                    page_count INTEGER NOT NULL,
                    vertical_offset INTEGER NOT NULL DEFAULT 0,
                    completed INTEGER NOT NULL DEFAULT 0,
                    marked_read INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (source_id, chapter_id)
                )
                """.trimIndent(),
            )
            statement.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS comic_cache (
                    source_id TEXT NOT NULL,
                    manga_id TEXT NOT NULL,
                    comic_json TEXT NOT NULL,
                    chapters_json TEXT NOT NULL,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (source_id, manga_id)
                )
                """.trimIndent(),
            )
            statement.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS search_history (
                    query TEXT NOT NULL PRIMARY KEY,
                    searched_at INTEGER NOT NULL,
                    seq INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            statement.executeUpdate(
                "CREATE INDEX IF NOT EXISTS idx_chapter_progress_manga ON chapter_progress (source_id, manga_id)",
            )
            statement.executeUpdate(
                "CREATE INDEX IF NOT EXISTS idx_reading_history_updated ON reading_history (updated_at DESC)",
            )
            statement.executeUpdate(
                "CREATE INDEX IF NOT EXISTS idx_search_history_recent ON search_history (searched_at DESC, seq DESC)",
            )
        }
    }

    companion object {
        const val SCHEMA_VERSION: Int = 1
        const val BUSY_TIMEOUT_MS: Int = 5_000
    }
}

private fun <T> runInTransaction(conn: Connection, block: (Connection) -> T): T {
    val previousAutoCommit = conn.autoCommit
    conn.autoCommit = false
    try {
        val result = block(conn)
        conn.commit()
        return result
    } catch (t: Throwable) {
        runCatching { conn.rollback() }
        throw t
    } finally {
        runCatching { conn.autoCommit = previousAutoCommit }
    }
}
