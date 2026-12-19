package com.baimiao.desktop.data.sync.webdav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64

class WebDavConfigStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val configFile: Path
        get() = tempFolder.root.toPath().resolve("webdav-config.json")

    private class FakeCipher : SecretCipher {
        override fun encrypt(plain: String): String {
            val base64 = Base64.getEncoder().encodeToString(plain.toByteArray(StandardCharsets.UTF_8))
            return PREFIX + base64.reversed()
        }

        override fun decrypt(encoded: String): String {
            require(encoded.startsWith(PREFIX)) { "unsupported ciphertext" }
            val base64 = encoded.substring(PREFIX.length).reversed()
            return String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8)
        }

        companion object {
            const val PREFIX = "fake:"
        }
    }

    private fun sampleConfig(
        serverUrl: String = "https://dav.example.com/dav/",
        username: String = "alice",
        password: String = "s3cret-密码-!@#",
        remoteDir: String = "Baimiao",
        fileName: String = "baimiao-sync.json",
    ) = WebDavConfig(
        serverUrl = serverUrl,
        username = username,
        password = password,
        remoteDir = remoteDir,
        fileName = fileName,
    )

    private fun expectWebDavException(block: () -> Unit): WebDavException {
        try {
            block()
        } catch (e: WebDavException) {
            assertTrue(!e.message.isNullOrBlank())
            return e
        }
        throw AssertionError("应当抛出 WebDavException")
    }

    @Test
    fun saveLoadRoundTripAndNormalizesConfig() {
        val store = WebDavConfigStore(configFile, FakeCipher())
        assertFalse(store.exists())
        assertNull(store.load())

        val raw = sampleConfig(
            serverUrl = "  https://dav.example.com/remote.php/dav/files/alice  ",
            remoteDir = "/Sync/子目录/",
            fileName = "baimiao-sync.json",
        )
        store.save(raw)
        assertTrue(store.exists())
        assertEquals(
            WebDavConfig(
                serverUrl = "https://dav.example.com/remote.php/dav/files/alice/",
                username = "alice",
                password = "s3cret-密码-!@#",
                remoteDir = "Sync/子目录",
                fileName = "baimiao-sync.json",
            ),
            store.load(),
        )
    }

    @Test
    fun saveLoadUsesDefaultRemoteDirAndFileName() {
        val store = WebDavConfigStore(configFile, FakeCipher())
        store.save(
            WebDavConfig(
                serverUrl = "https://dav.example.com",
                username = "user",
                password = "pass",
            ),
        )
        val loaded = store.load()
        assertEquals("https://dav.example.com/", loaded?.serverUrl)
        assertEquals("Baimiao", loaded?.remoteDir)
        assertEquals("baimiao-sync.json", loaded?.fileName)
        assertEquals("pass", loaded?.password)
    }

    @Test
    fun savedFileNeverContainsPlaintextPassword() {
        val cipher = FakeCipher()
        val store = WebDavConfigStore(configFile, cipher)
        val password = "PlainPassword-不应出现-98765"
        store.save(sampleConfig(password = password))

        val text = Files.readString(configFile, StandardCharsets.UTF_8)
        assertFalse(text.contains(password))
        assertFalse(text.contains("PlainPassword"))
        assertFalse(text.contains("\"password\""))
        assertTrue(text.contains("\"passwordProtected\""))
        assertTrue(text.contains(cipher.encrypt(password)))
        assertTrue(text.contains("\"version\":1"))
        assertTrue(text.contains("\"serverUrl\":\"https://dav.example.com/dav/\""))
        assertTrue(text.contains("\"username\":\"alice\""))
    }

    @Test
    fun saveAtomicallyOverwritesAndCreatesParentDirectories() {
        val nestedFile = tempFolder.root.toPath().resolve("nested/dir/webdav-config.json")
        val store = WebDavConfigStore(nestedFile, FakeCipher())

        store.save(sampleConfig(serverUrl = "https://one.example.com/", username = "u1", password = "p1"))
        assertEquals("u1", store.load()?.username)

        store.save(sampleConfig(serverUrl = "https://two.example.com/dav", username = "u2", password = "p2"))
        val loaded = store.load()
        assertEquals("https://two.example.com/dav/", loaded?.serverUrl)
        assertEquals("u2", loaded?.username)
        assertEquals("p2", loaded?.password)

        val names = nestedFile.parent.toFile().list()?.toList().orEmpty()
        assertEquals(listOf("webdav-config.json"), names)
    }

    @Test
    fun clearRemovesFileAndIsIdempotent() {
        val store = WebDavConfigStore(configFile, FakeCipher())
        store.save(sampleConfig())
        assertTrue(store.exists())

        store.clear()
        assertFalse(store.exists())
        assertNull(store.load())

        store.clear()
        assertFalse(store.exists())
    }

    @Test
    fun loadReturnsNullForCorruptOrInvalidFiles() {
        val cipher = FakeCipher()
        val store = WebDavConfigStore(configFile, cipher)
        val validProtected = cipher.encrypt("pass")

        Files.writeString(configFile, "{not valid json", StandardCharsets.UTF_8)
        assertNull(store.load())

        Files.writeString(
            configFile,
            """{"version":1,"serverUrl":"https://dav.example.com/","username":"u","remoteDir":"Baimiao","fileName":"baimiao-sync.json","passwordProtected":"wrong-format"}""",
            StandardCharsets.UTF_8,
        )
        assertNull(store.load())

        Files.writeString(
            configFile,
            """{"version":2,"serverUrl":"https://dav.example.com/","username":"u","remoteDir":"Baimiao","fileName":"baimiao-sync.json","passwordProtected":"$validProtected"}""",
            StandardCharsets.UTF_8,
        )
        assertNull(store.load())

        Files.writeString(
            configFile,
            """{"version":1,"serverUrl":"http://dav.example.com/","username":"u","remoteDir":"Baimiao","fileName":"baimiao-sync.json","passwordProtected":"$validProtected"}""",
            StandardCharsets.UTF_8,
        )
        assertNull(store.load())

        Files.writeString(
            configFile,
            """{"version":1,"serverUrl":"https://dav.example.com/","username":"u","remoteDir":"a//b","fileName":"baimiao-sync.json","passwordProtected":"$validProtected"}""",
            StandardCharsets.UTF_8,
        )
        assertNull(store.load())

        Files.writeString(
            configFile,
            """{"version":1,"serverUrl":"https://dav.example.com/","username":"u","passwordProtected":"$validProtected"}""",
            StandardCharsets.UTF_8,
        )
        assertNull(store.load())
    }

    @Test
    fun loadReturnsNullWhenFileIsDirectory() {
        val directory = tempFolder.newFolder("config-dir").toPath()
        val store = WebDavConfigStore(directory, FakeCipher())
        assertFalse(store.exists())
        assertNull(store.load())
    }

    @Test
    fun saveRejectsInvalidConfigAndKeepsExistingFile() {
        val store = WebDavConfigStore(configFile, FakeCipher())
        val invalidConfigs = listOf(
            sampleConfig(serverUrl = "http://dav.example.com/"),
            sampleConfig(remoteDir = "a//b"),
            sampleConfig(fileName = "../evil.json"),
            sampleConfig(fileName = ""),
        )
        for (invalid in invalidConfigs) {
            expectWebDavException { store.save(invalid) }
        }
        assertFalse(store.exists())

        val valid = sampleConfig()
        store.save(valid)
        val before = Files.readString(configFile, StandardCharsets.UTF_8)
        expectWebDavException { store.save(sampleConfig(serverUrl = "http://insecure.example.com/")) }
        val after = Files.readString(configFile, StandardCharsets.UTF_8)
        assertEquals(before, after)
        assertEquals(valid, store.load())
    }

    @Test
    fun saveWrapsCipherFailureWithoutLeakingPassword() {
        val failingCipher = object : SecretCipher {
            override fun encrypt(plain: String): String = throw IllegalStateException("cipher failed")
            override fun decrypt(encoded: String): String = throw IllegalStateException("cipher failed")
        }
        val store = WebDavConfigStore(configFile, failingCipher)
        val password = "do-not-leak-this-password"
        val error = expectWebDavException { store.save(sampleConfig(password = password)) }
        assertTrue(error.message.orEmpty().contains("加密"))
        assertFalse(error.message.orEmpty().contains(password))
        assertFalse(store.exists())
    }

    @Test
    fun defaultCipherStoreRoundTripsOnWindowsAndFailsClosedElsewhere() {
        val password = "默认加密-密码-123"
        val config = sampleConfig(password = password)
        if (!isWindowsPlatform()) {
            val store = WebDavConfigStore(configFile)
            val error = expectWebDavException { store.save(config) }
            assertTrue(error.message.orEmpty().contains("Windows"))
            assertFalse(store.exists())
            assertFalse(Files.exists(configFile))
            return
        }
        val store = WebDavConfigStore(configFile)
        store.save(config)

        val loaded = store.load()
        assertEquals(config, loaded)
        val text = Files.readString(configFile, StandardCharsets.UTF_8)
        assertFalse(text.contains(password))
    }

    @Test
    fun dpapiSecretCipherRoundTripsOnWindowsAndFailsClosedElsewhere() {
        val cipher: SecretCipher = DpapiSecretCipher()
        val plain = "秘密-password-123!"
        if (!isWindowsPlatform()) {
            val error = expectWebDavException { cipher.encrypt(plain) }
            assertTrue(error.message.orEmpty().contains("Windows"))
            val decryptError = expectWebDavException { cipher.decrypt("anything") }
            assertTrue(decryptError.message.orEmpty().contains("Windows"))
            return
        }
        val encrypted = cipher.encrypt(plain)
        assertNotEquals(plain, encrypted)
        assertFalse(encrypted.contains(plain))
        assertEquals(plain, cipher.decrypt(encrypted))

        val encryptedEmpty = cipher.encrypt("")
        assertNotEquals("", encryptedEmpty)
        assertEquals("", cipher.decrypt(encryptedEmpty))
    }

    @Test
    fun platformDetectionMatchesOsName() {
        val expected = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        assertEquals(expected, isWindowsPlatform())
    }

    @Test
    fun webDavConfigToStringNeverExposesPassword() {
        val config = sampleConfig(password = "top-secret-password")
        val text = config.toString()
        assertFalse(text.contains("top-secret-password"))
        assertTrue(text.contains("<redacted>"))
    }
}
