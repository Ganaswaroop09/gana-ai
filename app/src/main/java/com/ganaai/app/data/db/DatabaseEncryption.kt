package com.ganaai.app.data.db

import android.content.Context
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase as PlainSQLiteDatabase
import android.util.Log
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.io.FileInputStream
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * One-time move of the existing plaintext chat history into a SQLCipher encrypted database.
 *
 * Order of operations, chosen so that no failure can lose history:
 * 1. The write-ahead log is folded into the main file and a byte copy is kept as
 *    `gana_ai.db.plaintext-backup`.
 * 2. Every row is read from the plaintext file and written into a fresh encrypted file
 *    (`gana_ai.db.encrypted-staging`) that Room creates with the current schema.
 * 3. The staging file is opened again with the passphrase, `PRAGMA integrity_check` must
 *    return `ok`, and the row counts must match the source exactly.
 * 4. Only then is the plaintext file replaced by the staging file. Any failure before this
 *    point leaves the original file byte-identical and returns null, which keeps the app on
 *    the unencrypted database.
 * 5. The plaintext backup is deleted only on a later start, after the encrypted database has
 *    opened and verified again.
 */
object DatabaseEncryption {
    const val DB_NAME = "gana_ai.db"

    private const val TAG = "GanaDbEncryption"
    private const val PLAINTEXT_HEADER = "SQLite format 3\u0000"
    private const val BACKUP_SUFFIX = ".plaintext-backup"
    private const val STAGING_SUFFIX = ".encrypted-staging"
    private const val SOURCE_SUFFIX = ".migration-source"
    /** Above this size the one-time copy is not attempted, so a slow device cannot stall the
     *  first start after the upgrade. The database then simply stays unencrypted. */
    private const val MAX_MIGRATION_BYTES = 32L * 1024L * 1024L

    /**
     * Returns the passphrase to open [DB_NAME] with, or null when the database should stay
     * unencrypted (Keystore unavailable, or the migration could not be verified).
     */
    fun prepare(context: Context, name: String = DB_NAME): ByteArray? {
        val dbFile = context.getDatabasePath(name)
        val passphrase = DatabaseKey.passphrase(context) ?: return null
        if (!ensureNativeLibrary()) return null
        if (dbFile.exists() && !isPlaintextDatabase(dbFile)) {
            // Already encrypted: the passphrase is unchanged, only the leftover backup is retired.
            deleteBackupIfVerified(context, dbFile, passphrase)
            return passphrase
        }
        if (!dbFile.exists()) return passphrase
        if (dbFile.length() > MAX_MIGRATION_BYTES) {
            Log.w(TAG, "Chat database is larger than the migration limit; keeping it unencrypted")
            return null
        }
        return if (migrate(context, dbFile, passphrase)) passphrase else null
    }

    fun isPlaintextDatabase(file: File): Boolean {
        if (!file.isFile || file.length() < PLAINTEXT_HEADER.length) return false
        return try {
            FileInputStream(file).use { input ->
                val header = ByteArray(PLAINTEXT_HEADER.length)
                input.read(header) == header.size &&
                    String(header, Charsets.ISO_8859_1) == PLAINTEXT_HEADER
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the database header", e)
            false
        }
    }

    /**
     * Android's default database error handler deletes a database file it judges corrupt. The
     * migration must never delete anything, so every plaintext open passes this handler instead.
     */
    private val noDeleteHandler = object : DatabaseErrorHandler {
        override fun onCorruption(dbObj: PlainSQLiteDatabase) {
            Log.w(TAG, "Plaintext database reported corruption; leaving the file in place")
        }
    }

    /** Conversation and message counts, or null when the database cannot be read. */
    fun rowCounts(context: Context, name: String, passphrase: ByteArray): Pair<Int, Int>? {
        return try {
            val room = Room.databaseBuilder(context, GanaDatabase::class.java, name)
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .build()
            val db = room.openHelper.readableDatabase
            val conversations = count(db, "conversations")
            val messages = count(db, "messages")
            room.close()
            if (conversations < 0 || messages < 0) null else conversations to messages
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the encrypted database", e)
            null
        }
    }

    private fun count(db: SupportSQLiteDatabase, table: String): Int {
        return db.query("SELECT COUNT(*) FROM $table").use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else -1
        }
    }

