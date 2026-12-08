package app.unchuko.player

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.robolectric.Shadows.shadowOf

/** Minimal in-memory player: records what the controller asks for and exposes it as [State]. */
internal class FakePlayer : SimpleBasePlayer(Looper.getMainLooper()) {
    var items: List<MediaItem> = emptyList()
    var index = 0
    var positionMs = 0L
    var durationMs = C.TIME_UNSET
    var fState = Player.STATE_IDLE
    var fPlayWhenReady = false
    var params = PlaybackParameters.DEFAULT
    var trackParams: TrackSelectionParameters = TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT
    var tracks: Tracks = Tracks.EMPTY
    var fVideoSize: VideoSize = VideoSize.UNKNOWN
    var cues: CueGroup = CueGroup.EMPTY_TIME_ZERO
    var videoOutput: Any? = null
    var firstFrame = false
    var error: androidx.media3.common.PlaybackException? = null
    var setMediaItemsCalls = 0
    var lastSetMediaItemsCount = -1

    /** Push field changes to listeners, as a real player would. */
    fun update(block: FakePlayer.() -> Unit) {
        block()
        invalidateState()
        shadowOf(Looper.getMainLooper()).idle()
    }

    override fun getState(): State = State.Builder()
        .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
        .setPlaylist(
            items.mapIndexed { i, item ->
                MediaItemData.Builder("uid$i")
                    .setMediaItem(item)
                    .setDurationUs(if (durationMs == C.TIME_UNSET) C.TIME_UNSET else durationMs * 1000)
                    .setTracks(if (i == index) tracks else Tracks.EMPTY)
                    .build()
            },
        )
        .setCurrentMediaItemIndex(index)
        .setContentPositionMs(positionMs)
        .setPlaybackState(if (items.isEmpty()) Player.STATE_IDLE else fState)
        .setPlayWhenReady(fPlayWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .setPlaybackParameters(params)
        .setTrackSelectionParameters(trackParams)
        .setVideoSize(fVideoSize)
        .setCurrentCues(cues)
        .setNewlyRenderedFirstFrame(firstFrame)
        .setPlayerError(error)
        .build()

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        setMediaItemsCalls++
        lastSetMediaItemsCount = mediaItems.size
        items = mediaItems.toList()
        index = startIndex.coerceAtLeast(0)
        positionMs = startPositionMs.coerceAtLeast(0)
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        fState = Player.STATE_READY
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        fPlayWhenReady = playWhenReady
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (mediaItemIndex != C.INDEX_UNSET) index = mediaItemIndex
        this.positionMs = positionMs
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        params = playbackParameters
        return Futures.immediateVoidFuture()
    }

    override fun handleSetTrackSelectionParameters(trackSelectionParameters: TrackSelectionParameters): ListenableFuture<*> {
        trackParams = trackSelectionParameters
        return Futures.immediateVoidFuture()
    }

    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> {
        this.videoOutput = videoOutput
        return Futures.immediateVoidFuture()
    }

    /** Deliberately naive: clears whatever is attached, so only the controller can protect a newer surface. */
    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> {
        this.videoOutput = null
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        fState = Player.STATE_IDLE
        return Futures.immediateVoidFuture()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        items = items.filterIndexed { i, _ -> i !in fromIndex until toIndex }
        index = 0
        return Futures.immediateVoidFuture()
    }

    override fun handleAddMediaItems(index: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
        items = items.toMutableList().apply { addAll(index.coerceIn(0, size), mediaItems) }
        return Futures.immediateVoidFuture()
    }
}

internal class FakeConnection(override val player: Player) : PlayerConnection {
    override fun setPauseAtEndOfTrack(enabled: Boolean) = Unit
}
