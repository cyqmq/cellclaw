package com.cellclaw.config

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypts/decrypts API keys using the Android Keystore.
 *
 * 系统更新 / 备份恢复后 Keystore 密钥可能丢失，所有读写都做降级处理：
 * 读取失败返回 null，绝不因解密异常让应用崩溃。
 */
@Singleton
class SecureKeyStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("cellclaw_secure", Context.MODE_PRIVATE)

    private val keyStore: KeyStore? by lazy {
        runCatching {
            KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        }.onFailure {
            Log.w(TAG, "Android Keystore unavailable: ${it.javaClass.simpleName}")
        }.getOrNull()
    }

    fun storeApiKey(provider: String, apiKey: String) {
        runCatching {
            val secretKey = getOrCreateKey(provider) ?: return@runCatching
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)

            val encrypted = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
            val iv = cipher.iv

            prefs.edit()
                .putString("${provider}_key", Base64.encodeToString(encrypted, Base64.DEFAULT))
                .putString("${provider}_iv", Base64.encodeToString(iv, Base64.DEFAULT))
                .apply()
        }.onFailure {
            Log.w(TAG, "Unable to store API key for $provider: ${it.javaClass.simpleName}")
        }
    }

    fun getApiKey(provider: String): String? = runCatching {
        val encryptedB64 = prefs.getString("${provider}_key", null) ?: return@runCatching null
        val ivB64 = prefs.getString("${provider}_iv", null) ?: return@runCatching null

        val encrypted = Base64.decode(encryptedB64, Base64.DEFAULT)
        val iv = Base64.decode(ivB64, Base64.DEFAULT)

        // 不要用 getOrCreateKey：密钥被系统清除时新建密钥也无法解密旧数据
        val secretKey = getExistingKey(provider) ?: return@runCatching null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH, iv))

        val decrypted = cipher.doFinal(encrypted)
        String(decrypted, Charsets.UTF_8)
    }.onFailure {
        Log.w(TAG, "Unable to decrypt API key for $provider: ${it.javaClass.simpleName}")
    }.getOrNull()

    /** 真正尝试解密一次，避免 Keystore 密钥丢失后仍误报「已配置」 */
    fun hasApiKey(provider: String): Boolean = !getApiKey(provider).isNullOrBlank()

    fun deleteApiKey(provider: String) {
        runCatching {
            prefs.edit()
                .remove("${provider}_key")
                .remove("${provider}_iv")
                .apply()
            val ks = keyStore ?: return@runCatching
            if (ks.containsAlias(keyAlias(provider))) {
                ks.deleteEntry(keyAlias(provider))
            }
        }.onFailure {
            Log.w(TAG, "Unable to delete API key for $provider: ${it.javaClass.simpleName}")
        }
    }

    private fun getExistingKey(provider: String): SecretKey? = runCatching {
        val ks = keyStore ?: return@runCatching null
        val alias = keyAlias(provider)
        if (!ks.containsAlias(alias)) return@runCatching null
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }.getOrNull()

    private fun getOrCreateKey(provider: String): SecretKey? = runCatching {
        getExistingKey(provider)?.let { return@runCatching it }
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER
        )
        keyGenerator.init(
            KeyGenParameterSpec.Builder(
                keyAlias(provider),
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        keyGenerator.generateKey()
    }.onFailure {
        Log.w(TAG, "Unable to create Keystore key for $provider: ${it.javaClass.simpleName}")
    }.getOrNull()

    private fun keyAlias(provider: String) = "cellclaw_${provider}_key"

    companion object {
        private const val TAG = "SecureKeyStore"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH = 128
    }
}
