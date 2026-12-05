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
