package com.ganaai.app.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase as PlainSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Proves the encryption migration keeps the existing chat history.
 *
 * Every test starts from a plaintext database with the schema and version the shipped app has,
 * then runs the same entry point the app runs on start ([DatabaseEncryption.prepare]).
 */
@RunWith(AndroidJUnit4::class)
class DatabaseEncryptionTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun clean() {
        // The application keeps one Room instance open. These tests replace the database file,
        // so that instance has to be closed first or its next statement fails and kills the run.
        GanaDatabase.closeInstance()
        deleteDatabaseFiles()
    }

    @After
    fun tearDown() {
        GanaDatabase.closeInstance()
        deleteDatabaseFiles()
    }

    @Test
    fun migratesPlaintextHistoryIntoEncryptedDatabase() {
        val file = createPlaintextHistory()
        assertTrue("fixture should start as plaintext", DatabaseEncryption.isPlaintextDatabase(file))

        val passphrase = DatabaseEncryption.prepare(context)

        assertNotNull("migration should return a passphrase", passphrase)
        assertFalse("database should no longer be plaintext", DatabaseEncryption.isPlaintextDatabase(file))
        val counts = DatabaseEncryption.rowCounts(context, DatabaseEncryption.DB_NAME, passphrase!!)
        assertEquals("conversations kept", 1, counts?.first)
        assertEquals("messages kept", 2, counts?.second)

        val leftovers = databaseDirectory().listFiles()
            ?.filter { it.name.contains(".migration-source") || it.name.contains(".encrypted-staging") }
            .orEmpty()
        assertTrue("working files must be cleaned up: $leftovers", leftovers.isEmpty())
    }

    @Test
    fun keepsTheOriginalFileWhenThePlaintextCopyCannotBeRead() {
        // A database file whose header is valid but whose pages are not: the migration reads a
        // copy, so the file the app is using must come out of a failed attempt byte-identical.
        val file = createPlaintextHistory()
        file.writeBytes("SQLite format 3\u0000".toByteArray() + ByteArray(512) { 9 })
        val before = file.readBytes()

        val passphrase = DatabaseEncryption.prepare(context)

        assertNull("no passphrase when the copy cannot be read", passphrase)
        assertArrayEquals("original bytes must be untouched", before, file.readBytes())
        val leftovers = databaseDirectory().listFiles()
            ?.filter { it.name.contains(".migration-source") || it.name.contains(".encrypted-staging") }
            .orEmpty()
        assertTrue("working files must be cleaned up: $leftovers", leftovers.isEmpty())
    }

    @Test
    fun encryptedDatabaseRejectsPlaintextReader() {
        createPlaintextHistory()
        val passphrase = DatabaseEncryption.prepare(context)
        assertNotNull(passphrase)

        // Probe a copy: a plaintext open of a non-database file can make Android's default
        // error handler delete the file, and the real database has to survive this test.
        val file = context.getDatabasePath(DatabaseEncryption.DB_NAME)
        val probe = File(databaseDirectory(), "plaintext-probe.db")
        file.copyTo(probe, overwrite = true)
        var plaintextReadSucceeded = false
        try {
            val db = PlainSQLiteDatabase.openDatabase(
                probe.path,
                null,
                PlainSQLiteDatabase.OPEN_READONLY,
            )
            db.rawQuery("SELECT COUNT(*) FROM conversations", null).use { it.moveToFirst() }
            db.close()
            plaintextReadSucceeded = true
        } catch (e: Exception) {
            plaintextReadSucceeded = false
        } finally {
            probe.delete()
        }
        assertFalse("an encrypted database must not be readable as plaintext", plaintextReadSucceeded)
    }

    @Test
    fun leavesAnUnreadableDatabaseUntouched() {
        val file = context.getDatabasePath(DatabaseEncryption.DB_NAME)
        file.parentFile?.mkdirs()
        // A file that claims to be a SQLite database but is not one: the migration must give up
        // without modifying it, and the app keeps using it unencrypted.
        file.writeBytes("SQLite format 3\u0000".toByteArray() + ByteArray(96) { 7 })
        val before = file.readBytes()

        val passphrase = DatabaseEncryption.prepare(context)

        assertNull("no passphrase when the database cannot be migrated", passphrase)
        assertArrayEquals("original bytes must be untouched", before, file.readBytes())
    }

    @Test
    fun secondStartKeepsRowsAndRetiresThePlaintextBackup() {
        createPlaintextHistory()
        val first = DatabaseEncryption.prepare(context)
        assertNotNull(first)
        val backup = File(
            context.getDatabasePath(DatabaseEncryption.DB_NAME).parentFile,
            DatabaseEncryption.DB_NAME + ".plaintext-backup",
        )
        assertTrue("a plaintext backup is kept after the first migration", backup.exists())

        val second = DatabaseEncryption.prepare(context)

        assertNotNull("second start keeps the same passphrase", second)
        val counts = DatabaseEncryption.rowCounts(context, DatabaseEncryption.DB_NAME, second!!)
        assertEquals(1, counts?.first)
        assertEquals(2, counts?.second)
        assertFalse("the plaintext backup is removed once the encrypted start verified", backup.exists())
    }

    @Test
    fun freshInstallCreatesAnEncryptedDatabase() {
        val passphrase = DatabaseEncryption.prepare(context)
        assertNotNull("a fresh install gets a passphrase", passphrase)
        val file = context.getDatabasePath(DatabaseEncryption.DB_NAME)
        assertFalse("nothing is written before Room opens", file.exists())
    }

    private fun createPlaintextHistory(): File {
        val file = context.getDatabasePath(DatabaseEncryption.DB_NAME)
        file.parentFile?.mkdirs()
        file.delete()
        val db = PlainSQLiteDatabase.openOrCreateDatabase(file, null)
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS conversations (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, " +
                "createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, " +
                "ownerUid TEXT NOT NULL DEFAULT '', cloudId TEXT NOT NULL DEFAULT '')",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS messages (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, conversationId INTEGER NOT NULL, " +
                "role TEXT NOT NULL, content TEXT NOT NULL, actionSummary TEXT, " +
                "createdAt INTEGER NOT NULL, cloudId TEXT NOT NULL DEFAULT '', " +
                "FOREIGN KEY(conversationId) REFERENCES conversations(id) ON DELETE CASCADE)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_conversationId ON messages(conversationId)")
        db.execSQL(
            "INSERT INTO conversations (id, title, createdAt, updatedAt, ownerUid, cloudId) " +
                "VALUES (1, 'First chat', 10, 20, 'uid-1', 'cloud-conv-1')",
        )
        db.execSQL(
            "INSERT INTO messages (id, conversationId, role, content, actionSummary, createdAt, cloudId) " +
                "VALUES (1, 1, 'user', 'play some music', NULL, 11, 'cloud-msg-1')",
        )
        db.execSQL(
            "INSERT INTO messages (id, conversationId, role, content, actionSummary, createdAt, cloudId) " +
                "VALUES (2, 1, 'assistant', 'Playing on Spotify.', 'music', 12, 'cloud-msg-2')",
        )
        db.version = 2
        db.close()
        return file
    }

    private fun databaseDirectory(): File = context.getDatabasePath(DatabaseEncryption.DB_NAME).parentFile!!

    private fun deleteDatabaseFiles() {
        val directory = context.getDatabasePath(DatabaseEncryption.DB_NAME).parentFile ?: return
        directory.listFiles()?.forEach { candidate ->
            if (candidate.name.startsWith(DatabaseEncryption.DB_NAME)) candidate.delete()
        }
        context.getSharedPreferences("gana_ai_db_security", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }
}
