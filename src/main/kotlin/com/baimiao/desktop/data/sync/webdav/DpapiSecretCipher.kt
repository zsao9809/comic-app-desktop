package com.baimiao.desktop.data.sync.webdav

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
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
 * On non-Windows systems (development/tests) it falls back to a reversible XOR + Base64 encoding
 * keyed from local machine/user properties. That fallback only keeps the file from containing the
 * plaintext password; it is NOT strong protection and must not be treated as secure encryption.
 */
class DpapiSecretCipher : SecretCipher {
    override fun encrypt(plain: String): String {
        val plainBytes = plain.toByteArray(StandardCharsets.UTF_8)
        return if (isWindowsPlatform()) {
            val protected = WindowsDpapi.protect(plainBytes)
            Base64.getEncoder().encodeToString(protected)
        } else {
            NonWindowsFallback.encrypt(plainBytes)
        }
    }

    override fun decrypt(encoded: String): String {
        val plainBytes = if (isWindowsPlatform()) {
            val protected = try {
                Base64.getDecoder().decode(encoded)
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("保存的密码格式无效。", e)
            }
            WindowsDpapi.unprotect(protected)
        } else {
            NonWindowsFallback.decrypt(encoded)
        }
        return String(plainBytes, StandardCharsets.UTF_8)
    }
}

/** Keeps JNA DPAPI classes unloaded on non-Windows platforms. */
private object WindowsDpapi {
    fun protect(data: ByteArray): ByteArray =
        com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(data)

    fun unprotect(data: ByteArray): ByteArray =
        com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(data)
}

/**
 * Non-Windows compatibility encoding only: XOR with a SHA-256 key derived from machine/user
 * properties, then Base64 with a version prefix. Reversible by design; not secure encryption.
 */
private object NonWindowsFallback {
    private const val PREFIX = "baimiao-local-v1:"

    fun encrypt(plain: ByteArray): String {
        val encoded = Base64.getEncoder().encodeToString(xor(plain))
        return PREFIX + encoded
    }

    fun decrypt(encoded: String): String {
        if (!encoded.startsWith(PREFIX)) {
            throw IllegalArgumentException("保存的密码格式无效。")
        }
        val raw = try {
            Base64.getDecoder().decode(encoded.substring(PREFIX.length))
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("保存的密码格式无效。", e)
        }
        return String(xor(raw), StandardCharsets.UTF_8)
    }

    private fun xor(input: ByteArray): ByteArray {
        val key = key()
        val output = ByteArray(input.size)
        for (index in input.indices) {
            output[index] = (input[index].toInt() xor key[index % key.size].toInt()).toByte()
        }
        return output
    }

    private fun key(): ByteArray {
        val material = buildString {
            append("Baimiao-WebDAV|")
            append(System.getProperty("os.name").orEmpty())
            append('|')
            append(System.getProperty("user.name").orEmpty())
            append('|')
            append(System.getProperty("user.home").orEmpty())
            append('|')
            append(System.getenv("COMPUTERNAME").orEmpty())
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(StandardCharsets.UTF_8))
    }
}
