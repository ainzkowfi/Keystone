package com.example.core.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Manages the Android Keystore AES-256-GCM key used for Biometric Slot B DEK wrapping.
 * Bound to BIOMETRIC_STRONG and automatically invalidated if biometric enrollments change.
 */
class KeystoreBiometricKeyManager(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) {
    private val keyStore: KeyStore
        get() = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    fun hasKey(): Boolean = runCatching {
        keyStore.containsAlias(keyAlias)
    }.getOrDefault(false)

    fun generateKey() {
        deleteKey()
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .build()
        keyGenerator.init(spec)
        keyGenerator.generateKey()
    }

    fun deleteKey() {
        runCatching {
            val ks = keyStore
            if (ks.containsAlias(keyAlias)) {
                ks.deleteEntry(keyAlias)
            }
        }
    }

    /**
     * Throws KeyPermanentlyInvalidatedException if a new fingerprint/biometric was enrolled.
     */
    fun createEncryptCipher(): Cipher {
        if (!hasKey()) {
            generateKey()
        }
        val secretKey = getSecretKey() ?: run {
            generateKey()
            getSecretKey() ?: error("Failed to initialize biometric Keystore key")
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        try {
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        } catch (e: KeyPermanentlyInvalidatedException) {
            deleteKey()
            throw e
        }
        return cipher
    }

    /**
     * Throws KeyPermanentlyInvalidatedException if biometric enrollment changed since wrapping.
     */
    fun createDecryptCipher(iv: ByteArray): Cipher {
        val secretKey = getSecretKey()
            ?: throw KeyPermanentlyInvalidatedException("Biometric Keystore key missing")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(128, iv)
        try {
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
        } catch (e: KeyPermanentlyInvalidatedException) {
            deleteKey()
            throw e
        }
        return cipher
    }

    private fun getSecretKey(): SecretKey? {
        val ks = keyStore
        val entry = ks.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
        return entry?.secretKey
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "keystone_biometric_dek_slot_b_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
