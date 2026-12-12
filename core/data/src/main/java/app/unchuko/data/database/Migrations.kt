package app.unchuko.data.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE download_tasks ADD COLUMN isHidden INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "UPDATE download_tasks SET isHidden = COALESCE(" +
                "(SELECT isHidden FROM library_items WHERE id = download_tasks.libraryItemId), 0)"
        )
    }
}

/** Adds the failed task's redacted technical detail (nullable, so existing rows stay valid). */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE download_tasks ADD COLUMN errorDetail TEXT")
    }
}

/** Adds the task's uploader/artist (nullable: tasks queued before this have none). */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE download_tasks ADD COLUMN uploader TEXT")
    }
}

/** Indexes library_items.mediaId and .sourceUrl for the share sheet's "already in your library" lookup. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_items_mediaId` ON `library_items` (`mediaId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_items_sourceUrl` ON `library_items` (`sourceUrl`)")
    }
}
