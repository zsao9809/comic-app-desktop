package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

enum class DownloadState {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    FAILED,
    COMPLETED,
}

enum class PageState {
    PENDING,
    DONE,
}

data class DownloadTask(
    val id: Long,
    val sourceId: String,
    val comicId: String,
    val chapterId: String,
    val comicTitle: String,
    val chapterTitle: String,
    val chapterNumber: String?,
    val coverUrl: String?,
    val state: DownloadState,
    val totalPages: Int,
    val completedPages: Int,
    val bytesDownloaded: Long,
    val error: String?,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val progress: Float
        get() = when {
            state == DownloadState.COMPLETED -> 1f
            totalPages <= 0 -> 0f
            else -> (completedPages.toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)
        }
}

data class DownloadPage(
    val taskId: Long,
    val pageIndex: Int,
    val imageUrl: String,
    val localPath: String?,
    val state: PageState,
    val bytes: Long,
)

data class LocalPage(
    val index: Int,
    val imageUrl: String,
    val localFile: Path?,
    val downloaded: Boolean,
)

/**
 * Persistent offline-download store backed by its own SQLite file (downloads.db).
 *
 * All public operations are suspend and run on Dispatchers.IO under a single in-process lock.
 * A fresh JDBC connection is opened per operation so database files are never kept locked between
 * calls, while busy_timeout protects against any external SQLite writer.
 */
