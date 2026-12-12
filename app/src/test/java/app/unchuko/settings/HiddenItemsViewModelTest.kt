package app.unchuko.settings

import app.unchuko.data.entities.LibraryItem
import app.unchuko.data.settings.LockSettings
import app.unchuko.library.libraryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HiddenItemsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun hiddenItemsRequireLockEnabled() = runTest(dispatcher) {
        val secret = libraryItem(1, "youtube.com", hidden = true)
        val lock = MutableStateFlow(LockSettings(enabled = false))
        val hidden = MutableStateFlow(listOf(secret))
        val unhidden = mutableListOf<LibraryItem>()
        val vm = HiddenItemsViewModel(lock, hidden, unhide = { unhidden += it })
        backgroundScope.launch { vm.access.collect {} }

        // Lock off: nothing is shown, even after an "unlock".
        assertEquals(HiddenAccess.LockOff, vm.access.value)
        vm.onUnlocked()
        assertEquals(HiddenAccess.LockOff, vm.access.value)

        // Enabled without a PIN on record does not count.
        lock.value = LockSettings(enabled = true, pinHash = null)
        assertEquals(HiddenAccess.LockOff, vm.access.value)

        // Lock on: an unlock prompt comes first, every visit (a fresh ViewModel).
        lock.value = LockSettings(enabled = true, pinHash = "hash")
        val fresh = HiddenItemsViewModel(lock, hidden, unhide = { unhidden += it })
        backgroundScope.launch { fresh.access.collect {} }
        assertEquals(HiddenAccess.NeedsUnlock, fresh.access.value)
        fresh.onUnlocked()
        assertEquals(HiddenAccess.Unlocked(listOf(secret)), fresh.access.value)

        fresh.unhide(secret)
        assertEquals(listOf(secret), unhidden)

        // Turning the lock off hides the list again.
        lock.value = LockSettings(enabled = false)
        assertEquals(HiddenAccess.LockOff, fresh.access.value)
    }

    private class FakeFiles : UnhideFiles {
        val log = mutableListOf<String>()
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun publishCopy(item: LibraryItem): String {
            log += "publish:${item.id}"
            gate?.await()
            return "content://media/${item.id}"
        }
        override suspend fun deletePublished(uri: String) { log += "deletePublished:$uri" }
        override suspend fun deletePrivate(item: LibraryItem) { log += "deletePrivate:${item.id}" }
    }

    private val unlockedLock = MutableStateFlow(LockSettings(enabled = true, pinHash = "hash"))

    @Test
    fun unhideFailureKeepsHiddenCopy() = runTest(dispatcher) {
        val secret = libraryItem(1, "youtube.com", hidden = true)
        val files = FakeFiles()
        val unhider = ItemUnhider(files) { throw IllegalStateException("db closed") }
        val vm = HiddenItemsViewModel(unlockedLock, MutableStateFlow(listOf(secret)), unhider::unhide)
        val messages = mutableListOf<String>()
        backgroundScope.launch { vm.messages.collect { messages += it } }

        vm.unhide(secret)

        // Published copy rolled back, private file kept: the item stays hidden and intact.
        assertEquals(listOf("publish:1", "deletePublished:content://media/1"), files.log)
        assertEquals(listOf("Couldn't unhide this item"), messages)
    }

    @Test
    fun unhideSuccessDeletesPrivateAfterDbUpdate() = runTest(dispatcher) {
        val secret = libraryItem(1, "youtube.com", hidden = true)
        val files = FakeFiles()
        val updated = mutableListOf<LibraryItem>()
        ItemUnhider(files) { files.log += "update:${it.contentUri}:${it.isHidden}"; updated += it }.unhide(secret)
        assertEquals(listOf("publish:1", "update:content://media/1:false", "deletePrivate:1"), files.log)
    }

    /** A Video-kind audio file hidden before kinds came from the file: unhide puts it in Music, so the row says Audio. */
    @Test
    fun unhideLegacyVideoKindAudioFileBecomesAudio() = runTest(dispatcher) {
        val legacy = libraryItem(3, "jiosaavn.com", kind = app.unchuko.data.entities.MediaKind.Video, hidden = true)
            .copy(contentUri = "/data/hidden/Leja Re [IcoLuefJ].m4a")
        val video = libraryItem(4, "youtube.com", hidden = true).copy(contentUri = "/data/hidden/Clip [abc].mp4")
        val updated = mutableListOf<LibraryItem>()
        val unhider = ItemUnhider(FakeFiles()) { updated += it }
        unhider.unhide(legacy)
        unhider.unhide(video)
        assertEquals(
            listOf(app.unchuko.data.entities.MediaKind.Audio, app.unchuko.data.entities.MediaKind.Video),
            updated.map { it.kind },
        )
    }

    @Test
    fun unhideDoubleTapPublishesOnce() = runTest(dispatcher) {
        val secret = libraryItem(1, "youtube.com", hidden = true)
        val files = FakeFiles().apply { gate = CompletableDeferred() }
        val unhider = ItemUnhider(files) {}
        val vm = HiddenItemsViewModel(unlockedLock, MutableStateFlow(listOf(secret)), unhider::unhide)

        vm.unhide(secret)
        vm.unhide(secret) // second tap while the first is still copying
        files.gate!!.complete(Unit)
        vm.unhide(secret) // a later tap (after completion) is allowed again

        assertEquals(2, files.log.count { it == "publish:1" })
        assertTrue(files.log.indexOf("deletePrivate:1") > files.log.indexOf("publish:1"))
    }

    @Test
    fun accessStartsLoading() = runTest(dispatcher) {
        val vm = HiddenItemsViewModel(unlockedLock, MutableStateFlow(emptyList()), unhide = {})
        assertEquals(HiddenAccess.Loading, vm.access.value)
        backgroundScope.launch { vm.access.collect {} }
        assertEquals(HiddenAccess.NeedsUnlock, vm.access.value)
        vm.access.first()
    }

    @Test
    fun hiddenItemsPlayPassesFromHidden() {
        val video = libraryItem(7, "youtube.com").copy(isHidden = true)
        assertEquals(app.unchuko.nav.Player(7, fromHidden = true), hiddenPlayRoute(video))
        val song = libraryItem(8, "youtube.com", kind = app.unchuko.data.entities.MediaKind.Audio).copy(isHidden = true)
        assertEquals(app.unchuko.nav.Player(8, fromHidden = true), hiddenPlayRoute(song))
        assertTrue(!app.unchuko.player.playerRefuses(isHidden = true, fromHidden = hiddenPlayRoute(song).fromHidden))
    }
}
