package com.example.core.crypto

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Arrays

object MemoryWipe {
    private val secureRandom = SecureRandom()

    fun wipe(bytes: ByteArray?) {
        if (bytes != null) {
            Arrays.fill(bytes, 0.toByte())
        }
    }

    fun wipe(chars: CharArray?) {
        if (chars != null) {
            Arrays.fill(chars, '\u0000')
        }
    }

    fun wipe(buffer: ByteBuffer?) {
        if (buffer == null) return
        val dup = buffer.duplicate()
        dup.clear()
        while (dup.hasRemaining()) {
            dup.put(0.toByte())
        }
    }

    /**
     * Encodes a CharArray into UTF-8 bytes without creating an immutable String on the JVM heap.
     * Caller is responsible for wiping the returned ByteArray after use.
     */
    fun charArrayToUtf8Bytes(chars: CharArray): ByteArray {
        val charBuffer = CharBuffer.wrap(chars)
        val byteBuffer = StandardCharsets.UTF_8.encode(charBuffer)
        val result = ByteArray(byteBuffer.remaining())
        byteBuffer.get(result)
        wipe(byteBuffer)
        return result
    }

    fun charArrayToDirectUtf8Buffer(chars: CharArray): ByteBuffer {
        val bytes = charArrayToUtf8Bytes(chars)
        return try {
            ByteBuffer.allocateDirect(bytes.size).apply {
                put(bytes)
                flip()
            }
        } finally {
            wipe(bytes)
        }
    }

    fun randomBytes(size: Int): ByteArray {
        val out = ByteArray(size)
        secureRandom.nextBytes(out)
        return out
    }
}
