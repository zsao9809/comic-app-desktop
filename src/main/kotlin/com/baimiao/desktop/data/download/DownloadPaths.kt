package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.AppPaths
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Comparator
import java.util.Locale

internal const val MAX_PAGE_BYTES: Long = 40L * 1024L * 1024L

private const val HEX_DIGITS = "0123456789abcdef"

internal fun sha256Hex(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    val builder = StringBuilder(digest.size * 2)
    for (byte in digest) {
        val v = byte.toInt() and 0xFF
        builder.append(HEX_DIGITS[v ushr 4])
        builder.append(HEX_DIGITS[v and 0x0F])
    }
    return builder.toString()
}

/**
 * Produces a filesystem-safe path segment using only [A-Za-z0-9_-].
 * A short SHA-256 suffix keeps distinct raw ids separate and prevents traversal.
 */
internal fun safeSegment(raw: String): String {
    val source = raw.ifEmpty { "_" }
    val slugBuilder = StringBuilder()
    for (ch in source) {
        if (slugBuilder.length >= 32) break
        val allowed = ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '_' || ch == '-'
        slugBuilder.append(if (allowed) ch else '_')
    }
    val slug = slugBuilder.toString().trim('_').ifEmpty { "item" }
    return "${slug}_${sha256Hex(source).take(16)}"
}

internal fun chapterDirectory(paths: AppPaths, sourceId: String, comicId: String, chapterId: String): Path =
    paths.downloadsDir
        .resolve(safeSegment(sourceId))
        .resolve(safeSegment(comicId))
        .resolve(safeSegment(chapterId))

internal fun pageBaseName(pageIndex: Int): String = String.format(Locale.ROOT, "page_%04d", pageIndex)

internal fun deleteFileQuietly(path: Path) {
    try {
        Files.deleteIfExists(path)
    } catch (_: Throwable) {
    }
}

internal fun moveFileAtomically(source: Path, target: Path) {
    try {
        Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: FileAlreadyExistsException) {
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
    }
}

internal fun cleanupPartFiles(root: Path) {
    if (!Files.isDirectory(root)) return
    val stream = try {
        Files.walk(root)
    } catch (_: Throwable) {
        return
    }
    try {
        stream.forEach { path ->
            try {
                if (Files.isRegularFile(path) && path.fileName.toString().endsWith(".part")) {
                    deleteFileQuietly(path)
                }
            } catch (_: Throwable) {
            }
        }
    } finally {
        try {
            stream.close()
        } catch (_: Throwable) {
        }
    }
}

internal fun cleanupTaskPartFiles(directory: Path) {
    if (!Files.isDirectory(directory)) return
    val stream = try {
        Files.list(directory)
    } catch (_: Throwable) {
        return
    }
    try {
        stream.forEach { path ->
            try {
                if (Files.isRegularFile(path) && path.fileName.toString().endsWith(".part")) {
                    deleteFileQuietly(path)
                }
            } catch (_: Throwable) {
            }
        }
    } finally {
        try {
            stream.close()
        } catch (_: Throwable) {
        }
    }
}

internal fun deleteDirectoryQuietly(root: Path) {
    if (!Files.exists(root)) return
    val stream = try {
        Files.walk(root)
    } catch (_: Throwable) {
        return
    }
    try {
        stream.sorted(Comparator.reverseOrder()).forEach { path ->
            try {
                Files.deleteIfExists(path)
            } catch (_: Throwable) {
            }
        }
    } finally {
        try {
            stream.close()
        } catch (_: Throwable) {
        }
    }
}
