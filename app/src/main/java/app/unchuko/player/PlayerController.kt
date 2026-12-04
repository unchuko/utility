package app.unchuko.player

import androidx.media3.common.MediaItem
import androidx.media3.common.C
import androidx.media3.common.Player
import app.unchuko.data.dao.LibraryDao
import app.unchuko.data.entities.LibraryItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RepeatMode { Off, All, One }

sealed interface SleepTimer {
    data class Minutes(val minutes: Int) : SleepTimer
    data object EndOfTrack : SleepTimer
}

/** What the mini-player and Now Playing show. */
data class NowPlaying(
    val item: LibraryItem,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val shuffle: Boolean,
    val repeat: RepeatMode,
    val hasNext: Boolean,
)

/**
 * The app side of [PlaybackService]: owns one MediaController connection, mirrors its state into [queue] and
 * [nowPlaying], and saves resume positions (every 5 s while playing, and on pause / stop / track change).
 */
class PlayerController(
    private val library: LibraryDao,
    private val connector: PlayerConnector,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val _queue = MutableStateFlow<List<LibraryItem>>(emptyList())
    val queue: StateFlow<List<LibraryItem>> = _queue.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val _sleepTimer = MutableStateFlow<SleepTimer?>(null)
    val sleepTimer: StateFlow<SleepTimer?> = _sleepTimer.asStateFlow()

    private var connection: PlayerConnection? = null
    private val controller: Player? get() = connection?.player
    private var connecting = false
    private val pending = mutableListOf<(Player) -> Unit>()
    private var ticker: Job? = null
    private var sleepJob: Job? = null
    private var lastItemId: Long? = null
    private var lastPositionMs: Long = 0
    /** True between play() and the controller receiving the items: keep the provisional [nowPlaying]. */
    private var awaitingPlayback = false

    /**
     * Plays [item] (first of [queue], gapless playlist) through Media3. [startMs] overrides the resume
     * position (e.g. the video player's position on "Audio"); otherwise [ResumePolicy] decides.
     */
    fun play(
        item: LibraryItem,
        audioOnly: Boolean = false,
        startMs: Long? = null,
        queue: List<LibraryItem> = listOf(item),
    ) {
        val list = if (queue.any { it.id == item.id }) queue else listOf(item) + queue
        val index = list.indexOfFirst { it.id == item.id }
        val start = startMs ?: ResumePolicy.startPositionMs(item.resumePositionMs, (item.durationSec ?: 0) * 1000L)
        _queue.value = list
        // Provisional state right away: the MediaController may still be connecting, and Now Playing must not
        // read "null" as "nothing playing".
        _nowPlaying.value = NowPlaying(
            item = item,
            isPlaying = true,
            positionMs = start,
            durationMs = (item.durationSec ?: 0) * 1000L,
            shuffle = _nowPlaying.value?.shuffle ?: false,
            repeat = _nowPlaying.value?.repeat ?: RepeatMode.Off,
            hasNext = index < list.lastIndex,
        )
        awaitingPlayback = true
        withController { c ->
            saveCurrent(c)
            // Audio-only playback of a video: don't decode the picture at all.
            c.trackSelectionParameters = c.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly)
                .build()
            c.setMediaItems(list.map(::toMediaItem), index, start)
            awaitingPlayback = false
            c.prepare()
            c.play()
            refresh(c)
        }
    }

    fun togglePlayPause() = withController { if (it.isPlaying) it.pause() else it.play() }
    fun next() = withController { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController { it.seekTo(ms); refresh(it) }
    fun skipTo(index: Int) = withController { if (index in 0 until it.mediaItemCount) it.seekToDefaultPosition(index) }
    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** Stops playback and clears the queue (the mini-player disappears). */
    fun stop() = withController { c ->
        saveCurrent(c)
        c.stop()
        c.clearMediaItems()
        _queue.value = emptyList()
        _nowPlaying.value = null
        setSleepTimer(null)
    }

    /** 15/30/60-minute timers pause playback; [SleepTimer.EndOfTrack] pauses when the current track ends. */
    fun setSleepTimer(timer: SleepTimer?) {
        sleepJob?.cancel()
        sleepJob = null
        _sleepTimer.value = timer
        connection?.setPauseAtEndOfTrack(timer == SleepTimer.EndOfTrack)
        if (timer is SleepTimer.Minutes) {
            sleepJob = scope.launch {
                delay(timer.minutes * 60_000L)
                controller?.pause()
                _sleepTimer.value = null
            }
        }
    }

    /** Saves a resume position from the HTML video player (fire-and-forget, survives leaving the screen). */
    fun saveResume(itemId: Long, positionMs: Long) {
        scope.launch(Dispatchers.IO) { library.setResume(itemId, positionMs) }
    }

    private fun withController(block: (Player) -> Unit) {
        controller?.let { return block(it) }
        pending += block
        if (connecting) return
        connecting = true
        connector.connect { connected ->
            connecting = false
            if (connected == null) {
                pending.clear()
                awaitingPlayback = false
                // Couldn't reach the service: drop the provisional state so the UI doesn't wait forever.
                _queue.value = emptyList()
                _nowPlaying.value = null
                return@connect
            }
            connection = connected
            connected.player.addListener(listener)
            startTicker()
            val queued = pending.toList()
            pending.clear()
            queued.forEach { it(connected.player) }
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            controller?.let(::refresh)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) controller?.let(::saveCurrent)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // The previous track finished on its own: next time it starts from the top.
            val previous = lastItemId
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && previous != null) saveResume(previous, 0)
            else if (previous != null) saveResume(previous, lastPositionMs)
            lastItemId = mediaItem?.mediaId?.toLongOrNull()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) lastItemId?.let { saveResume(it, 0) }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && _sleepTimer.value == SleepTimer.EndOfTrack) {
                _sleepTimer.value = null
            }
        }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            var sinceSave = 0L
            while (isActive) {
                delay(TICK_MS)
                val c = controller ?: continue
                if (!c.isPlaying) continue
                refresh(c)
                sinceSave += TICK_MS
                if (sinceSave >= SAVE_EVERY_MS) {
                    sinceSave = 0
                    saveCurrent(c)
                }
            }
        }
    }

    private fun saveCurrent(c: Player) {
        val id = c.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val position = c.currentPosition.coerceAtLeast(0)
        saveResume(id, position)
    }

    private fun refresh(c: Player) {
        val id = c.currentMediaItem?.mediaId?.toLongOrNull()
        val item = id?.let { wanted -> _queue.value.firstOrNull { it.id == wanted } }
        if (item == null) {
            if (!awaitingPlayback) _nowPlaying.value = null
            return
        }
        lastItemId = item.id
        lastPositionMs = c.currentPosition.coerceAtLeast(0)
        val duration = c.duration.takeIf { it > 0 } ?: ((item.durationSec ?: 0) * 1000L)
        _nowPlaying.value = NowPlaying(
            item = item,
            isPlaying = c.isPlaying || (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING),
            positionMs = lastPositionMs,
            durationMs = duration,
            shuffle = c.shuffleModeEnabled,
            repeat = when (c.repeatMode) {
                Player.REPEAT_MODE_ALL -> RepeatMode.All
                Player.REPEAT_MODE_ONE -> RepeatMode.One
                else -> RepeatMode.Off
            },
            hasNext = c.hasNextMediaItem(),
        )
    }

    private fun toMediaItem(item: LibraryItem): MediaItem {
        val uri = MediaFiles.playableUri(item)
        return MediaItem.Builder()
            .setMediaId(item.id.toString())
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(metadataFor(item))
            .build()
    }

    private companion object {
        const val TICK_MS = 500L
        const val SAVE_EVERY_MS = 5_000L
    }
}
