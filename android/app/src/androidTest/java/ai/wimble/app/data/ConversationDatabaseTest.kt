package ai.wimble.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ConversationDatabaseTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun updateInsertRenameAndPinPreserveChildMessages() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            WimbleDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val dao = database.conversationDao()
            dao.upsertConversation(
                ConversationEntity(
                    id = "conversation-1",
                    title = "First title",
                    model = "W Synax",
                    createdAt = 10L,
                    updatedAt = 20L
                )
            )
            dao.insertMessages(
                listOf(
                    MessageEntity(
                        conversationId = "conversation-1",
                        role = "user",
                        content = "Keep this message",
                        position = 0
                    )
                )
            )

            dao.renameConversation("conversation-1", "Renamed title")
            dao.setPinned("conversation-1", true)
            dao.upsertConversation(
                ConversationEntity(
                    id = "conversation-1",
                    title = "Renamed title",
                    model = "W Clarix",
                    createdAt = 10L,
                    updatedAt = 30L,
                    pinned = true,
                    titleEdited = true
                )
            )

            val saved = dao.getAll().single()
            assertEquals("Renamed title", saved.conversation.title)
            assertTrue(saved.conversation.pinned)
            assertTrue(saved.conversation.titleEdited)
            assertEquals(1, saved.messages.size)
            assertEquals("Keep this message", saved.messages.single().content)
        } finally {
            database.close()
        }
    }

    @Test
    fun deletingConversationCascadesToItsMessages() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            WimbleDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val dao = database.conversationDao()
            dao.upsertConversation(
                ConversationEntity(
                    id = "delete-me",
                    title = "Delete me",
                    model = "W Synax",
                    createdAt = 1L,
                    updatedAt = 1L
                )
            )
            dao.insertMessages(
                listOf(
                    MessageEntity(
                        conversationId = "delete-me",
                        role = "user",
                        content = "This should be deleted",
                        position = 0
                    )
                )
            )

            dao.deleteConversationById("delete-me")

            assertTrue(dao.getAll().isEmpty())
            assertEquals(null, dao.getConversation("delete-me"))
        } finally {
            database.close()
        }
    }

    @Test
    fun migrationFromVersionOnePreservesConversationAndMessages() {
        val databaseName = "wimble-migration-${UUID.randomUUID()}.db"
        val databaseFile: File = context.getDatabasePath(databaseName)
        databaseFile.parentFile?.mkdirs()

        SQLiteDatabase.openOrCreateDatabase(databaseFile, null).use { legacy ->
            legacy.execSQL(
                """
                CREATE TABLE conversations (
                    id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    model TEXT NOT NULL,
                    createdAt INTEGER NOT NULL,
                    updatedAt INTEGER NOT NULL,
                    PRIMARY KEY(id)
                )
                """.trimIndent()
            )
            legacy.execSQL(
                """
                CREATE TABLE messages (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    conversationId TEXT NOT NULL,
                    role TEXT NOT NULL,
                    content TEXT NOT NULL,
                    position INTEGER NOT NULL,
                    FOREIGN KEY(conversationId) REFERENCES conversations(id)
                        ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            legacy.execSQL(
                "CREATE INDEX index_messages_conversationId ON messages(conversationId)"
            )
            legacy.execSQL(
                "INSERT INTO conversations(id, title, model, createdAt, updatedAt) " +
                    "VALUES('legacy-1', 'Saved before update', 'W Synax', 100, 200)"
            )
            legacy.execSQL(
                "INSERT INTO messages(conversationId, role, content, position) " +
                    "VALUES('legacy-1', 'user', 'Do not lose this', 0)"
            )
            legacy.version = 1
        }

        val migrated = Room.databaseBuilder(
            context,
            WimbleDatabase::class.java,
            databaseName
        )
            .addMigrations(WimbleDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        try {
            val saved = migrated.conversationDao().getAll().single()
            assertEquals("Saved before update", saved.conversation.title)
            assertFalse(saved.conversation.pinned)
            assertFalse(saved.conversation.titleEdited)
            assertEquals("Do not lose this", saved.messages.single().content)
        } finally {
            migrated.close()
            context.deleteDatabase(databaseName)
        }
    }
}
