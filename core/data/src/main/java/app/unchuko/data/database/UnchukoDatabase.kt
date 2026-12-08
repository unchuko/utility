package app.unchuko.data.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.dao.PresetDao
import app.unchuko.data.dao.SiteDao
import app.unchuko.data.dao.TaskDao
import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.SignedInSite
import app.unchuko.data.entities.SitePreset

@Database(
    entities = [
        LibraryItem::class,
        DownloadTask::class,
        SitePreset::class,
        SignedInSite::class
    ],
    version = 4,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class UnchukoDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun taskDao(): TaskDao
    abstract fun presetDao(): PresetDao
    abstract fun siteDao(): SiteDao
}
