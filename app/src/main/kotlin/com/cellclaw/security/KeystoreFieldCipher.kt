package com.cellclaw.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyFactory
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Android Keystore 包裹 DEK + HKDF 派生的字段级 AES-GCM 加密。
 * - 主密钥（KEK）优先尝试 StrongBox，不支持时回退 TEE/系统 Keystore
 * - 随机 DEK 由 KEK 包裹后保存；每个用途（memory / audit / knowledge）经 HKDF 派生独立密钥
 * - 数据以 `enc:v1:<iv>:<ciphertext>` 形式保存，旧明文读取保持兼容
 */
@Singleton
class KeystoreFieldCipher @Inject constructor(
    @ApplicationContext private val context: Context
) : FieldCipher {

    private val prefs = context.getSharedPreferences("cellclaw_crypto", Context.MODE_PRIVATE)
    private val keyStore: KeyStore? by lazy {
        runCatching { KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) } }
            .onFailure { Log.w(TAG, "Keystore unavailable: ${it.javaClass.simpleName}") }
            .getOrNull()
    }
    private val random = SecureRandom()

    @Volatile
    private var cachedDek: ByteArray? = null

    override fun encrypt(purpose: String, plaintext: String): String {
        if (plaintext.isEmpty()) return plaintext
        return runCatching {
            val key = deriveKey(purpose)
            val iv = ByteArray(GCM_IV_LENGTH).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH, iv))
            val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            "$PREFIX${Base64.encodeToString(iv, Base64.NO_WRAP)}:${Base64.encodeToString(ciphertext, Base64.NO_WRAP)}"
        }.onFailure {
            Log.w(TAG, "Field encryption failed for $purpose: ${it.javaClass.simpleName}")
        }.getOrDefault(plaintext)
    }

    override fun decrypt(purpose: String, stored: String): String {
        if (stored.isEmpty() || !stored.startsWith(PREFIX)) return stored
        return runCatching {
            val payload = stored.removePrefix(PREFIX)
            val separator = payload.indexOf(':')
            if (separator <= 0) return@runCatching ""
            val iv = Base64.decode(payload.substring(0, separator), Base64.NO_WRAP)
            val ciphertext = Base64.decode(payload.substring(separator + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(purpose), GCMParameterSpec(GCM_TAG_LENGTH, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.onFailure {
            Log.w(TAG, "Field decryption failed for $purpose: ${it.javaClass.simpleName}")
        }.getOrDefault("")
    }

    /** 尽力返回 Keystore 主密钥的安全级别（StrongBox / TEE / 未知）。 */
    fun securityLevel(): String {
        return runCatching {
            val key = getOrCreateWrappingKey() ?: return@runCatching "不可用"
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@runCatching "Keystore"
            val factory = KeyFactory.getInstance(key.algorithm, KEYSTORE_PROVIDER)
            val info = runCatching { factory.getKeySpec(key, KeyInfo::class.java) }.getOrNull()
            when (info?.securityLevel) {
                KeyProperties.SECURITY_LEVEL_STRONGBOX -> "StrongBox"
                KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "TEE"
                else -> "软件 Keystore"
            }
        }.getOrDefault("Keystore")
    }

    private fun deriveKey(purpose: String): SecretKey {
        val dek = getOrCreateDek()
        val prk = hmacSha256(HKDF_SALT, dek)
        val info = "cellclaw-field-v1:$purpose".toByteArray(Charsets.UTF_8)
        val okm = hmacSha256(prk, info + byteArrayOf(1))
        return SecretKeySpec(okm.copyOf(32), "AES")
    }

    private fun getOrCreateDek(): ByteArray {
        cachedDek?.let { return it }
        synchronized(this) {
            cachedDek?.let { return it }
            val existing = prefs.getString(KEY_WRAPPED_DEK, null)
            val existingIv = prefs.getString(KEY_WRAPPED_DEK_IV, null)
            if (existing != null && existingIv != null) {
                val unwrapped = runCatching {
                    val wrappingKey = getOrCreateWrappingKey() ?: error("wrapping key unavailable")
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(
                        Cipher.DECRYPT_MODE,
                        wrappingKey,
                        GCMParameterSpec(GCM_TAG_LENGTH, Base64.decode(existingIv, Base64.NO_WRAP))
                    )
                    cipher.doFinal(Base64.decode(existing, Base64.NO_WRAP))
                }.getOrNull()
                if (unwrapped != null && unwrapped.size == 32) {
                    cachedDek = unwrapped
                    return unwrapped
                }
            }
            // 首次创建，或 Keystore 密钥丢失后重建 DEK（旧密文将无法解密，读取时安全降级为空）
            val fresh = ByteArray(32).also { random.nextBytes(it) }
            runCatching {
                val wrappingKey = getOrCreateWrappingKey() ?: return@runCatching
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, wrappingKey)
                val wrapped = cipher.doFinal(fresh)
                prefs.edit()
                    .putString(KEY_WRAPPED_DEK, Base64.encodeToString(wrapped, Base64.NO_WRAP))
                    .putString(KEY_WRAPPED_DEK_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                    .apply()
            }.onFailure { Log.w(TAG, "Unable to persist wrapped DEK: ${it.javaClass.simpleName}") }
            cachedDek = fresh
            return fresh
        }
    }

    private fun getOrCreateWrappingKey(): SecretKey? {
        val ks = keyStore ?: return null
        val alias = WRAPPING_KEY_ALIAS
        if (ks.containsAlias(alias)) {
            return (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        }
        return runCatching {
            generateWrappingKey(strongBox = shouldTryStrongBox())
        }.recoverCatching {
            generateWrappingKey(strongBox = false)
        }.getOrNull()
    }

    private fun shouldTryStrongBox(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.packageManager.hasSystemFeature("android.hardware.strongbox_keystore")

    private fun generateWrappingKey(strongBox: Boolean): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val builder = KeyGenParameterSpec.Builder(
            WRAPPING_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        generator.init(builder.build())
        return generator.generateKey()
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    companion object {
        private const val TAG = "FieldCipher"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH = 128
        private const val GCM_IV_LENGTH = 12
        private const val PREFIX = "enc:v1:"
        private const val WRAPPING_KEY_ALIAS = "cellclaw_dek_wrapper"
        private const val KEY_WRAPPED_DEK = "wrapped_dek"
        private const val KEY_WRAPPED_DEK_IV = "wrapped_dek_iv"
        private val HKDF_SALT = "cellclaw-field-salt-v1".toByteArray(Charsets.UTF_8)
    }
}
