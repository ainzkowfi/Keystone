package com.example.core.vault

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VaultEntryDao {
    @Query("SELECT * FROM vault_entries ORDER BY favorite DESC, updatedAt DESC")
    fun observeAllEntries(): Flow<List<VaultEntryEntity>>

    @Query("SELECT * FROM vault_entries ORDER BY favorite DESC, updatedAt DESC")
    suspend fun getAllEntriesOnce(): List<VaultEntryEntity>

    @Query("SELECT * FROM vault_entries WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): VaultEntryEntity?

    @Query("SELECT * FROM vault_entries WHERE passkeyRpId = :rpId AND passkeyCredentialId != ''")
    suspend fun getPasskeysByRpId(rpId: String): List<VaultEntryEntity>

    @Query("SELECT * FROM vault_entries WHERE passkeyCredentialId = :credentialId LIMIT 1")
    suspend fun getByCredentialId(credentialId: String): VaultEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: VaultEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<VaultEntryEntity>)

    @Update
    suspend fun update(entry: VaultEntryEntity)

    @Query("DELETE FROM vault_entries WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM vault_entries")
    suspend fun deleteAll()

    @Query("UPDATE vault_entries SET lastUsedAt = :timestamp WHERE id = :id")
    suspend fun markUsed(id: String, timestamp: Long = System.currentTimeMillis())
}

@Dao
interface DomainAliasDao {
    @Query("SELECT * FROM domain_aliases ORDER BY createdAt DESC")
    fun observeAllAliases(): Flow<List<DomainAliasEntity>>

    @Query("SELECT * FROM domain_aliases")
    suspend fun getAllAliasesOnce(): List<DomainAliasEntity>

    @Query("SELECT * FROM domain_aliases WHERE packageName = :packageName")
    suspend fun getAliasesForPackage(packageName: String): List<DomainAliasEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(alias: DomainAliasEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(aliases: List<DomainAliasEntity>)

    @Query("DELETE FROM domain_aliases WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM domain_aliases")
    suspend fun deleteAll()
}
