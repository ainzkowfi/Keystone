package com.example.core.vault

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import java.util.UUID

enum class VaultEntryType {
    LOGIN,
    SECRET,
    PASSKEY,
    NOTE
}

@Serializable
@Entity(
    tableName = "vault_entries",
    indices = [
        Index(value = ["webDomain"]),
        Index(value = ["appPackageName"]),
        Index(value = ["passkeyRpId"]),
        Index(value = ["type"])
    ]
)
data class VaultEntryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val type: String = VaultEntryType.LOGIN.name,
    val title: String,
    val username: String = "",
    val password: String = "",
    val totpSecret: String = "",
    val totpDigits: Int = 6,
    val totpPeriod: Int = 30,
    val totpAlgorithm: String = "SHA1",
    val webDomain: String = "",
    val appPackageName: String = "",
    val appSigningCertSha256: String = "",
    val passkeyRpId: String = "",
    val passkeyUserId: String = "",
    val passkeyCredentialId: String = "",
    val passkeyPrivateKeyDerB64: String = "",
    val passkeyPublicKeyCoseB64: String = "",
    val passkeySignCount: Long = 0L,
    val secretValue: String = "",
    val secretCategory: String = "",
    val notes: String = "",
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastUsedAt: Long = 0L
) {
    fun entryType(): VaultEntryType =
        runCatching { VaultEntryType.valueOf(type) }.getOrDefault(VaultEntryType.LOGIN)

    fun hasTotp(): Boolean = totpSecret.isNotBlank()
    fun hasPasskey(): Boolean = passkeyCredentialId.isNotBlank() && passkeyPrivateKeyDerB64.isNotBlank()
    fun hasSecret(): Boolean = secretValue.isNotBlank()

    fun linkedPackages(): List<String> = parseCommaList(appPackageName)

    fun linkedSigningCerts(): List<String> = parseCommaList(appSigningCertSha256)

    companion object {
        fun parseCommaList(raw: String): List<String> =
            raw.split(',', '\n', ';')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()

        fun joinCommaList(items: Iterable<String>): String =
            items.map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(", ")
    }
}

@Serializable
@Entity(
    tableName = "domain_aliases",
    indices = [
        Index(value = ["packageName", "webDomain"], unique = true)
    ]
)
data class DomainAliasEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val packageName: String,
    val signingCertSha256: String,
    val webDomain: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class VaultBackupPayload(
    val formatVersion: Int = 1,
    val exportedAtMillis: Long,
    val entries: List<VaultEntryEntity>,
    val aliases: List<DomainAliasEntity> = emptyList()
)
