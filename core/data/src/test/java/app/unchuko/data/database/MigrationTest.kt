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