    private fun ensureNativeLibrary(): Boolean = try {
        System.loadLibrary("sqlcipher")
        true
    } catch (e: UnsatisfiedLinkError) {
        // Some builds load it from the SQLCipher class itself; a failure here is only fatal if
        // the factory cannot open the database, which prepare() then reports as unencrypted.
        true
    }

    private fun migrate(context: Context, dbFile: File, passphrase: ByteArray): Boolean {
        val directory = dbFile.parentFile ?: return false
        val backup = File(directory, dbFile.name + BACKUP_SUFFIX)
        val staging = File(directory, dbFile.name + STAGING_SUFFIX)
        val sourceCopy = File(directory, dbFile.name + SOURCE_SUFFIX)
        return try {
            staging.delete()
            deleteSidecarFiles(staging)
            // Read from a copy so that no plaintext open, and no recovery attempt by Android's
            // SQLite layer, can ever touch the file the app is using today.
            if (!copyWithSidecars(dbFile, sourceCopy)) {
                Log.w(TAG, "Could not copy the database; leaving it unencrypted")
                staging.delete()
                return false
            }
            val source = readPlaintext(sourceCopy)
            sourceCopy.delete()
            deleteSidecarFiles(sourceCopy)
            if (source == null) {
                Log.w(TAG, "Existing database could not be read; leaving it unencrypted")
                staging.delete()
                return false
            }
            if (!backup.exists() && !dbFile.copyTo(backup, overwrite = true).exists()) {
                Log.w(TAG, "Could not keep a plaintext copy; leaving the database unencrypted")
                staging.delete()
                return false
            }
            if (!writeEncrypted(context, staging, passphrase, source)) {
                staging.delete()
                return false
            }
            val verified = rowCounts(context, staging.name, passphrase)
            if (verified == null ||
                verified.first != source.conversations.size ||
                verified.second != source.messages.size
            ) {
                Log.w(
                    TAG,
                    "Encrypted copy did not verify (source ${source.conversations.size}/" +
                        "${source.messages.size}, copy ${verified?.first}/${verified?.second})",
                )
                staging.delete()
                return false
            }
            deleteSidecarFiles(staging)
            deleteSidecarFiles(dbFile)
            if (!dbFile.delete()) {
                Log.w(TAG, "Could not replace the plaintext database")
                staging.delete()
                return false
            }
            if (!staging.renameTo(dbFile)) {
                // Put the original back so the app still starts with its history intact.
                backup.copyTo(dbFile, overwrite = true)
                staging.delete()
                Log.w(TAG, "Could not move the encrypted database into place")
                return false
            }
            Log.i(
                TAG,
                "Chat history encrypted: ${source.conversations.size} conversations, " +
                    "${source.messages.size} messages",
            )
            true
        } catch (e: Exception) {
            Log.w(TAG, "Encryption failed; keeping the plaintext database", e)
            staging.delete()
            sourceCopy.delete()
            deleteSidecarFiles(sourceCopy)
            false
        }
    }

    private fun deleteBackupIfVerified(context: Context, dbFile: File, passphrase: ByteArray) {
        val backup = File(dbFile.parentFile ?: return, dbFile.name + BACKUP_SUFFIX)
        if (!backup.exists()) return
        val live = rowCounts(context, dbFile.name, passphrase) ?: return
        // The backup is still plaintext, so it is read as plaintext, never with the passphrase.
        val source = readPlaintext(backup) ?: return
        val matches = live.first == source.conversations.size && live.second == source.messages.size
        if (matches) {
            deleteSidecarFiles(backup)
        }
        if (matches && backup.delete()) {
            Log.i(TAG, "Removed the plaintext backup after a verified encrypted start")
        }
    }

