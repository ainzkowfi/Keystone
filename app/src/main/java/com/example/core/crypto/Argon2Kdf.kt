package com.example.core.crypto

import com.lambdapioneer.argon2kt.Argon2Kt
import com.lambdapioneer.argon2kt.Argon2Mode
import java.nio.ByteBuffer
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class Argon2Params(
    val mCostKiB: Int = DEFAULT_M_COST_KIB,
    val tCostIterations: Int = DEFAULT_T_COST,
    val parallelism: Int = DEFAULT_PARALLELISM,
    val hashLengthBytes: Int = 32
) {
    companion object {
        // OWASP minimum baseline: 19 MiB (19456 KiB), 2 iterations, 1 lane.
        // Default uses 32 MiB / 3 iterations for ~350ms unlock on modern mobile CPUs.
        const val DEFAULT_M_COST_KIB = 32768
        const val DEFAULT_T_COST = 3
        const val DEFAULT_PARALLELISM = 1
    }
}

data class KdfBenchmarkResult(
    val elapsedMs: Long,
    val params: Argon2Params
)

interface KeyDerivationEngine {
    fun deriveKey(passwordChars: CharArray, salt: ByteArray, params: Argon2Params): ByteArray
}

/**
 * Production Argon2id KDF backed by Argon2Kt using direct-allocated ByteBuffers
 * outside the JVM heap for reliable zeroization.
 */
class Argon2KeyDerivationEngine : KeyDerivationEngine {
    private val argon2Kt by lazy { Argon2Kt() }

    override fun deriveKey(
        passwordChars: CharArray,
        salt: ByteArray,
        params: Argon2Params
    ): ByteArray {
        val passwordBuffer = MemoryWipe.charArrayToDirectUtf8Buffer(passwordChars)
        val saltBuffer = ByteBuffer.allocateDirect(salt.size).apply {
            put(salt)
            flip()
        }
        return try {
            val result = argon2Kt.hash(
                mode = Argon2Mode.ARGON2_ID,
                password = passwordBuffer,
                salt = saltBuffer,
                tCostInIterations = params.tCostIterations,
                mCostInKibibyte = params.mCostKiB,
                parallelism = params.parallelism,
                hashLengthInBytes = params.hashLengthBytes
            )
            result.rawHashAsByteArray().copyOf()
        } finally {
            MemoryWipe.wipe(passwordBuffer)
            MemoryWipe.wipe(saltBuffer)
        }
    }

    fun benchmarkOptimalParams(): KdfBenchmarkResult {
        val samplePwd = "keystone-benchmark-probe".toCharArray()
        val sampleSalt = MemoryWipe.randomBytes(16)
        return try {
            var candidate = Argon2Params(mCostKiB = 32768, tCostIterations = 3, parallelism = 1)
            val start = System.nanoTime()
            val derived = deriveKey(samplePwd, sampleSalt, candidate)
            MemoryWipe.wipe(derived)
            val elapsedMs = (System.nanoTime() - start) / 1_000_000L

            if (elapsedMs < 250L) {
                candidate = Argon2Params(mCostKiB = 49152, tCostIterations = 4, parallelism = 1)
            } else if (elapsedMs > 750L) {
                candidate = Argon2Params(mCostKiB = 19456, tCostIterations = 2, parallelism = 1)
            }
            KdfBenchmarkResult(elapsedMs = elapsedMs, params = candidate)
        } finally {
            MemoryWipe.wipe(samplePwd)
            MemoryWipe.wipe(sampleSalt)
        }
    }
}

/**
 * Pure JVM PBKDF2 engine used only in Robolectric/JVM unit tests where native libargon2kt.so
 * is unavailable on the host OS. Never used in production APK builds.
 */
class JvmFallbackTestKeyDerivationEngine : KeyDerivationEngine {
    override fun deriveKey(
        passwordChars: CharArray,
        salt: ByteArray,
        params: Argon2Params
    ): ByteArray {
        val spec = PBEKeySpec(passwordChars, salt, 10_000, params.hashLengthBytes * 8)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec)
                .encoded
        } finally {
            spec.clearPassword()
        }
    }
}
