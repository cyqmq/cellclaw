package com.cellclaw.security

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

interface VaultStorage {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>
}

class InMemoryVaultStorage : VaultStorage {
    private val map = ConcurrentHashMap<String, String>()
    override fun get(key: String): String? = map[key]
    override fun put(key: String, value: String) {
        map[key] = value
    }
    override fun remove(key: String) {
        map.remove(key)
    }
    override fun keys(): Set<String> = map.keys.toSet()
}

@Serializable
data class VaultMeta(val name: String, val updatedAt: Long)

/**
 * 只写保险库：密码/密钥以字段级加密保存，对外不提供任何读取或导出明文的方法。
 * 只能列出条目、删除条目，或用候选值做常量时间校验（只返回 true/false）。
 */
@Singleton
class WriteOnlyVault private constructor(
    private val cipher: FieldCipher,
    private val storage: VaultStorage,
    private val clock: () -> Long
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        cipher: FieldCipher
    ) : this(
        cipher,
        SharedPrefsVaultStorage(context.getSharedPreferences("cellclaw_vault", Context.MODE_PRIVATE)),
        System::currentTimeMillis
    )

    internal constructor(cipher: FieldCipher, storage: VaultStorage) : this(
        cipher,
        storage,
        System::currentTimeMillis
    )

    fun save(name: String, secret: String): Boolean {
        val clean = normalize(name) ?: return false
        if (secret.isEmpty()) return false
        val encrypted = runCatching { cipher.encrypt(PURPOSE, secret) }.getOrNull() ?: return false
        val meta = Json.encodeToString(VaultMeta.serializer(), VaultMeta(clean, clock()))
        storage.put(secretKey(clean), encrypted)
        storage.put(metaKey(clean), meta)
        return true
    }

    fun list(): List<VaultMeta> = storage.keys()
        .filter { it.startsWith(PREFIX_META) }
        .mapNotNull { key ->
            storage.get(key)?.let { raw -> runCatching { Json.decodeFromString<VaultMeta>(raw) }.getOrNull() }
        }
        .sortedBy { it.name }

    fun exists(name: String): Boolean {
        val clean = normalize(name) ?: return false
        return storage.get(secretKey(clean)) != null
    }

    fun remove(name: String): Boolean {
        val clean = normalize(name) ?: return false
        if (storage.get(secretKey(clean)) == null) return false
        storage.remove(secretKey(clean))
        storage.remove(metaKey(clean))
        return true
    }

    /** 只返回是否匹配，绝不返回明文。 */
    fun verify(name: String, candidate: String): Boolean {
        val clean = normalize(name) ?: return false
        val stored = storage.get(secretKey(clean)) ?: return false
        val plain = runCatching { cipher.decrypt(PURPOSE, stored) }.getOrNull() ?: return false
        return MessageDigest.isEqual(plain.toByteArray(Charsets.UTF_8), candidate.toByteArray(Charsets.UTF_8))
    }

    private fun normalize(name: String): String? =
        name.trim().takeIf { it.isNotEmpty() && it.length <= 64 && NAME_REGEX.matches(it) }

    private fun secretKey(name: String) = "$PREFIX_SECRET$name"
    private fun metaKey(name: String) = "$PREFIX_META$name"

    private class SharedPrefsVaultStorage(private val prefs: SharedPreferences) : VaultStorage {
        override fun get(key: String): String? = prefs.getString(key, null)
        override fun put(key: String, value: String) {
            prefs.edit().putString(key, value).apply()
        }
        override fun remove(key: String) {
            prefs.edit().remove(key).apply()
        }
        override fun keys(): Set<String> = prefs.all.keys.toSet()
    }

    companion object {
        private const val PURPOSE = "vault"
        private const val PREFIX_SECRET = "v:"
        private const val PREFIX_META = "m:"
        private val NAME_REGEX = Regex("[A-Za-z0-9_.\\-\\u4e00-\\u9fff]{1,64}")
    }
}
