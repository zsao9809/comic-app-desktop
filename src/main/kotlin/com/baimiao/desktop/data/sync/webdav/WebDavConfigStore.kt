package com.baimiao.desktop.data.sync.webdav

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

private const val CONFIG_FILE_VERSION = 1

@Serializable
private data class StoredWebDavConfig(
    val version: Int,
    val serverUrl: String,
    val username: String,
    val remoteDir: String,
    val fileName: String,
    val passwordProtected: String,
)

/**
 * Local WebDAV configuration store.
 *
 * The password is only ever written encrypted by [SecretCipher] (`passwordProtected`); the file
 * never contains the plaintext password. Writes go to a temp file in the same directory and are
 * moved into place atomically (falling back to a non-atomic replace when unsupported).
 */
class WebDavConfigStore(
    private val file: Path,
    private val cipher: SecretCipher = DpapiSecretCipher(),
) {
    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Returns null when the file is missing, corrupted, invalid, or cannot be decrypted. */
    fun load(): WebDavConfig? = synchronized(lock) {
        if (!Files.isRegularFile(file)) {
            null
        } else {
            try {
                val text = Files.readString(file, StandardCharsets.UTF_8)
                val stored = json.decodeFromString(StoredWebDavConfig.serializer(), text)
                if (stored.version != CONFIG_FILE_VERSION) {
                    null
                } else {
                    val password = cipher.decrypt(stored.passwordProtected)
                    WebDavPaths.normalize(
                        WebDavConfig(
                            serverUrl = stored.serverUrl,
                            username = stored.username,
                            password = password,
                            remoteDir = stored.remoteDir,
                            fileName = stored.fileName,
                        ),
                    )
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    /** Normalizes [config], encrypts the password and atomically writes the JSON file. */
    fun save(config: WebDavConfig) {
        val normalized = WebDavPaths.normalize(config)
        synchronized(lock) {
            val passwordProtected = try {
                cipher.encrypt(normalized.password)
            } catch (e: WebDavException) {
                throw e
            } catch (e: Exception) {
                throw WebDavException("无法加密保存 WebDAV 密码。", e)
            }
            val stored = StoredWebDavConfig(
                version = CONFIG_FILE_VERSION,
                serverUrl = normalized.serverUrl,
                username = normalized.username,
                remoteDir = normalized.remoteDir,
                fileName = normalized.fileName,
                passwordProtected = passwordProtected,
            )
            val text = try {
                json.encodeToString(StoredWebDavConfig.serializer(), stored)
            } catch (e: Exception) {
                throw WebDavException("无法生成 WebDAV 配置文件。", e)
            }
            writeAtomically(text)
        }
    }

    fun clear() {
        synchronized(lock) {
            try {
                Files.deleteIfExists(file)
            } catch (_: IOException) {
                // Ignore deletion failures; exists()/load() reflect the remaining state safely.
            }
        }
    }

    fun exists(): Boolean = synchronized(lock) {
        Files.isRegularFile(file)
    }

    private fun writeAtomically(text: String) {
        try {
            val target = file.toAbsolutePath()
            val parent = target.parent
                ?: throw WebDavException("WebDAV 配置文件路径无效。")
            Files.createDirectories(parent)
            val temp = Files.createTempFile(parent, ".webdav-config-", ".tmp")
            try {
                Files.writeString(temp, text, StandardCharsets.UTF_8)
                try {
                    Files.move(
                        temp,
                        target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                runCatching { Files.deleteIfExists(temp) }
            }
        } catch (e: WebDavException) {
            throw e
        } catch (e: IOException) {
            throw WebDavException("无法保存 WebDAV 配置：${e.message ?: "文件写入失败"}", e)
        } catch (e: Exception) {
            throw WebDavException("无法保存 WebDAV 配置。", e)
        }
    }
}
