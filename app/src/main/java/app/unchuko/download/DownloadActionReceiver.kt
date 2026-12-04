package app.unchuko.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Handles the Pause / Cancel actions of the progress notification (not exported). */
class DownloadActionReceiver : BroadcastReceiver(), KoinComponent {
    private val queue: DownloadQueue by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
        if (taskId < 0) return
        val action = intent.action ?: return
        val pending = goAsync()
        scope.launch {
            try {
                when (action) {
                    ACTION_PAUSE -> queue.pause(taskId)
                    ACTION_CANCEL -> queue.cancel(taskId)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "app.unchuko.download.PAUSE"
        const val ACTION_CANCEL = "app.unchuko.download.CANCEL"
        const val EXTRA_TASK_ID = "taskId"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
