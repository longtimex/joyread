package com.joyread.android.data.auth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A2 / M4：令牌加密存储。
 *
 * access / refresh token 原本以明文躺在 SharedPreferences 里，root 设备或
 * `adb backup`（虽然已关 allowBackup）都能直接读走。
 * 这里用 Android Keystore 里的 AES-256-GCM 密钥加密后再落盘：
 * - 密钥由系统安全硬件托管，应用只能"用"不能"读"，导出备份也解不开；
 * - 密文格式 `v1:Base64(iv + ciphertext)`，带版本前缀，方便以后换算法；
 * - 旧版本写下的明文（没有前缀）仍可读，第一次写入时自动升级为密文。
 *
 * 所有异常都吞掉并回退到明文：Keystore 在极少数机型/模拟器上不可用，
 * 这种情况下宁可少一层加密，也不能让用户直接无法登录。
 */
@Singleton
class SecureTokenCipher @Inject constructor() {

    private val keyStore: KeyStore? by lazy {
        try {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        } catch (_: Exception) {
            null
        }
    }

    fun encrypt(plain: String): String? {
        if (plain.isBlank()) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey() ?: return null)
            val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val payload = cipher.iv + encrypted
            PREFIX + Base64.encodeToString(payload, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * @return 解密后的明文；无法解密（密钥失效、数据损坏）时返回 null，
     *         调用方应把它当作"没有令牌"处理，让用户重新登录。
     */
    fun decrypt(stored: String): String? {
        if (stored.isBlank()) return null
        if (!stored.startsWith(PREFIX)) return stored // 旧版本明文，直接可用
        return try {
            val payload = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            if (payload.size <= IV_LENGTH) return null
            val iv = payload.copyOfRange(0, IV_LENGTH)
            val body = payload.copyOfRange(IV_LENGTH, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey() ?: return null, GCMParameterSpec(128, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrCreateKey(): SecretKey? = try {
        val store = keyStore ?: return null
        (store.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey ?: run {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generator.generateKey()
        }
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "joyread_token_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH = 12
        const val PREFIX = "v1:"
    }
}
