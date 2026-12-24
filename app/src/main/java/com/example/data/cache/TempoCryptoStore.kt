package com.example.data.cache

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware/OS-backed AES-256-GCM encryption helper using AndroidKeyStore.
 * Payload format: [12-byte IV][ciphertext + 16-byte GCM authentication tag].
 * Zero hardcoded keys or plaintext disk secrets.
 */
object TempoCryptoStore {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "tempo_asset_cache_aes_gcm_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH_BYTES = 12
    private const val GCM_TAG_BITS = 128

    @Synchronized
    private fun getOrCreateKey(): SecretKey? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (existing != null) return@runCatching existing.secretKey

            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            generator.init(spec)
            generator.generateKey()
        }.getOrNull()
    }

    /**
     * Encrypts [plaintext] into `[12-byte IV][ciphertext + GCM tag]`.
     * Returns null if keystore access fails.
     */
    fun encrypt(plaintext: ByteArray): ByteArray? {
        val key = getOrCreateKey() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            if (iv.size != IV_LENGTH_BYTES) return@runCatching null
            val cipherText = cipher.doFinal(plaintext)
            ByteArray(IV_LENGTH_BYTES + cipherText.size).also { out ->
                System.arraycopy(iv, 0, out, 0, IV_LENGTH_BYTES)
                System.arraycopy(cipherText, 0, out, IV_LENGTH_BYTES, cipherText.size)
            }
        }.getOrNull()
    }

    /**
     * Decrypts a `[12-byte IV][ciphertext + GCM tag]` payload.
     * Returns null on malformed, truncated, or tampered data.
     */
    fun decrypt(payload: ByteArray): ByteArray? {
        if (payload.size <= IV_LENGTH_BYTES + 16) return null
        val key = getOrCreateKey() ?: return null
        return runCatching {
            val iv = payload.copyOfRange(0, IV_LENGTH_BYTES)
            val cipherText = payload.copyOfRange(IV_LENGTH_BYTES, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(cipherText)
        }.getOrNull()
    }
}
