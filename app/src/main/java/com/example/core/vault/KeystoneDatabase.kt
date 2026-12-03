package com.example.core.vault

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [VaultEntryEntity::class, DomainAliasEntity::class],
    version = 2,
    exportSchema = false
)
abstract class KeystoneDatabase : RoomDatabase() {
    abstract fun vaultEntryDao(): VaultEntryDao
    abstract fun domainAliasDao(): DomainAliasDao
}
