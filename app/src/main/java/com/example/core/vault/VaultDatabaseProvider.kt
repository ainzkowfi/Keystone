package com.example.core.vault

import android.content.Context
import androidx.room.Room
import com.example.core.crypto.MemoryWipe
import net.zetetic.database.sqlcipher.SQLiteConnection
import net.zetetic.database.sqlcipher.SQLiteDatabaseHook
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Holds an active [KeystoneDatabase] alongside the key buffer owned by its
 * [SupportOpenHelperFactory], wiping the key buffer only after the database closes.
 */
class VaultDatabaseHandle(
    val database: KeystoneDatabase,
    private val keyMaterial: ByteArray? = null
) {
    fun closeAndWipe() {
        runCatching { database.close() }
        MemoryWipe.wipe(keyMaterial)
    }
}

interface VaultDatabaseProvider {
    fun openDatabase(context: Context, dekBytes: ByteArray): VaultDatabaseHandle
}

/**
 * Opens an encrypted Room database backed by SQLCipher for Android with
 * `PRAGMA cipher_memory_security = ON;` so all SQLCipher internal allocations
 * are sanitized in RAM on free.
 */
class SqlCipherDatabaseProvider : VaultDatabaseProvider {

    override fun openDatabase(context: Context, dekBytes: ByteArray): VaultDatabaseHandle {
        System.loadLibrary("sqlcipher")
        val passphraseCopy = dekBytes.copyOf()
        var db: KeystoneDatabase? = null
        return try {
            val hook = object : SQLiteDatabaseHook {
                override fun preKey(connection: SQLiteConnection) = Unit

                override fun postKey(connection: SQLiteConnection) {
                    connection.execute("PRAGMA cipher_memory_security = ON;", null, null)
                }
            }
            // Keep passphraseCopy alive while the connection pool is open so secondary
            // WAL connections can open cleanly; VaultDatabaseHandle.closeAndWipe() zeroizes it on lock.
            val factory = SupportOpenHelperFactory(passphraseCopy, hook, false)
            db = Room.databaseBuilder(
                context.applicationContext,
                KeystoneDatabase::class.java,
                DB_NAME
            )
                .openHelperFactory(factory)
                .addMigrations(MIGRATION_1_2)
                .build()
            // Force immediate keying/verification so an invalid DEK fails fast on unlock
            db.openHelper.writableDatabase
            VaultDatabaseHandle(database = db, keyMaterial = passphraseCopy)
        } catch (t: Throwable) {
            runCatching { db?.close() }
            MemoryWipe.wipe(passphraseCopy)
            throw t
        }
    }

    companion object {
        const val DB_NAME = "keystone_vault.db"

        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vault_entries ADD COLUMN secretValue TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE vault_entries ADD COLUMN secretCategory TEXT NOT NULL DEFAULT ''")
            }
        }
    }
}

/**
 * In-memory Room database provider for JVM unit tests where native libsqlcipher.so
 * is unavailable on the host OS.
 */
class InMemoryTestDatabaseProvider : VaultDatabaseProvider {
    override fun openDatabase(context: Context, dekBytes: ByteArray): VaultDatabaseHandle {
        val db = Room.inMemoryDatabaseBuilder(
            context.applicationContext,
            KeystoneDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()
        return VaultDatabaseHandle(database = db)
    }
}
