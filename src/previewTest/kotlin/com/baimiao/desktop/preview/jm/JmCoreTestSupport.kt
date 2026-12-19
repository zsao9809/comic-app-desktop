package com.baimiao.desktop.preview.jm

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** Dynamic AES/ECB/NoPadding encryption helper for roundtrip tests; never prints key material. */
internal fun jmEncryptPayload(plain: String, keyHex: String): String {
    val key = SecretKeySpec(keyHex.toByteArray(Charsets.UTF_8), "AES")
    val cipher = Cipher.getInstance("AES/ECB/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key)
    val bytes = plain.toByteArray(Charsets.UTF_8)
    val pad = 16 - (bytes.size % 16)
    val padded = bytes.copyOf(bytes.size + pad)
    for (i in bytes.size until padded.size) padded[i] = pad.toByte()
    return Base64.getEncoder().encodeToString(cipher.doFinal(padded))
}

internal fun jmEncryptApiData(plain: String, ts: Long): String =
    jmEncryptPayload(plain, JmCrypto.md5Hex("$ts${JmConstants.TOKEN_SECRET}"))

internal fun jmEncryptDomainList(plain: String): String =
    jmEncryptPayload(plain, JmCrypto.md5Hex(JmConstants.DOMAIN_SECRET))

internal fun jmDomainListPayload(vararg hosts: String): String {
    val servers = hosts.joinToString(",") { host -> "\"$host\"" }
    return jmEncryptDomainList("{\"Server\":[$servers]}")
}