class DownloadStore(
    private val dbFile: Path,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = ReentrantLock()
    private val url: String

    init {
        Class.forName("org.sqlite.JDBC")
        val absolute = dbFile.toAbsolutePath()
        absolute.parent?.let { Files.createDirectories(it) }
        url = "jdbc:sqlite:$absolute"
        lock.withLock {
            DriverManager.getConnection(url).use { conn ->
                conn.createStatement().use { st ->
                    st.executeQuery("PRAGMA journal_mode=WAL").use { rs -> rs.next() }
                    st.execute("PRAGMA busy_timeout=5000")
                    st.execute("PRAGMA foreign_keys=ON")
                    st.execute(SCHEMA_TASKS)
                    st.execute(SCHEMA_PAGES)
                    st.execute(SCHEMA_PAGES_INDEX)
                    st.execute("PRAGMA user_version = 1")
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Task lifecycle / state machine
    // ---------------------------------------------------------------------

    suspend fun claimNextQueued(): DownloadTask? = db { conn -> claimNextQueuedSync(conn) }

    suspend fun transition(
        id: Long,
        allowedFrom: Set<DownloadState>,
        to: DownloadState,
        error: String? = null,
    ): Boolean = db { conn -> transitionSync(conn, id, allowedFrom, to, error) }

    suspend fun pause(id: Long): Boolean = db { conn ->
        transitionSync(
            conn = conn,
            id = id,
            allowedFrom = setOf(DownloadState.QUEUED, DownloadState.DOWNLOADING),
            to = DownloadState.PAUSED,
            error = null,
        )
    }

    suspend fun requestResume(id: Long): Boolean = db { conn ->
        transitionSync(
            conn = conn,
            id = id,
            allowedFrom = setOf(DownloadState.PAUSED, DownloadState.FAILED),
            to = DownloadState.QUEUED,
            error = null,
        )
    }

    suspend fun recoverInterrupted(): Int = db { conn -> requeueDownloadingSync(conn) }

    suspend fun pauseAllActiveForShutdown(): Int = db { conn -> requeueDownloadingSync(conn) }

    // ---------------------------------------------------------------------
    // Enqueue / page list / progress
    // ---------------------------------------------------------------------

    suspend fun enqueueTask(comic: Comic, chapter: Chapter): Long = db { conn ->
        inTransaction(conn) {
            val existing = findTaskIdSync(conn, comic.sourceId, comic.id, chapter.id)
            if (existing != null) {
                existing
            } else {
                val now = clock()
                conn.prepareStatement(
                    """
                    INSERT INTO download_tasks(
                        source_id, comic_id, chapter_id, comic_title, chapter_title, chapter_number,
                        cover_url, state, total_pages, completed_pages, bytes_downloaded, error,
                        created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, 0, 0, NULL, ?, ?)
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, comic.sourceId)
                    ps.setString(2, comic.id)
                    ps.setString(3, chapter.id)
                    ps.setString(4, comic.title)
                    ps.setString(5, chapter.title)
                    ps.setNullableString(6, chapter.number)
                    ps.setNullableString(7, comic.coverUrl)
                    ps.setString(8, DownloadState.QUEUED.name)
                    ps.setLong(9, now)
                    ps.setLong(10, now)
                    ps.executeUpdate()
                }
                conn.createStatement().use { st ->
                    st.executeQuery("SELECT last_insert_rowid()").use { rs ->
                        if (rs.next()) rs.getLong(1) else error("Failed to read inserted download task id")
                    }
                }
            }
        }
    }

    suspend fun setPageList(taskId: Long, pages: List<ComicPage>) {
        db { conn ->
            inTransaction(conn) {
                if (getTaskSync(conn, taskId) == null) return@inTransaction
                if (countPagesSync(conn, taskId) > 0) return@inTransaction
                if (pages.isNotEmpty()) {
                    conn.prepareStatement(
                        """
                        INSERT OR IGNORE INTO download_pages(task_id, page_index, image_url, local_path, state, bytes)
                        VALUES (?, ?, ?, NULL, ?, 0)
                        """.trimIndent(),
                    ).use { ps ->
                        for (page in pages) {
                            ps.setLong(1, taskId)
                            ps.setInt(2, page.index)
                            ps.setString(3, page.imageUrl)
                            ps.setString(4, PageState.PENDING.name)
                            ps.addBatch()
                        }
                        ps.executeBatch()
                    }
                }
                val total = countPagesSync(conn, taskId)
                conn.prepareStatement(
                    "UPDATE download_tasks SET total_pages = ?, updated_at = ? WHERE id = ?",
                ).use { ps ->
                    ps.setInt(1, total)
                    ps.setLong(2, clock())
                    ps.setLong(3, taskId)
                    ps.executeUpdate()
                }
                Unit
            }
        }
    }

    suspend fun markPageDone(taskId: Long, pageIndex: Int, localPath: String, bytes: Long) {
        db { conn ->
            inTransaction(conn) {
                val safeBytes = if (bytes < 0L) 0L else bytes
                val updated = conn.prepareStatement(
                    """
                    UPDATE download_pages SET state = ?, local_path = ?, bytes = ?
                    WHERE task_id = ? AND page_index = ?
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, PageState.DONE.name)
                    ps.setString(2, localPath)
                    ps.setLong(3, safeBytes)
                    ps.setLong(4, taskId)
                    ps.setInt(5, pageIndex)
                    ps.executeUpdate()
                }
                if (updated > 0) {
                    val completed = scalarLongSync(
                        conn,
                        "SELECT COUNT(*) FROM download_pages WHERE task_id = ? AND state = ?",
                        taskId,
                        PageState.DONE.name,
                    ).toInt()
                    val totalBytes = scalarLongSync(
                        conn,
                        "SELECT COALESCE(SUM(bytes), 0) FROM download_pages WHERE task_id = ? AND state = ?",
                        taskId,
                        PageState.DONE.name,
                    )
                    conn.prepareStatement(
                        "UPDATE download_tasks SET completed_pages = ?, bytes_downloaded = ?, updated_at = ? WHERE id = ?",
                    ).use { ps ->
                        ps.setInt(1, completed)
                        ps.setLong(2, totalBytes)
                        ps.setLong(3, clock())
                        ps.setLong(4, taskId)
                        ps.executeUpdate()
                    }
                }
                Unit
            }
        }
    }

    // ---------------------------------------------------------------------
    // Delete / queries
    // ---------------------------------------------------------------------

    suspend fun deleteTask(id: Long) {
        db { conn ->
            inTransaction(conn) {
                conn.prepareStatement("DELETE FROM download_pages WHERE task_id = ?").use { ps ->
                    ps.setLong(1, id)
                    ps.executeUpdate()
                }
                conn.prepareStatement("DELETE FROM download_tasks WHERE id = ?").use { ps ->
                    ps.setLong(1, id)
                    ps.executeUpdate()
                }
                Unit
            }
        }
    }

    suspend fun listTasks(): List<DownloadTask> = db { conn ->
        conn.prepareStatement(
            "SELECT * FROM download_tasks ORDER BY comic_title COLLATE NOCASE ASC, created_at ASC, id ASC",
        ).use { ps ->
            ps.executeQuery().use { rs ->
                val result = ArrayList<DownloadTask>()
                while (rs.next()) result += rs.toTask()
                result
            }
        }
    }

    suspend fun getTask(id: Long): DownloadTask? = db { conn -> getTaskSync(conn, id) }

    suspend fun getTask(sourceId: String, comicId: String, chapterId: String): DownloadTask? = db { conn ->
        getTaskSync(conn, sourceId, comicId, chapterId)
    }

    suspend fun getTaskPages(taskId: Long): List<DownloadPage> = db { conn ->
        conn.prepareStatement(
            "SELECT * FROM download_pages WHERE task_id = ? ORDER BY page_index ASC",
        ).use { ps ->
            ps.setLong(1, taskId)
            ps.executeQuery().use { rs ->
                val result = ArrayList<DownloadPage>()
                while (rs.next()) result += rs.toPage()
                result
            }
        }
    }

    suspend fun findTaskPages(sourceId: String, comicId: String, chapterId: String): List<DownloadPage> = db { conn ->
        conn.prepareStatement(
            """
            SELECT p.* FROM download_pages p
            INNER JOIN download_tasks t ON t.id = p.task_id
            WHERE t.source_id = ? AND t.comic_id = ? AND t.chapter_id = ?
            ORDER BY p.page_index ASC
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, sourceId)
            ps.setString(2, comicId)
            ps.setString(3, chapterId)
            ps.executeQuery().use { rs ->
                val result = ArrayList<DownloadPage>()
                while (rs.next()) result += rs.toPage()
                result
            }
        }
    }

    suspend fun diskUsageBytes(): Long = db { conn ->
        scalarLongSync(conn, "SELECT COALESCE(SUM(bytes_downloaded), 0) FROM download_tasks")
    }

    // ---------------------------------------------------------------------
    // Internal synchronous helpers (all invoked while holding [lock])
    // ---------------------------------------------------------------------

    private suspend fun <T> db(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            openConnection().use { conn -> block(conn) }
        }
    }

    private fun openConnection(): Connection {
        val conn = DriverManager.getConnection(url)
        try {
            conn.createStatement().use { st ->
                st.execute("PRAGMA busy_timeout=5000")
                st.execute("PRAGMA foreign_keys=ON")
            }
        } catch (t: Throwable) {
            try {
                conn.close()
            } catch (_: Throwable) {
            }
            throw t
        }
        return conn
    }

    private fun <T> inTransaction(conn: Connection, block: () -> T): T {
        conn.autoCommit = false
        try {
            val result = block()
            conn.commit()
            return result
        } catch (t: Throwable) {
            try {
                conn.rollback()
            } catch (_: Throwable) {
            }
            throw t
        } finally {
            try {
                conn.autoCommit = true
            } catch (_: Throwable) {
            }
        }
    }

    private fun allowedTargets(from: DownloadState): Set<DownloadState> = when (from) {
        DownloadState.QUEUED -> setOf(DownloadState.DOWNLOADING, DownloadState.PAUSED, DownloadState.FAILED)
        DownloadState.DOWNLOADING -> setOf(
            DownloadState.QUEUED,
            DownloadState.PAUSED,
            DownloadState.FAILED,
            DownloadState.COMPLETED,
        )
        DownloadState.PAUSED -> setOf(DownloadState.QUEUED)
        DownloadState.FAILED -> setOf(DownloadState.QUEUED)
        DownloadState.COMPLETED -> emptySet()
    }

    private fun claimNextQueuedSync(conn: Connection): DownloadTask? = inTransaction(conn) {
        val candidateId: Long? = conn.prepareStatement(
            "SELECT id FROM download_tasks WHERE state = ? ORDER BY created_at ASC, id ASC LIMIT 1",
        ).use { ps ->
            ps.setString(1, DownloadState.QUEUED.name)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else null }
        }
        if (candidateId == null) {
            null
        } else {
            val now = clock()
            val updated = conn.prepareStatement(
                "UPDATE download_tasks SET state = ?, error = NULL, updated_at = ? WHERE id = ? AND state = ?",
            ).use { ps ->
                ps.setString(1, DownloadState.DOWNLOADING.name)
                ps.setLong(2, now)
                ps.setLong(3, candidateId)
                ps.setString(4, DownloadState.QUEUED.name)
                ps.executeUpdate()
            }
            if (updated == 1) getTaskSync(conn, candidateId) else null
        }
    }

    private fun requeueDownloadingSync(conn: Connection): Int {
        val now = clock()
        return conn.prepareStatement(
            "UPDATE download_tasks SET state = ?, error = NULL, updated_at = ? WHERE state = ?",
        ).use { ps ->
            ps.setString(1, DownloadState.QUEUED.name)
            ps.setLong(2, now)
            ps.setString(3, DownloadState.DOWNLOADING.name)
            ps.executeUpdate()
        }
    }

    private fun transitionSync(
        conn: Connection,
        id: Long,
        allowedFrom: Set<DownloadState>,
        to: DownloadState,
        error: String?,
    ): Boolean {
        val effectiveFrom = allowedFrom.filter { from -> to in allowedTargets(from) }
        if (effectiveFrom.isEmpty()) return false
        val now = clock()
        val writeError = to == DownloadState.FAILED
        val clearError = to == DownloadState.QUEUED || to == DownloadState.COMPLETED
        val placeholders = effectiveFrom.joinToString(",") { "?" }
        val sql = buildString {
            append("UPDATE download_tasks SET state = ?, updated_at = ?")
            if (writeError || clearError) append(", error = ?")
            append(" WHERE id = ? AND state IN (").append(placeholders).append(")")
        }
        return conn.prepareStatement(sql).use { ps ->
            var index = 1
            ps.setString(index++, to.name)
            ps.setLong(index++, now)
            if (writeError) {
                ps.setNullableString(index++, error)
            } else if (clearError) {
                ps.setNull(index++, Types.VARCHAR)
            }
            ps.setLong(index++, id)
            for (state in effectiveFrom) {
                ps.setString(index++, state.name)
            }
            ps.executeUpdate() == 1
        }
    }

    private fun findTaskIdSync(conn: Connection, sourceId: String, comicId: String, chapterId: String): Long? =
        conn.prepareStatement(
            "SELECT id FROM download_tasks WHERE source_id = ? AND comic_id = ? AND chapter_id = ?",
        ).use { ps ->
            ps.setString(1, sourceId)
            ps.setString(2, comicId)
            ps.setString(3, chapterId)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else null }
        }

    private fun getTaskSync(conn: Connection, id: Long): DownloadTask? =
        conn.prepareStatement("SELECT * FROM download_tasks WHERE id = ?").use { ps ->
            ps.setLong(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toTask() else null }
        }

    private fun getTaskSync(conn: Connection, sourceId: String, comicId: String, chapterId: String): DownloadTask? =
        conn.prepareStatement(
            "SELECT * FROM download_tasks WHERE source_id = ? AND comic_id = ? AND chapter_id = ?",
        ).use { ps ->
            ps.setString(1, sourceId)
            ps.setString(2, comicId)
            ps.setString(3, chapterId)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toTask() else null }
        }

    private fun countPagesSync(conn: Connection, taskId: Long): Int =
        scalarLongSync(conn, "SELECT COUNT(*) FROM download_pages WHERE task_id = ?", taskId).toInt()

    private fun scalarLongSync(conn: Connection, sql: String, vararg args: Any?): Long =
        conn.prepareStatement(sql).use { ps ->
            args.forEachIndexed { index, arg ->
                when (arg) {
                    null -> ps.setNull(index + 1, Types.VARCHAR)
                    is String -> ps.setString(index + 1, arg)
                    is Int -> ps.setInt(index + 1, arg)
                    is Long -> ps.setLong(index + 1, arg)
                    else -> ps.setObject(index + 1, arg)
                }
            }
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }

    private fun PreparedStatement.setNullableString(index: Int, value: String?) {
        if (value == null) setNull(index, Types.VARCHAR) else setString(index, value)
    }

    private fun ResultSet.toTask(): DownloadTask = DownloadTask(
        id = getLong("id"),
        sourceId = getString("source_id") ?: "",
        comicId = getString("comic_id") ?: "",
        chapterId = getString("chapter_id") ?: "",
        comicTitle = getString("comic_title") ?: "",
        chapterTitle = getString("chapter_title") ?: "",
        chapterNumber = getString("chapter_number"),
        coverUrl = getString("cover_url"),
        state = parseDownloadState(getString("state")),
        totalPages = getInt("total_pages"),
        completedPages = getInt("completed_pages"),
        bytesDownloaded = getLong("bytes_downloaded"),
        error = getString("error"),
        createdAt = getLong("created_at"),
        updatedAt = getLong("updated_at"),
    )

    private fun ResultSet.toPage(): DownloadPage = DownloadPage(
        taskId = getLong("task_id"),
        pageIndex = getInt("page_index"),
        imageUrl = getString("image_url") ?: "",
        localPath = getString("local_path"),
        state = parsePageState(getString("state")),
        bytes = getLong("bytes"),
    )

    private fun parseDownloadState(raw: String?): DownloadState =
        DownloadState.entries.firstOrNull { it.name == raw } ?: DownloadState.FAILED

    private fun parsePageState(raw: String?): PageState =
        PageState.entries.firstOrNull { it.name == raw } ?: PageState.PENDING

    private companion object {
        const val SCHEMA_TASKS = """
            CREATE TABLE IF NOT EXISTS download_tasks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source_id TEXT NOT NULL,
                comic_id TEXT NOT NULL,
                chapter_id TEXT NOT NULL,
                comic_title TEXT NOT NULL,
                chapter_title TEXT NOT NULL,
                chapter_number TEXT,
                cover_url TEXT,
                state TEXT NOT NULL,
                total_pages INTEGER NOT NULL DEFAULT 0,
                completed_pages INTEGER NOT NULL DEFAULT 0,
                bytes_downloaded INTEGER NOT NULL DEFAULT 0,
                error TEXT,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(source_id, comic_id, chapter_id)
            )
        """

        const val SCHEMA_PAGES = """
            CREATE TABLE IF NOT EXISTS download_pages (
                task_id INTEGER NOT NULL,
                page_index INTEGER NOT NULL,
                image_url TEXT NOT NULL,
                local_path TEXT,
                state TEXT NOT NULL,
                bytes INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(task_id, page_index),
                FOREIGN KEY(task_id) REFERENCES download_tasks(id) ON DELETE CASCADE
            )
        """

        const val SCHEMA_PAGES_INDEX = """
            CREATE INDEX IF NOT EXISTS idx_download_pages_task ON download_pages(task_id)
        """
    }
}
