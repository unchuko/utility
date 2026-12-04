package app.unchuko.player

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import java.util.concurrent.ExecutionException

/** A connected player plus the one custom command [PlayerController] needs. */
interface PlayerConnection {
    val player: Player
    fun setPauseAtEndOfTrack(enabled: Boolean)
}

/** Connects to the playback service asynchronously; `onResult(null)` when it can't. Callback on the main thread. */
fun interface PlayerConnector {
    fun connect(onResult: (PlayerConnection?) -> Unit)
}

/** Production connector: a Media3 MediaController bound to [PlaybackService]. */
class MediaControllerConnector(private val context: Context) : PlayerConnector {
    override fun connect(onResult: (PlayerConnection?) -> Unit) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            val controller = try {
                future.get()
            } catch (_: ExecutionException) {
                null
            } catch (_: InterruptedException) {
                null
            }
            onResult(controller?.let(::Connection))
        }, ContextCompat.getMainExecutor(context))
    }

    private class Connection(private val controller: MediaController) : PlayerConnection {
        override val player: Player get() = controller

        override fun setPauseAtEndOfTrack(enabled: Boolean) {
            val args = Bundle().apply { putBoolean(PlaybackService.ARG_ENABLED, enabled) }
            controller.sendCustomCommand(SessionCommand(PlaybackService.CMD_SLEEP_END_OF_TRACK, Bundle.EMPTY), args)
        }
    }
}
