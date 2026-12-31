package com.ganaai.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [ConversationEntity::class, MessageEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class GanaDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao

    companion object {
        /**
         * v2 scopes conversations to an account and gives rows a device-independent cloud id.
         * Existing rows keep their data and are adopted the next time they sync.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN ownerUid TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN cloudId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN cloudId TEXT NOT NULL DEFAULT ''")
            }
        }

        @Volatile
        private var instance: GanaDatabase? = null

        /**
         * Test-only: drop the singleton so a test can replace the database file underneath it.
         * A live SQLCipher connection to a file that has been swapped out throws
         * "file is not a database" and takes the process down.
         */
        fun closeInstance() {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }

        fun getInstance(context: Context): GanaDatabase {
            return instance ?: synchronized(this) {
                instance ?: build(context.applicationContext).also { instance = it }
            }
        }

        private fun build(context: Context): GanaDatabase {
            // The passphrase lives in the Android Keystore (see DatabaseKey). Null means the
            // Keystore is unavailable on this device or the one-time migration could not be
            // verified, and the database then stays unencrypted rather than becoming unreadable.
            // Nothing in the encryption path may stop the app from opening: a Keystore problem,
            // a missing SQLCipher library or a failed migration all end as "no passphrase", and
            // the database then opens unencrypted exactly as it did before.
            val passphrase = runCatching { DatabaseEncryption.prepare(context) }.getOrNull()
            val builder = Room.databaseBuilder(context, GanaDatabase::class.java, DatabaseEncryption.DB_NAME)
                .addMigrations(MIGRATION_1_2)
            if (passphrase != null) {
                runCatching { SupportOpenHelperFactory(passphrase) }
                    .getOrNull()
                    ?.let { builder.openHelperFactory(it) }
            }
            return builder.build()
        }
    }
}
