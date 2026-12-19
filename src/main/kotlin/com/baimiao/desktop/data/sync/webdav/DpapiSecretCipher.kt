package com.baimiao.desktop.data.sync.webdav

import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale

/** Encrypts/decrypts the locally stored WebDAV password. */
interface SecretCipher {
    fun encrypt(plain: String): String
    fun decrypt(encoded: String): String
}

/** Windows platform check shared with the DPAPI branch (`os.name` contains "win"). */
fun isWindowsPlatform(): Boolean =
    System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT).contains("win")

/**
 * Windows uses the current-user DPAPI via JNA Platform (`Crypt32Util.cryptProtectData` /
 * `cryptUnprotectData`) and stores the result as Base64.
 *
 * The Windows desktop build is the only supported target for persisted WebDAV credentials; other
 * platforms fail closed with a readable error instead of pretending that reversible obfuscation
 * is encryption (tests can inject a [SecretCipher] implementation).
 */
class DpapiSecretCipher : SecretCipher {
    override fun encrypt(plain: String): String {
        requireWindows()
        val protected = WindowsDpapi.protect(plain.toByteArray(StandardCharsets.UTF_8))
        return Base64.getEncoder().encodeToString(protected)
    }

    override fun decrypt(encoded: String): String {
        requireWindows()
        val protected = try {
            Base64.getDecoder().decode(encoded)
        } catch (e: IllegalArgumentException) {
            throw WebDavException("保存的 WebDAV 密码格式无效，请重新输入并保存配置。", e)
        }
        return String(WindowsDpapi.unprotect(protected), StandardCharsets.UTF_8)
    }

    private fun requireWindows() {
        if (!isWindowsPlatform()) {
            throw WebDavException("当前平台不支持安全保存 WebDAV 密码（需要 Windows DPAPI）。")
        }
    }
}

/** Keeps JNA DPAPI classes unloaded on non-Windows platforms. */
private object WindowsDpapi {
    fun protect(data: ByteArray): ByteArray =
        com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(data)

    fun unprotect(data: ByteArray): ByteArray =
        com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(data)
}
