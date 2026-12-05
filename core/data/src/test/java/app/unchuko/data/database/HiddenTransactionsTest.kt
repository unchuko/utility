package app.unchuko.data.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.unchuko.data.entities.DownloadTask
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.data.entities.TaskState
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HiddenTransactionsTest {
    private lateinit var db: UnchukoDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), UnchukoDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After
    fun teardown() = db.close()

    @Test
    fun updateItemHiddenWritesRowAndTasksTogether() = runTest {
        val id = db.libraryDao().insert(
            LibraryItem(
                id = 0, sourceUrl = "https://youtu.be/a", mediaId = "a", title = "A", uploader = null,
                site = "youtube.com", kind = MediaKind.Video, contentUri = "file:///a.mp4", thumbnailUri = null,
                durationSec = 1, sizeBytes = 1, formatLabel = "720p", addedAt = 0, isHidden = false,
            )
        )
        val taskId = db.taskDao().insert(
            DownloadTask(
                url = "https://youtu.be/a", title = "A", site = "youtube.com", thumbnailUrl = null,
                requestJson = "{}", state = TaskState.Done, libraryItemId = id, createdAt = 0,
            )
        )
        val item = db.libraryDao().byId(id)!!

        db.updateItemHidden(item.copy(isHidden = true))
        assertEquals(true, db.libraryDao().byId(id)!!.isHidden)
        assertEquals(true, db.taskDao().byId(taskId)!!.isHidden)

        db.updateItemHidden(item.copy(isHidden = false))
        assertEquals(false, db.libraryDao().byId(id)!!.isHidden)
        assertEquals(false, db.taskDao().byId(taskId)!!.isHidden)
    }
}
