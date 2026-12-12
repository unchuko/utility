package app.unchuko.data.dao

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.unchuko.data.database.UnchukoDatabase
import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.entities.MediaKind
import app.unchuko.data.entities.TaskState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DaoTest {
    private lateinit var database: UnchukoDatabase
    private lateinit var libraryDao: LibraryDao

    @Before
    fun setup() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            UnchukoDatabase::class.java
        ).allowMainThreadQueries().build()

        libraryDao = database.libraryDao()
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun hiddenItemsExcludedFromVisible() = runTest {
        // Insert visible item
        val visible = LibraryItem(
            id = 0,
            sourceUrl = "https://youtube.com/watch?v=abc",
            mediaId = "abc",
            title = "Visible Video",
            uploader = "Creator",
            site = "youtube.com",
            kind = MediaKind.Video,
            contentUri = "file:///data/video.mp4",
            thumbnailUri = null,
            durationSec = 120,
            sizeBytes = 1000000,
            formatLabel = "1080p",
            addedAt = System.currentTimeMillis(),
            isHidden = false
        )

        // Insert hidden item
        val hidden = LibraryItem(
            id = 0,
            sourceUrl = "https://youtube.com/watch?v=xyz",
            mediaId = "xyz",
            title = "Hidden Video",
            uploader = "Creator",
            site = "youtube.com",
            kind = MediaKind.Video,
            contentUri = "file:///data/video2.mp4",
            thumbnailUri = null,
            durationSec = 60,
            sizeBytes = 500000,
            formatLabel = "720p",
            addedAt = System.currentTimeMillis(),
            isHidden = true
        )

        libraryDao.insert(visible)
        libraryDao.insert(hidden)

        val visibleItems = libraryDao.observeVisible(null, null, null).first()
        assertEquals(1, visibleItems.size)
        assertEquals("Visible Video", visibleItems[0].title)

        val hiddenItems = libraryDao.observeHidden().first()
        assertEquals(1, hiddenItems.size)
        assertEquals("Hidden Video", hiddenItems[0].title)
    }

    @Test
    fun observeVisibleFiltersBySiteAndQuery() = runTest {
        val item1 = LibraryItem(
            id = 0,
            sourceUrl = "https://youtube.com/watch?v=abc",
            mediaId = "abc",
            title = "How rockets land themselves",
            uploader = "SpaceX",
            site = "youtube.com",
            kind = MediaKind.Video,
            contentUri = "file:///data/video1.mp4",
            thumbnailUri = null,
            durationSec = 300,
            sizeBytes = 2000000,
            formatLabel = "1080p",
            addedAt = System.currentTimeMillis(),
            isHidden = false
        )

        val item2 = LibraryItem(
            id = 0,
            sourceUrl = "https://youtube.com/watch?v=xyz",
            mediaId = "xyz",
            title = "Cooking pasta",
            uploader = "Chef",
            site = "youtube.com",
            kind = MediaKind.Video,
            contentUri = "file:///data/video2.mp4",
            thumbnailUri = null,
            durationSec = 180,
            sizeBytes = 1500000,
            formatLabel = "720p",
            addedAt = System.currentTimeMillis(),
            isHidden = false
        )

        val item3 = LibraryItem(
            id = 0,
            sourceUrl = "https://instagram.com/p/def",
            mediaId = "def",
            title = "Rocket launch",
            uploader = "NASA",
            site = "instagram.com",
            kind = MediaKind.Video,
            contentUri = "file:///data/video3.mp4",
            thumbnailUri = null,
            durationSec = 60,
            sizeBytes = 800000,
            formatLabel = "1080p",
            addedAt = System.currentTimeMillis(),
            isHidden = false
        )

        libraryDao.insert(item1)
        libraryDao.insert(item2)
        libraryDao.insert(item3)

        // Filter by query "rocket" - should match both items with "rocket" in title
        val rocketResults = libraryDao.observeVisible(null, null, "rocket").first()
        assertEquals(2, rocketResults.size)
        assertTrue(rocketResults.any { it.title == "How rockets land themselves" })
        assertTrue(rocketResults.any { it.title == "Rocket launch" })

        // Filter by site "youtube.com"
        val youtubeResults = libraryDao.observeVisible(null, "youtube.com", null).first()
        assertEquals(2, youtubeResults.size)

        // Filter by site "youtube.com" and query "rocket"
        val youtubeRocketResults = libraryDao.observeVisible(null, "youtube.com", "rocket").first()
        assertEquals(1, youtubeRocketResults.size)
        assertEquals("How rockets land themselves", youtubeRocketResults[0].title)
    }

    @Test
    fun completedRowsExcludeHiddenAndMissing() = runTest {
        val tasks = database.taskDao()
        fun item(id: String, hidden: Boolean) = LibraryItem(
            id = 0, sourceUrl = "https://youtube.com/watch?v=$id", mediaId = id, title = id, uploader = null,
            site = "youtube.com", kind = MediaKind.Video, contentUri = "file:///$id.mp4", thumbnailUri = null,
            durationSec = 1, sizeBytes = 1, formatLabel = "1080p", addedAt = 1L, isHidden = hidden,
        )
        val visibleId = libraryDao.insert(item("v", false))
        val hiddenId = libraryDao.insert(item("h", true))
        fun task(title: String, state: TaskState, itemId: Long?) = app.unchuko.data.entities.DownloadTask(
            url = "u", title = title, site = "youtube.com", thumbnailUrl = null, requestJson = "{}",
            state = state, libraryItemId = itemId, createdAt = 1L,
        )
        tasks.insert(task("doneVisible", TaskState.Done, visibleId))
        tasks.insert(task("doneHidden", TaskState.Done, hiddenId))
        tasks.insert(task("doneMissing", TaskState.Done, 999L))
        tasks.insert(task("doneNull", TaskState.Done, null))
        tasks.insert(task("queued", TaskState.Queued, null))
        val titles = tasks.observeVisible().first().map { it.title }.toSet()
        assertEquals(setOf("doneVisible", "queued"), titles)

        tasks.deleteDoneForItem(visibleId)
        assertEquals(setOf("queued"), tasks.observeAll().first().map { it.title }.toSet() - setOf("doneHidden", "doneMissing", "doneNull"))
    }

    private fun imported(uri: String = "content://tree/doc/a.mp4", thumb: String? = null, site: String = "imported") =
        LibraryItem(
            sourceUrl = "", mediaId = "a", title = "A", uploader = null, site = site, kind = MediaKind.Video,
            contentUri = uri, thumbnailUri = thumb, durationSec = 10, sizeBytes = 1, formatLabel = "MP4", addedAt = 5L,
        )

    private suspend fun fill(id: Long, uri: String = "content://tree/doc/a.mp4", thumb: String? = "file:///p.jpg") =
        libraryDao.fillInImport(id, uri, "imported", "https://youtu.be/abcdefghijk", "youtube.com", "Chan", 99, thumb)

    @Test
    fun fillInImportOnlyTouchesEnrichmentColumns() = runTest {
        val id = libraryDao.insert(imported())
        libraryDao.setResume(id, 4321) // saved by the player after the import's snapshot
        assertEquals(1, fill(id))
        val row = libraryDao.byId(id)!!
        assertEquals("youtube.com", row.site)
        assertEquals("https://youtu.be/abcdefghijk", row.sourceUrl)
        assertEquals("Chan", row.uploader)
        assertEquals(10, row.durationSec) // kept, only missing values are filled
        assertEquals("file:///p.jpg", row.thumbnailUri)
        assertEquals(4321L, row.resumePositionMs)
        assertEquals(false, row.isHidden)
        assertEquals("content://tree/doc/a.mp4", row.contentUri)
        assertEquals(5L, row.addedAt)
        // Done now: a second fill changes nothing.
        assertEquals(0, fill(id, thumb = "file:///other.jpg"))
        assertEquals("file:///p.jpg", libraryDao.byId(id)!!.thumbnailUri)
    }

    @Test
    fun fillInImportLeavesAHiddenOrMovedRowAlone() = runTest {
        val id = libraryDao.insert(imported())
        // Hidden meanwhile: HiddenStore moved the file and the row points at the private copy.
        libraryDao.update(libraryDao.byId(id)!!.copy(contentUri = "/data/hidden/a.mp4", isHidden = true))
        assertEquals(0, fill(id))
        assertEquals("imported", libraryDao.byId(id)!!.site)
        assertEquals(null, libraryDao.byId(id)!!.thumbnailUri)
        assertEquals(true, libraryDao.byId(id)!!.isHidden)
        assertEquals("/data/hidden/a.mp4", libraryDao.byId(id)!!.contentUri)
        // Hidden flag alone (same uri) also blocks it, and a deleted row gives 0.
        val other = libraryDao.insert(imported(uri = "content://tree/doc/b.mp4"))
        libraryDao.setHidden(other, true)
        assertEquals(0, fill(other, uri = "content://tree/doc/b.mp4"))
        libraryDao.delete(other)
        assertEquals(0, fill(other, uri = "content://tree/doc/b.mp4"))
        // A row with a real site and a thumbnail (e.g. an in-app download) never matches.
        val done = libraryDao.insert(imported(uri = "content://media/1", thumb = "https://x/t.jpg", site = "vimeo.com"))
        assertEquals(0, fill(done, uri = "content://media/1"))
        assertEquals("vimeo.com", libraryDao.byId(done)!!.site)
    }

    private fun row(
        title: String,
        addedAt: Long,
        site: String = "youtube.com",
        kind: MediaKind = MediaKind.Video,
        hidden: Boolean = false,
        resume: Long = 0,
    ) = LibraryItem(
        sourceUrl = "https://$site/$title", mediaId = title, title = title, uploader = null, site = site,
        kind = kind, contentUri = "content://media/$title", thumbnailUri = null, durationSec = 60,
        sizeBytes = 1, formatLabel = "720p", addedAt = addedAt, isHidden = hidden, resumePositionMs = resume,
    )

    @Test
    fun observeRecentLimitsToTheNewestVisibleItems() = runTest {
        (1..5).forEach { libraryDao.insert(row("v$it", addedAt = it.toLong())) }
        libraryDao.insert(row("hidden", addedAt = 99, hidden = true))

        assertEquals(listOf("v5", "v4", "v3"), libraryDao.observeRecent(3).first().map { it.title })
        // Same rows and order as the full visible list, cut to the limit.
        assertEquals(
            libraryDao.observeVisible(null, null, null).first().take(3),
            libraryDao.observeRecent(3).first(),
        )
    }

    @Test
    fun observeContinueWatchingKeepsOnlyStartedVisibleItemsNewestFirst() = runTest {
        libraryDao.insert(row("unstarted", addedAt = 6))
        libraryDao.insert(row("hiddenStarted", addedAt = 5, hidden = true, resume = 1_000))
        (1..4).forEach { libraryDao.insert(row("s$it", addedAt = it.toLong(), resume = 1_000L * it)) }

        assertEquals(listOf("s4", "s3"), libraryDao.observeContinueWatching(2).first().map { it.title })
        assertEquals(listOf("s4", "s3", "s2", "s1"), libraryDao.observeContinueWatching(20).first().map { it.title })
    }

    @Test
    fun observeSitesListsEachVisibleSiteOncePerKind() = runTest {
        libraryDao.insert(row("a", 1, site = "youtube.com"))
        libraryDao.insert(row("b", 2, site = "youtube.com"))
        libraryDao.insert(row("c", 3, site = "vimeo.com"))
        libraryDao.insert(row("d", 4, site = "soundcloud.com", kind = MediaKind.Audio))
        libraryDao.insert(row("e", 5, site = "secret.example", hidden = true))

        assertEquals(setOf("youtube.com", "vimeo.com"), libraryDao.observeSites(MediaKind.Video).first().toSet())
        assertEquals(2, libraryDao.observeSites(MediaKind.Video).first().size)
        assertEquals(listOf("soundcloud.com"), libraryDao.observeSites(MediaKind.Audio).first())
        assertEquals(3, libraryDao.observeSites(null).first().size)
    }

    @Test
    fun distinctIgnoringResumeSkipsResumeOnlyRewrites() = runTest {
        val id = libraryDao.insert(row("a", 1))
        libraryDao.insert(row("b", 2))
        val emissions = mutableListOf<List<LibraryItem>>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            libraryDao.observeVisible(null, null, null).distinctIgnoringResume().collect { emissions += it }
        }
        suspend fun settle() = withContext(Dispatchers.Default) { delay(300) }
        settle()
        libraryDao.setResume(id, 5_000)
        settle()
        libraryDao.setResume(id, 10_000)
        settle()
        assertEquals(1, emissions.size)

        libraryDao.update(libraryDao.byId(id)!!.copy(title = "renamed"))
        settle()
        assertEquals(2, emissions.size)
        assertTrue(emissions.last().any { it.title == "renamed" })
        job.cancel()
    }

    @Test
    fun sameIgnoringResumeComparesEverythingElse() {
        val a = row("a", 1)
        assertTrue(sameIgnoringResume(listOf(a), listOf(a.copy(resumePositionMs = 9))))
        assertFalse(sameIgnoringResume(listOf(a), listOf(a.copy(title = "x"))))
        assertFalse(sameIgnoringResume(listOf(a), listOf(a, a)))
        assertFalse(sameIgnoringResume(listOf(a, row("b", 2)), listOf(row("b", 2), a)))
    }

    @Test
    fun observeActiveKeepsOnlyQueuedAndRunningTasks() = runTest {
        val tasks = database.taskDao()
        TaskState.entries.forEachIndexed { i, state ->
            tasks.insert(
                app.unchuko.data.entities.DownloadTask(
                    url = "u$i", title = state.name, site = "youtube.com", thumbnailUrl = null, requestJson = "{}",
                    state = state, libraryItemId = null, createdAt = i.toLong(),
                )
            )
        }
        assertEquals(listOf("Running", "Queued"), tasks.observeActive().first().map { it.title })
    }

    @Test
    fun activeUrlsListsQueuedRunningAndPausedTasks() = runTest {
        val tasks = database.taskDao()
        TaskState.entries.forEachIndexed { i, state ->
            tasks.insert(
                app.unchuko.data.entities.DownloadTask(
                    url = "u-${state.name}", title = state.name, site = "youtube.com", thumbnailUrl = null,
                    requestJson = "{}", state = state, libraryItemId = null, createdAt = i.toLong(),
                )
            )
        }
        assertEquals(setOf("u-Queued", "u-Running", "u-Paused"), tasks.activeUrls().toSet())
    }

    @Test
    fun findByMediaIdsMatchesIdsOrSourceUrlsIncludingHidden() = runTest {
        libraryDao.insert(row("a", 1))
        libraryDao.insert(row("b", 2, hidden = true))
        libraryDao.insert(row("c", 3))
        // "x" matches no id; "https://youtube.com/c" is c's sourceUrl.
        val found = libraryDao.findByMediaIds(listOf("a", "b", "x"), listOf("https://youtube.com/c"))
        assertEquals(setOf("a", "b", "c"), found.map { it.mediaId }.toSet())
        assertEquals(emptyList(), libraryDao.findByMediaIds(emptyList(), emptyList()))
    }

    @Test
    fun findByMediaIdsChunkedSplitsPastTheVariableLimit() = runTest {
        // 2,000 ids (beyond SQLite's 999 bound-variable limit) + 5 urls: every chunk stays at SQL_IN_CHUNK.
        listOf(5, 950, 1999).forEachIndexed { i, n -> libraryDao.insert(row("id$n", i.toLong())) }
        libraryDao.insert(row("other", 9, site = "vimeo.com"))
        val calls = mutableListOf<Int>()
        val counting = object : LibraryDao by libraryDao {
            override suspend fun findByMediaIds(ids: List<String>, urls: List<String>): List<LibraryItem> {
                calls += ids.size + urls.size
                return libraryDao.findByMediaIds(ids, urls)
            }
        }
        val ids = (0 until 2000).map { "id$it" } + "id5" // a repeat is asked for once
        val found = counting.findByMediaIdsChunked(ids, (0 until 5).map { "https://vimeo.com/other$it" } + "https://vimeo.com/other")
        assertEquals(setOf("id5", "id950", "id1999", "other"), found.map { it.mediaId }.toSet())
        assertEquals(listOf(900, 900, 206), calls)
        assertTrue(calls.all { it <= SQL_IN_CHUNK })
        assertEquals(emptyList(), counting.findByMediaIdsChunked(emptyList()))
    }
}
