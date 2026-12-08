package app.unchuko.player

import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RepeatMode { Off, All, One }

/** Outcome of [PlayerController.addToQueue]. */
sealed interface QueueAddResult {
    /** Nothing is loaded: there is no queue to add to. */
    data object NothingLoaded : QueueAddResult

    /** Every item was already in the queue. */
    data object AlreadyQueued : QueueAddResult

    /** Videos and music don't share a queue; nothing was added. */
    data object MixedKinds : QueueAddResult

    data class Added(val count: Int) : QueueAddResult
}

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

/** What the video screen shows: picture size, loading/ended, speed, subtitle choice, audio-only. */
data class VideoState(
    val width: Int = 0,
    val height: Int = 0,
    val isBuffering: Boolean = false,
    val ended: Boolean = false,
    val speed: Float = 1f,
    val subtitles: List<String> = emptyList(),
    val subtitle: String? = null,
    val audioOnly: Boolean = false,
    /** Set when the current item failed to decode on this phone; cleared on the next play. */
    val playbackError: PlaybackIssue? = null,
)

/**
 * The app side of [PlaybackService]: owns one MediaController connection, mirrors its state into [queue] and
 * [nowPlaying], and saves resume positions (every 5 s while playing, and on pause / stop / track change).
 */
@OptIn(UnstableApi::class)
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

    private val _video = MutableStateFlow(VideoState())
    private var lastVideoFormat: Format? = null
    val video: StateFlow<VideoState> = _video.asStateFlow()

    /** Current subtitle cues, for a Media3 SubtitleView over the video surface. */
    private val _cues = MutableStateFlow<List<Cue>>(emptyList())
    val cues: StateFlow<List<Cue>> = _cues.asStateFlow()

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
    /** The SurfaceView the player currently renders into, so a stale detach can't clear a newer one. */
    private var videoSurface: SurfaceView? = null
    /** What a touch-and-hold changed, to put back on release; null when not holding. */
    private var boost: SpeedBoost? = null
    /** Between [startSpeedBoost] and [endSpeedBoost], whether or not the player has been reached yet. */
    private var boostWanted = false

    private data class SpeedBoost(val previousSpeed: Float, val pauseAfter: Boolean)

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
        // Every newly played item starts with subtitles off and no size (the previous item's aspect would
        // otherwise drive the orientation lock until the new one reports its own).
        // A new play is never "ended", even before the controller reports (the Player route reads it to reattach).
        _video.update {
            it.copy(audioOnly = audioOnly, subtitle = null, width = 0, height = 0, playbackError = null, ended = false)
        }
        lastVideoFormat = null
        withController { c ->
            saveCurrent(c)
            // Audio-only playback of a video: don't decode the picture at all.
            c.trackSelectionParameters = c.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            c.setMediaItems(list.map(::toMediaItem), index, start)
            awaitingPlayback = false
            c.prepare()
            c.play()
            refresh(c)
        }
    }

    /** Plays a video on its own (replaces the queue), resuming per [ResumePolicy]. */
    fun playVideo(item: LibraryItem) = play(item, audioOnly = false, queue = listOf(item))

    /**
     * Appends [items] to the end of the queue without interrupting playback. Items already queued are skipped
     * (an id appears at most once in the queue), and videos and music never share a queue. A queue that had
     * ended resumes at the first added item.
     */
    fun addToQueue(items: List<LibraryItem>): QueueAddResult {
        val queue = _queue.value
        if (queue.isEmpty()) return QueueAddResult.NothingLoaded
        if (items.any { item -> queue.any { it.kind != item.kind } }) return QueueAddResult.MixedKinds
        val queued = queue.mapTo(HashSet()) { it.id }
        val added = items.filter { queued.add(it.id) }
        if (added.isEmpty()) return QueueAddResult.AlreadyQueued
        _queue.value = queue + added
        withController { c ->
            val firstAdded = c.mediaItemCount
            c.addMediaItems(added.map(::toMediaItem))
            if (c.playbackState == Player.STATE_ENDED) {
                c.seekToDefaultPosition(firstAdded)
                c.play()
            }
            refresh(c)
        }
        return QueueAddResult.Added(added.size)
    }

    /**
     * Drops [ids] from the queue (after Hide or Delete, so a hidden item's title and artwork leave the
     * notification, mini player and Now Playing). If the current item goes, playback moves on to the next one;
     * with nothing left it stops.
     */
    fun removeFromQueue(ids: Set<Long>) {
        val queue = _queue.value
        if (ids.isEmpty() || queue.none { it.id in ids }) return
        val remaining = queue.filter { it.id !in ids }
        val now = _nowPlaying.value
        if (remaining.isEmpty()) {
            _queue.value = emptyList()
            _nowPlaying.value = null
            stop()
            return
        }
        _queue.value = remaining
        if (now != null && now.item.id in ids) {
            // Provisional until the controller reports: the next surviving item after the removed one.
            val next = queue.drop(queue.indexOfFirst { it.id == now.item.id } + 1).firstOrNull { it.id !in ids }
            _nowPlaying.value = next?.let {
                now.copy(item = it, positionMs = 0, durationMs = (it.durationSec ?: 0) * 1000L)
            }
        }
        withController { c ->
            for (i in c.mediaItemCount - 1 downTo 0) {
                if (c.getMediaItemAt(i).mediaId.toLongOrNull() in ids) c.removeMediaItem(i)
            }
            refresh(c)
        }
    }

    fun pause() = withController { it.pause() }

    fun attachVideoSurface(view: SurfaceView) = withController { c ->
        videoSurface = view
        c.setVideoSurfaceView(view)
    }

    /** Detaches [view] only if it is still the attached surface (a newer screen may already own the player). */
    fun detachVideoSurface(view: SurfaceView) = withController { c ->
        if (videoSurface !== view) return@withController
        videoSurface = null
        c.clearVideoSurfaceView(view)
    }

    fun seekBy(deltaMs: Long) = withController { c ->
        c.seekTo(seekTarget(c.currentPosition, deltaMs, c.duration))
        refresh(c)
    }

    fun cycleSpeed() = withController { c ->
        val speed = nextSpeed(c.playbackParameters.speed)
        c.setPlaybackSpeed(speed)
        _video.update { it.copy(speed = speed) }
    }

    /**
     * Touch-and-hold: plays at [speed] until [endSpeedBoost], which puts back the speed set before (whatever it
     * was) and, if playback was paused, pauses again. A second start while boosted is ignored.
     */
    fun startSpeedBoost(speed: Float = HOLD_SPEED) {
        if (boostWanted) return
        boostWanted = true
        withController { c ->
            // Released (or dropped) before the player was reached: nothing to apply.
            if (!boostWanted || boost != null) return@withController
            boost = SpeedBoost(previousSpeed = c.playbackParameters.speed, pauseAfter = !c.playWhenReady)
            c.setPlaybackSpeed(speed)
            if (!c.playWhenReady) c.play()
        }
    }

    fun endSpeedBoost() {
        boostWanted = false
        val b = boost ?: return
        boost = null
        withController { c ->
            c.setPlaybackSpeed(b.previousSpeed)
            if (b.pauseAfter) c.pause()
        }
    }

    /** Off → each subtitle language in turn → off. */
    fun cycleSubtitle() = withController { c ->
        val next = nextSubtitle(_video.value.subtitles, _video.value.subtitle)
        val builder = c.trackSelectionParameters.buildUpon()
        if (next == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setPreferredTextLanguage(next)
        }
        c.trackSelectionParameters = builder.build()
        _video.update { it.copy(subtitle = next) }
    }

    /** Keeps the same item playing; only stops (or resumes) decoding the picture. */
    fun setAudioOnly(enabled: Boolean) = withController { c ->
        c.trackSelectionParameters = c.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, enabled)
            .build()
        _video.update { it.copy(audioOnly = enabled) }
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
        _video.update { it.copy(width = 0, height = 0, isBuffering = false, ended = false) }
        _cues.value = emptyList()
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

    /** Saves a resume position for [itemId] (fire-and-forget, survives leaving the screen). */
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
                // A dropped hold must not block the next one.
                boostWanted = false
                // Couldn't reach the service: drop the provisional state so the UI doesn't wait forever.
                _queue.value = emptyList()
                _nowPlaying.value = null
                return@connect
            }
            connection = connected
            connected.player.addListener(listener)
            syncVideo(connected.player)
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
            _video.update {
                it.copy(isBuffering = playbackState == Player.STATE_BUFFERING, ended = playbackState == Player.STATE_ENDED)
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _video.update { it.copy(width = videoSize.width, height = videoSize.height) }
        }

        // play() clears the size; an item the same size as the last one fires no size change, so re-read it here.
        override fun onRenderedFirstFrame() {
            val size = controller?.videoSize ?: return
            if (size.width > 0 && size.height > 0) _video.update { it.copy(width = size.width, height = size.height) }
        }

        override fun onTracksChanged(tracks: Tracks) {
            tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }?.let { lastVideoFormat = it.mediaTrackGroup.getFormat(0) }
            updateSubtitles(tracks)
        }

        override fun onPlayerError(error: PlaybackException) {
            // Through a MediaController the error arrives as a plain PlaybackException (no renderer format), so
            // the label comes from the last video track seen.
            val format = (error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat ?: lastVideoFormat
            val label = format?.let { PlaybackIssue.formatLabel(it.sampleMimeType, it.width, it.height) }
            PlaybackIssue.from(error.errorCode, label)?.let { issue -> _video.update { it.copy(playbackError = issue) } }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            _video.update { it.copy(speed = playbackParameters.speed) }
        }

        override fun onCues(cueGroup: CueGroup) {
            _cues.value = cueGroup.cues
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && _sleepTimer.value == SleepTimer.EndOfTrack) {
                _sleepTimer.value = null
            }
        }
    }

    /** Subtitle languages of the current item, distinct, in track order. */
    private fun updateSubtitles(tracks: Tracks) {
        val languages = tracks.groups
            .filter { it.type == C.TRACK_TYPE_TEXT }
            .mapNotNull { it.mediaTrackGroup.getFormat(0).language }
            .distinct()
        _video.update {
            // A new item without the chosen language: show "off" (tracks are briefly empty between items, so
            // keep the choice then).
            val subtitle = it.subtitle.takeIf { lang -> languages.isEmpty() || lang in languages }
            it.copy(subtitles = languages, subtitle = subtitle)
        }
    }

    /** Video state from a freshly connected player (it may already be playing). */
    private fun syncVideo(c: Player) {
        _video.update {
            it.copy(
                width = c.videoSize.width,
                height = c.videoSize.height,
                isBuffering = c.playbackState == Player.STATE_BUFFERING,
                ended = c.playbackState == Player.STATE_ENDED,
                speed = c.playbackParameters.speed,
            )
        }
        updateSubtitles(c.currentTracks)
        _cues.value = c.currentCues.cues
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
