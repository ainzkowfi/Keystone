package com.example.core.autofill

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * Computes SHA-256 signing certificate fingerprints locally using PackageManager
 * for offline native app verification in AutofillService and CredentialProviderService.
 */
object AppSignatureHelper {

    fun getPrimarySigningCertSha256(context: Context, packageName: String): String? {
        if (packageName.isBlank()) return null
        return runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signers = info.signingInfo?.apkContentsSigners
                    ?: info.signingInfo?.signingCertificateHistory
                val cert = signers?.firstOrNull()?.toByteArray() ?: return null
                sha256Hex(cert)
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                val cert = info.signatures?.firstOrNull()?.toByteArray() ?: return null
                sha256Hex(cert)
            }
        }.getOrNull()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }
}
