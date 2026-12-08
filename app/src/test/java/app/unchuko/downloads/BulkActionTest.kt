package app.unchuko.downloads

import app.unchuko.data.entities.TaskState
import app.unchuko.data.entities.TaskState.Done
import app.unchuko.data.entities.TaskState.Failed
import app.unchuko.data.entities.TaskState.Paused
import app.unchuko.data.entities.TaskState.Queued
import app.unchuko.data.entities.TaskState.Running
import org.junit.Assert.assertEquals
import org.junit.Test

class BulkActionTest {
    private fun of(vararg s: TaskState) = bulkAction(s.toList())

    @Test fun emptyQueueShowsPauseAll() = assertEquals(BulkAction.PauseAll, of())

    @Test fun allPausedShowsResumeAll() = assertEquals(BulkAction.ResumeAll, of(Paused, Paused))

    @Test fun pausedWithOnlyFinishedOrFailedShowsResumeAll() =
        assertEquals(BulkAction.ResumeAll, of(Paused, Done, Failed))

    @Test fun mixOfPausedAndRunningKeepsPauseAll() = assertEquals(BulkAction.PauseAll, of(Paused, Running))

    @Test fun mixOfPausedAndQueuedKeepsPauseAll() = assertEquals(BulkAction.PauseAll, of(Queued, Paused))

    @Test fun onlyActiveShowsPauseAll() = assertEquals(BulkAction.PauseAll, of(Running, Queued))

    @Test fun failedAloneIsNotResumable() = assertEquals(BulkAction.PauseAll, of(Failed, Done))

    @Test fun chipStateSaysWhetherAllArePaused() {
        assertEquals("All downloads paused", bulkActionStateDescription(BulkAction.ResumeAll))
        assertEquals("Downloads not paused", bulkActionStateDescription(BulkAction.PauseAll))
    }
}
