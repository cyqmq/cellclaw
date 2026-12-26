package com.cellclaw.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class WriteOnlyVaultTest {

    private class FakeCipher : FieldCipher {
        override fun encrypt(purpose: String, plaintext: String): String {
            require(purpose == "vault")
            return "enc:v1:" + Base64.getEncoder().encodeToString("$purpose|$plaintext".toByteArray(Charsets.UTF_8))
        }

        override fun decrypt(purpose: String, stored: String): String {
            require(stored.startsWith("enc:v1:"))
            return String(Base64.getDecoder().decode(stored.removePrefix("enc:v1:"))).substringAfter("|")
        }
    }

    @Test
    fun `saves encrypted secrets lists metadata and verifies without exposing plaintext`() {
        val storage = InMemoryVaultStorage()
        val vault = WriteOnlyVault(FakeCipher(), storage)

        assertTrue(vault.save("WiFi密码", "s3cret-pass"))
        assertTrue(vault.save("bank.pin", "8848"))
        assertEquals(2, vault.list().size)
        assertEquals(listOf("WiFi密码", "bank.pin").sorted(), vault.list().map { it.name }.sorted())

        // 存储里只有密文，没有明文
        val raw = storage.keys().joinToString("\n") { storage.get(it).orEmpty() }
        assertFalse(raw.contains("s3cret-pass"))
        assertFalse(raw.contains("8848"))
        assertTrue(raw.contains("enc:v1:"))

        // 只能校验候选值，拿不到明文
        assertTrue(vault.verify("WiFi密码", "s3cret-pass"))
        assertFalse(vault.verify("WiFi密码", "wrong"))
        assertFalse(vault.verify("不存在的条目", "x"))
        assertTrue(vault.exists("bank.pin"))
        assertTrue(vault.remove("bank.pin"))
        assertFalse(vault.exists("bank.pin"))
        assertFalse(vault.remove("bank.pin"))
    }

    @Test
    fun `rejects invalid names empty secrets and never overwrites with empty`() {
        val storage = InMemoryVaultStorage()
        val vault = WriteOnlyVault(FakeCipher(), storage)

        assertFalse(vault.save("", "x"))
        assertFalse(vault.save("bad name!", "x"))
        assertFalse(vault.save("a".repeat(65), "x"))
        assertFalse(vault.save("valid", ""))
        assertTrue(vault.save("valid", "first"))
        assertFalse(vault.save("valid", ""))
        assertTrue(vault.verify("valid", "first"))
        assertTrue(vault.save("valid", "second"))
        assertTrue(vault.verify("valid", "second"))
        assertFalse(vault.verify("valid", "first"))
    }

    @Test
    fun `cipher failure fails closed`() {
        val broken = object : FieldCipher {
            override fun encrypt(purpose: String, plaintext: String): String = throw IllegalStateException("keystore lost")
            override fun decrypt(purpose: String, stored: String): String = throw IllegalStateException("keystore lost")
        }
        val vault = WriteOnlyVault(broken, InMemoryVaultStorage())
        assertFalse(vault.save("x", "y"))
        assertTrue(vault.list().isEmpty())
    }
}