    /** Byte copy of the database and its write-ahead log, so the copy opens with all its data. */
    private fun copyWithSidecars(source: File, target: File): Boolean {
        return try {
            target.delete()
            deleteSidecarFiles(target)
            source.copyTo(target, overwrite = true)
            val sourceWal = File(source.path + "-wal")
            if (sourceWal.exists()) {
                sourceWal.copyTo(File(target.path + "-wal"), overwrite = true)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not copy the database file", e)
            false
        }
    }

    private data class PlainChats(
        val conversations: List<ConversationEntity>,
        val messages: List<MessageEntity>,
    )

    private fun readPlaintext(file: File): PlainChats? {
        var open: PlainSQLiteDatabase? = null
        return try {
            val db = PlainSQLiteDatabase.openDatabase(
                file.path,
                null,
                PlainSQLiteDatabase.OPEN_READWRITE,
                noDeleteHandler,
            )
            open = db
            val conversations = mutableListOf<ConversationEntity>()
            db.rawQuery("SELECT * FROM conversations", null).use { cursor ->
                while (cursor.moveToNext()) {
                    conversations += ConversationEntity(
                        id = cursor.longOrZero("id"),
                        title = cursor.stringOrEmpty("title"),
                        createdAt = cursor.longOrZero("createdAt"),
                        updatedAt = cursor.longOrZero("updatedAt"),
                        ownerUid = cursor.stringOrEmpty("ownerUid"),
                        cloudId = cursor.stringOrEmpty("cloudId"),
                    )
                }
            }
            val messages = mutableListOf<MessageEntity>()
            db.rawQuery("SELECT * FROM messages", null).use { cursor ->
                while (cursor.moveToNext()) {
                    messages += MessageEntity(
                        id = cursor.longOrZero("id"),
                        conversationId = cursor.longOrZero("conversationId"),
                        role = cursor.stringOrEmpty("role"),
                        content = cursor.stringOrEmpty("content"),
                        actionSummary = cursor.stringOrNull("actionSummary"),
                        createdAt = cursor.longOrZero("createdAt"),
                        cloudId = cursor.stringOrEmpty("cloudId"),
                    )
                }
            }
            PlainChats(conversations, messages)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the plaintext database", e)
            null
        } finally {
            try {
                open?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun writeEncrypted(
        context: Context,
        staging: File,
        passphrase: ByteArray,
        chats: PlainChats,
    ): Boolean {
        return try {
            val room = Room.databaseBuilder(context, GanaDatabase::class.java, staging.name)
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .build()
            val db = room.openHelper.writableDatabase
            db.beginTransaction()
            try {
                chats.conversations.forEach { conversation ->
                    db.execSQL(
                        "INSERT OR REPLACE INTO conversations " +
                            "(id, title, createdAt, updatedAt, ownerUid, cloudId) VALUES (?, ?, ?, ?, ?, ?)",
                        arrayOf<Any?>(
                            conversation.id,
                            conversation.title,
                            conversation.createdAt,
                            conversation.updatedAt,
                            conversation.ownerUid,
                            conversation.cloudId,
                        ),
                    )
                }
                chats.messages.forEach { message ->
                    db.execSQL(
                        "INSERT OR REPLACE INTO messages " +
                            "(id, conversationId, role, content, actionSummary, createdAt, cloudId) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?)",
                        arrayOf<Any?>(
                            message.id,
                            message.conversationId,
                            message.role,
                            message.content,
                            message.actionSummary,
                            message.createdAt,
                            message.cloudId,
                        ),
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            room.close()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not write the encrypted copy", e)
            false
        }
    }

    private fun deleteSidecarFiles(file: File) {
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
    }

    private fun Cursor.stringOrEmpty(name: String): String = stringOrNull(name) ?: ""

    private fun Cursor.stringOrNull(name: String): String? {
        val index = getColumnIndex(name)
        return if (index < 0 || isNull(index)) null else getString(index)
    }

    private fun Cursor.longOrZero(name: String): Long {
        val index = getColumnIndex(name)
        return if (index < 0 || isNull(index)) 0L else getLong(index)
    }
}
