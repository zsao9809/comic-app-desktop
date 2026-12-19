package com.baimiao.desktop.preview.jm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JmCoreCryptoTest {

    @Test
    fun `token is deterministic and tokenparam carries timestamp and version`() {
        val ts = 1_700_000_000L
        val first = JmCrypto.token(ts)
        val second = JmCrypto.token(ts)

        assertEquals(first, second)
        assertEquals(32, first.first.length)
        assertTrue(first.first.all { it in "0123456789abcdef" })
        assertEquals(JmCrypto.md5Hex("$ts${JmConstants.TOKEN_SECRET}"), first.first)
        assertEquals("$ts,${JmConstants.APP_VERSION}", first.second)
        assertNotEquals(first.first, JmCrypto.token(ts + 1).first)

        val custom = JmCrypto.token(ts, secret = "unit-test-secret", version = "1.2.3")
        assertEquals(JmCrypto.md5Hex("${ts}unit-test-secret"), custom.first)
        assertEquals("$ts,1.2.3", custom.second)
    }

    @Test
    fun `api and domain payloads decrypt roundtrip with derived keys`() {
        val ts = 1_700_000_123L
        val apiPlain = """{"id":"350234","name":"测试作品"}"""
        val encodedApi = jmEncryptApiData(apiPlain, ts)
        assertEquals(apiPlain, JmCrypto.decryptApiData(encodedApi, ts))
        assertEquals("", JmCrypto.decryptApiData(jmEncryptApiData("", ts), ts))

        val domainPlain = """{"Server":["a.example.com","b.example.com"]}"""
        val encodedDomain = jmEncryptDomainList(domainPlain)
        assertEquals(domainPlain, JmCrypto.decryptDomainList(encodedDomain))
    }
}
