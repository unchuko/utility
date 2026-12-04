package app.unchuko.data.security

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.unchuko.data.settings.LockState
import app.unchuko.data.settings.SettingsStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LockoutPolicyTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private var clock = 1_000_000L
    private val policy = LockoutPolicy { clock }

    private fun fail(times: Int, from: LockState = LockState()): LockState {
        var s = from
        repeat(times) { s = policy.onFailure(s) }
        return s
    }

    @Test
    fun noDelayForFirstFour() {
        var s = LockState()
        repeat(4) {
            s = policy.onFailure(s)
            assertEquals(0L, policy.remainingMs(s))
        }
        assertEquals(4, s.failures)
    }

    @Test
    fun fifthFailureLocks30s() {
        val s = fail(5)
        assertEquals(5, s.failures)
        assertEquals(30_000L, policy.remainingMs(s))
        clock += 29_000
        assertEquals(1_000L, policy.remainingMs(s))
        clock += 1_000
        assertEquals(0L, policy.remainingMs(s))
    }

    @Test
    fun escalatesTo15Min() {
        var s = fail(5)
        s = policy.onFailure(s)
        assertEquals(60_000L, policy.remainingMs(s))
        s = policy.onFailure(s)
        assertEquals(300_000L, policy.remainingMs(s))
        s = policy.onFailure(s)
        assertEquals(900_000L, policy.remainingMs(s))
        s = policy.onFailure(s)
        assertEquals(900_000L, policy.remainingMs(s))
        assertEquals(9, s.failures)
    }

    @Test
    fun successResets() {
        val s = policy.onSuccess()
        assertEquals(LockState(), s)
        assertEquals(0L, policy.remainingMs(s))
        assertEquals(1, policy.onFailure(s).failures)
    }

    @Test
    fun stateSurvivesRestart() = runBlocking {
        val file = tmp.newFile("lock.preferences_pb")
        val scope1 = CoroutineScope(Dispatchers.IO + Job())
        val store1 = SettingsStore(PreferenceDataStoreFactory.create(scope = scope1) { file })
        repeat(5) { store1.updateLock { it.copy(state = policy.onFailure(it.state)) } }
        scope1.coroutineContext[Job]!!.cancelAndJoin() // release the file before "restarting"

        // "Restart": new DataStore on the same file, new policy instance, a little later.
        clock += 5_000
        val scope2 = CoroutineScope(Dispatchers.IO + Job())
        val store2 = SettingsStore(PreferenceDataStoreFactory.create(scope = scope2) { file })
        val restored = store2.lock.first().state
        val rebuilt = LockoutPolicy { clock }
        assertEquals(5, restored.failures)
        assertTrue(rebuilt.remainingMs(restored) > 0)
        assertEquals(25_000L, rebuilt.remainingMs(restored))
        scope2.cancel()
    }

    @Test
    fun clockForwardDoesNotClearLockoutWithinBoot() {
        var wall = 1_000_000L
        var uptime = 50_000L
        val p = LockoutPolicy(now = { wall }, elapsed = { uptime })
        var s = LockState()
        repeat(5) { s = p.onFailure(s) }
        kotlin.test.assertEquals(30_000L, p.remainingMs(s))

        wall += 24 * 3_600_000L // user moves the clock a day forward
        uptime += 1_000
        kotlin.test.assertEquals(29_000L, p.remainingMs(s))

        uptime += 29_000 // the real 30 s have passed
        kotlin.test.assertEquals(0L, p.remainingMs(s))
    }

    @Test
    fun rebootFallsBackToWallClockDeadline() {
        var wall = 1_000_000L
        var uptime = 500_000L
        val p = LockoutPolicy(now = { wall }, elapsed = { uptime })
        var s = LockState()
        repeat(5) { s = p.onFailure(s) }
        uptime = 1_000 // rebooted: uptime restarted
        wall += 10_000
        kotlin.test.assertEquals(20_000L, p.remainingMs(s))
    }
}
