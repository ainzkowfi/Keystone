package com.example.core.crypto

import com.google.crypto.tink.subtle.AesGcmJce

/**
 * Authenticated Encryption with Associated Data (AES-256-GCM) powered by Google Tink.
 */
object AeadCipher {
    fun encrypt(keyBytes: ByteArray, plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        require(keyBytes.size == 32) { "AES-256-GCM requires a 32-byte key" }
        val aead = AesGcmJce(keyBytes)
        return aead.encrypt(plaintext, associatedData)
    }

    fun decrypt(keyBytes: ByteArray, ciphertext: ByteArray, associatedData: ByteArray): ByteArray {
        require(keyBytes.size == 32) { "AES-256-GCM requires a 32-byte key" }
        val aead = AesGcmJce(keyBytes)
        return aead.decrypt(ciphertext, associatedData)
    }
}
