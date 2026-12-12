package app.unchuko.data.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        UnchukoDatabase::class.java,
    )

    @Test
    fun migrate1To2BackfillsTaskHiddenFromLibraryItem() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL(libraryItemSql(id = 1, hidden = 1))
            db.execSQL(libraryItemSql(id = 2, hidden = 0))
            db.execSQL(taskSql(id = 10, libraryItemId = "1"))
            db.execSQL(taskSql(id = 20, libraryItemId = "2"))
            db.execSQL(taskSql(id = 30, libraryItemId = "NULL"))
        }

        // validateDroppedTables = true; also validates the migrated schema against Room's v2 schema.
        val db = helper.runMigrationsAndValidate(DB, 2, true, MIGRATION_1_2)

        val hiddenById = mutableMapOf<Long, Int>()
        db.query("SELECT id, isHidden FROM download_tasks ORDER BY id").use { c ->
            while (c.moveToNext()) hiddenById[c.getLong(0)] = c.getInt(1)
        }
        assertEquals(mapOf(10L to 1, 20L to 0, 30L to 0), hiddenById)
        db.close()
    }

    @Test
    fun migrate2To3AddsNullErrorDetailAndKeepsRows() {
        helper.createDatabase(DB, 2).use { db ->
            db.execSQL(
                "INSERT INTO download_tasks (id, url, title, site, thumbnailUrl, requestJson, state, progress, " +
                    "statusLine, errorKind, libraryItemId, createdAt, isHidden) " +
                    "VALUES (7, 'https://example.com/7', 'Task 7', 'example.com', NULL, '{}', 'Failed', 0.5, " +
                    "'Something went wrong', 'Unknown', NULL, 0, 0)"
            )
        }

        val db = helper.runMigrationsAndValidate(DB, 3, true, MIGRATION_2_3)

        db.query("SELECT id, state, errorKind, errorDetail FROM download_tasks").use { c ->
            assertEquals(true, c.moveToFirst())
            assertEquals(7L, c.getLong(0))
            assertEquals("Failed", c.getString(1))
            assertEquals("Unknown", c.getString(2))
            assertEquals(true, c.isNull(3))
        }
        db.close()
    }

    @Test
    fun migrate1To3RunsBothSteps() {
        helper.createDatabase(DB, 1).use { db -> db.execSQL(taskSql(id = 1, libraryItemId = "NULL")) }
        helper.runMigrationsAndValidate(DB, 3, true, MIGRATION_1_2, MIGRATION_2_3).close()
    }

    @Test
    fun migrate3To4AddsNullUploaderAndKeepsRows() {
        helper.createDatabase(DB, 3).use { db ->
            db.execSQL(
                "INSERT INTO download_tasks (id, url, title, site, thumbnailUrl, requestJson, state, progress, " +
                    "statusLine, errorKind, libraryItemId, createdAt, isHidden, errorDetail) " +
                    "VALUES (8, 'https://example.com/8', 'Task 8', 'example.com', NULL, '{}', 'Queued', 0.0, " +
                    "'', NULL, NULL, 0, 1, NULL)"
            )
        }

        val db = helper.runMigrationsAndValidate(DB, 4, true, MIGRATION_3_4)

        db.query("SELECT id, state, isHidden, uploader FROM download_tasks").use { c ->
            assertEquals(true, c.moveToFirst())
            assertEquals(8L, c.getLong(0))
            assertEquals("Queued", c.getString(1))
            assertEquals(1, c.getInt(2))
            assertEquals(true, c.isNull(3))
        }
        db.close()
    }

    @Test
    fun migrate1To4RunsAllSteps() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL(libraryItemSql(id = 1, hidden = 1))
            db.execSQL(taskSql(id = 1, libraryItemId = "1"))
        }
        val db = helper.runMigrationsAndValidate(DB, 4, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
        db.query("SELECT isHidden, errorDetail, uploader FROM download_tasks").use { c ->
            assertEquals(true, c.moveToFirst())
            assertEquals(1, c.getInt(0))
            assertEquals(true, c.isNull(1))
            assertEquals(true, c.isNull(2))
        }
        db.close()
    }

    @Test
    fun migrate4To5IndexesMediaIdAndSourceUrlAndKeepsRows() {
        helper.createDatabase(DB, 4).use { db ->
            db.execSQL(libraryItemSql(id = 1, hidden = 1))
            db.execSQL(libraryItemSql(id = 2, hidden = 0))
        }

        // Validates against Room's v5 schema, indexes included.
        val db = helper.runMigrationsAndValidate(DB, 5, true, MIGRATION_4_5)

        val indexes = mutableSetOf<String>()
        db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'library_items'").use { c ->
            while (c.moveToNext()) indexes += c.getString(0)
        }
        assertEquals(true, "index_library_items_mediaId" in indexes)
        assertEquals(true, "index_library_items_sourceUrl" in indexes)
        db.query("SELECT id, mediaId, isHidden FROM library_items WHERE mediaId IN ('m1', 'm2') ORDER BY id").use { c ->
            assertEquals(true, c.moveToFirst())
            assertEquals("m1", c.getString(1))
            assertEquals(1, c.getInt(2))
            assertEquals(true, c.moveToNext())
            assertEquals("m2", c.getString(1))
        }
        db.close()
    }

    @Test
    fun migrate1To5RunsAllSteps() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL(libraryItemSql(id = 1, hidden = 0))
            db.execSQL(taskSql(id = 1, libraryItemId = "1"))
        }
        helper.runMigrationsAndValidate(DB, 5, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).close()
    }

    private fun libraryItemSql(id: Long, hidden: Int) =
        "INSERT INTO library_items (id, sourceUrl, mediaId, title, uploader, site, kind, contentUri, " +
            "thumbnailUri, durationSec, sizeBytes, formatLabel, addedAt, isHidden, resumePositionMs) " +
            "VALUES ($id, 'https://example.com/$id', 'm$id', 'Item $id', NULL, 'example.com', 'Video', " +
            "'content://x/$id', NULL, 60, 100, '720p', 0, $hidden, 0)"

    private fun taskSql(id: Long, libraryItemId: String) =
        "INSERT INTO download_tasks (id, url, title, site, thumbnailUrl, requestJson, state, progress, " +
            "statusLine, errorKind, libraryItemId, createdAt) " +
            "VALUES ($id, 'https://example.com/$id', 'Task $id', 'example.com', NULL, '{}', 'Done', 1.0, " +
            "'', NULL, $libraryItemId, 0)"

    private companion object {
        const val DB = "migration-test"
    }
}
