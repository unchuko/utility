package app.unchuko.player

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import app.unchuko.download.DownloadPaths
import app.unchuko.download.SubtitleStore
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.io.IOException

/**
 * Music and background audio: one ExoPlayer (gapless playlist) behind a MediaSession, so playback continues
 * with the screen off and shows lock-screen / notification controls. The UI talks to it via [PlayerController].
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var subtitleStore: SubtitleStore

    companion object {
        /** Custom command: `enabled` (Boolean) arms/disarms "pause at end of the current track". */
        const val CMD_SLEEP_END_OF_TRACK = "app.unchuko.SLEEP_END_OF_TRACK"
        const val ARG_ENABLED = "enabled"

        /** True while this process's session player is playing (IconApplier waits for it to stop). */
        @Volatile
        var isPlaying: Boolean = false
            private set
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        subtitleStore = SubtitleStore(DownloadPaths.subsDir(this))
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                Companion.isPlaying = isPlaying
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // The end-of-track sleep timer fires once.
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) player.pauseAtEndOfMediaItems = false
            }
        })
        session = MediaSession.Builder(this, player).setCallback(Callback(player)).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        isPlaying = false
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    @OptIn(UnstableApi::class)
    private inner class Callback(private val player: ExoPlayer) : MediaSession.Callback {
        private val sleepCommand = SessionCommand(CMD_SLEEP_END_OF_TRACK, Bundle.EMPTY)

        private fun isOwnApp(controller: MediaSession.ControllerInfo) = controller.packageName == packageName

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            // Our UI gets everything; trusted controllers (system UI, media buttons, the notification) get the
            // default commands; every other app is rejected so it can't read titles or drive playback.
            if (!isOwnApp(controller)) {
                return if (controller.isTrusted) super.onConnect(session, controller)
                else MediaSession.ConnectionResult.reject()
            }
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(sleepCommand).build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(commands).build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (!isOwnApp(controller) || customCommand.customAction != CMD_SLEEP_END_OF_TRACK) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            player.pauseAtEndOfMediaItems = args.getBoolean(ARG_ENABLED, false)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /**
         * Controllers send items with the URI in requestMetadata (MediaController strips localConfiguration).
         * Only our own app may queue media, and only content:// URIs or files inside filesDir/hidden.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            if (!isOwnApp(controller)) return Futures.immediateFailedFuture(UnsupportedOperationException())
            val resolved = mediaItems.mapNotNull { item ->
                val uri = item.requestMetadata.mediaUri ?: item.localConfiguration?.uri ?: return@mapNotNull null
                if (!isAllowed(uri)) return@mapNotNull null
                val withUri = item.buildUpon().setUri(uri).build()
                withSubtitles(withUri, subtitleStore)
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }

        private fun isAllowed(uri: Uri): Boolean = when (uri.scheme) {
            "content" -> true
            "file" -> try {
                val root = DownloadPaths.hiddenDir(this@PlaybackService).canonicalFile
                File(uri.path ?: return false).canonicalFile.path.startsWith(root.path + File.separator)
            } catch (_: IOException) {
                false
            }
            else -> false
        }
    }
}
