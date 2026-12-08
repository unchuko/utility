package app.unchuko.player

import android.app.Application
import android.os.Looper
import android.view.SurfaceView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.test.core.app.ApplicationProvider
import app.unchuko.data.entities.MediaKind
import app.unchuko.library.FakeLibraryDao
import app.unchuko.library.libraryItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class PlayerControllerVideoTest {

    private val scope = TestScope(UnconfinedTestDispatcher())
    private val fake = FakePlayer()
    private val controller = PlayerController(FakeLibraryDao(), { it(FakeConnection(fake)) }, scope)
    private val video = libraryItem(7, "youtube.com", kind = MediaKind.Video, title = "Clip")

    @After
    fun tearDown() {
        scope.cancel()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun textTracks(vararg languages: String) = Tracks(
        languages.map { lang ->
            Tracks.Group(
                TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.TEXT_VTT).setLanguage(lang).build()),
                false,
                intArrayOf(C.FORMAT_HANDLED),
                booleanArrayOf(false),
            )
        },
    )

    @Test
    fun playClearsEndedAtOnce() {
        controller.playVideo(video)
        idle()
        fake.update { fState = Player.STATE_ENDED }
        assertTrue(controller.video.value.ended)

        controller.playVideo(libraryItem(8, "youtube.com"))

        assertFalse(controller.video.value.ended) // before the player reports its new state
    }

    @Test
    fun addToAnEndedQueueResumesAtTheFirstAddedItem() {
        val a = libraryItem(1, "youtube.com")
        val b = libraryItem(2, "youtube.com")
        controller.playVideo(a)
        idle()
        fake.update { fState = Player.STATE_ENDED; fPlayWhenReady = false }

        assertEquals(QueueAddResult.Added(1), controller.addToQueue(listOf(b)))
        idle()

        assertEquals(listOf("1", "2"), fake.items.map { it.mediaId })
        assertEquals(1, fake.index)
        assertTrue(fake.fPlayWhenReady)
    }

    @Test
    fun removingTheCurrentItemDropsItFromPlayerAndState() {
        val a = libraryItem(1, "youtube.com", title = "Secret")
        val b = libraryItem(2, "youtube.com", title = "Next")
        controller.play(a, queue = listOf(a, b))
        idle()

        controller.removeFromQueue(setOf(1))
        idle()

        assertEquals(listOf("2"), fake.items.map { it.mediaId })
        assertEquals(listOf(b), controller.queue.value)
        assertEquals("Next", controller.nowPlaying.value?.item?.title)
    }

    @Test
    fun playVideoReplacesQueue() {
        val a = libraryItem(1, "youtube.com", kind = MediaKind.Audio)
        val b = libraryItem(2, "youtube.com", kind = MediaKind.Audio)
        controller.play(a, queue = listOf(a, b))
        idle()
        assertEquals(2, controller.queue.value.size)

        controller.playVideo(video)
        idle()

        assertEquals(listOf(video), controller.queue.value)
        assertEquals(video, controller.nowPlaying.value?.item)
        assertEquals(1, fake.lastSetMediaItemsCount)
        assertEquals(2, fake.setMediaItemsCalls)
        assertFalse(controller.video.value.audioOnly)
    }

    @Test
    fun seekByClampsToDuration() {
        controller.playVideo(video)
        fake.update { durationMs = 60_000; positionMs = 55_000 }

        controller.seekBy(SEEK_STEP_MS)
        idle()
        assertEquals(60_000, fake.positionMs)

        fake.update { positionMs = 4_000 }
        controller.seekBy(-SEEK_STEP_MS)
        idle()
        assertEquals(0, fake.positionMs)
    }

    @Test
    fun cycleSpeedSetsPlaybackSpeed() {
        controller.playVideo(video)
        idle()

        controller.cycleSpeed()
        idle()

        assertEquals(1.25f, fake.params.speed)
        assertEquals(1.25f, controller.video.value.speed)
    }

    @Test
    fun cycleSubtitleDisablesThenSelects() {
        controller.playVideo(video)
        fake.update { tracks = textTracks("en", "hi") }
        assertEquals(listOf("en", "hi"), controller.video.value.subtitles)

        controller.cycleSubtitle()
        idle()
        assertEquals(listOf("en"), fake.trackParams.preferredTextLanguages)
        assertFalse(C.TRACK_TYPE_TEXT in fake.trackParams.disabledTrackTypes)
        assertEquals("en", controller.video.value.subtitle)

        controller.cycleSubtitle()
        idle()
        assertEquals(listOf("hi"), fake.trackParams.preferredTextLanguages)
        assertEquals("hi", controller.video.value.subtitle)

        controller.cycleSubtitle()
        idle()
        assertTrue(C.TRACK_TYPE_TEXT in fake.trackParams.disabledTrackTypes)
        assertNull(controller.video.value.subtitle)
    }

    @Test
    fun playResetsSubtitlesOff() {
        controller.playVideo(video)
        fake.update { tracks = textTracks("en", "hi") }
        controller.cycleSubtitle()
        idle()
        assertEquals("en", controller.video.value.subtitle)

        controller.playVideo(libraryItem(8, "youtube.com", kind = MediaKind.Video))
        idle()

        assertTrue(C.TRACK_TYPE_TEXT in fake.trackParams.disabledTrackTypes)
        assertNull(controller.video.value.subtitle)
    }

    @Test
    fun setAudioOnlyKeepsSubtitle() {
        controller.playVideo(video)
        fake.update { tracks = textTracks("en") }
        controller.cycleSubtitle()
        controller.setAudioOnly(true)
        controller.setAudioOnly(false)
        idle()

        assertEquals("en", controller.video.value.subtitle)
        assertFalse(C.TRACK_TYPE_TEXT in fake.trackParams.disabledTrackTypes)
    }

    @Test
    fun setAudioOnlyTogglesVideoTrack() {
        controller.playVideo(video)
        idle()
        val calls = fake.setMediaItemsCalls

        controller.setAudioOnly(true)
        idle()
        assertTrue(C.TRACK_TYPE_VIDEO in fake.trackParams.disabledTrackTypes)
        assertTrue(controller.video.value.audioOnly)

        controller.setAudioOnly(false)
        idle()
        assertFalse(C.TRACK_TYPE_VIDEO in fake.trackParams.disabledTrackTypes)
        assertFalse(controller.video.value.audioOnly)

        assertEquals(calls, fake.setMediaItemsCalls)
    }

    @Test
    fun playAudioOnlySetsVideoState() {
        controller.play(video, audioOnly = true)
        idle()
        assertTrue(controller.video.value.audioOnly)
        assertTrue(C.TRACK_TYPE_VIDEO in fake.trackParams.disabledTrackTypes)
    }

    @Test
    fun detachIgnoresStaleSurface() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val a = SurfaceView(context)
        val b = SurfaceView(context)
        controller.playVideo(video)

        controller.attachVideoSurface(a)
        controller.attachVideoSurface(b)
        controller.detachVideoSurface(a)
        idle()
        assertSame(b, fake.videoOutput)

        controller.detachVideoSurface(b)
        idle()
        assertNull(fake.videoOutput)
    }

    @Test
    fun videoSizeUpdatesState() {
        controller.playVideo(video)
        fake.update { fVideoSize = VideoSize(1920, 1080) }

        assertEquals(1920, controller.video.value.width)
        assertEquals(1080, controller.video.value.height)
    }

    @Test
    fun playingAnotherItemDropsThePreviousVideoSize() {
        controller.playVideo(video)
        fake.update { fVideoSize = VideoSize(1920, 1080) }

        controller.playVideo(libraryItem(8, "youtube.com", kind = MediaKind.Video, title = "Vertical"))
        idle()

        // No stale aspect from the previous item until the new one reports its size.
        assertEquals(0, controller.video.value.width)
        assertEquals(0, controller.video.value.height)
    }

    @Test
    fun sameSizeNextItemGetsItsSizeOnFirstFrame() {
        controller.playVideo(video)
        fake.update { fVideoSize = VideoSize(1080, 1920) }
        controller.playVideo(libraryItem(8, "youtube.com", kind = MediaKind.Video, title = "Also vertical"))
        idle()

        // Same size as before: no size change event, but the first frame re-reads it.
        fake.update { firstFrame = true }

        assertEquals(1080, controller.video.value.width)
        assertEquals(1920, controller.video.value.height)
    }

    @Test
    fun playbackStateUpdatesBufferingAndEnded() {
        controller.playVideo(video)
        fake.update { fState = Player.STATE_BUFFERING }
        assertTrue(controller.video.value.isBuffering)
        assertFalse(controller.video.value.ended)

        fake.update { fState = Player.STATE_ENDED }
        assertFalse(controller.video.value.isBuffering)
        assertTrue(controller.video.value.ended)
    }

    @Test
    fun cuesForwarded() {
        controller.playVideo(video)
        val cue = Cue.Builder().setText("hello").build()
        fake.update { cues = CueGroup(listOf(cue), 0) }

        assertEquals(listOf("hello"), controller.cues.value.map { it.text.toString() })
    }

    @Test
    fun pausePausesPlayer() {
        controller.playVideo(video)
        idle()
        assertTrue(fake.fPlayWhenReady)

        controller.pause()
        idle()
        assertFalse(fake.fPlayWhenReady)
    }

    @Test
    fun decoderErrorSetsPlaybackErrorAndNextPlayClearsIt() {
        controller.playVideo(video)
        idle()
        val vp9 = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_VP9).setWidth(3840).setHeight(2160).build()
        fake.update {
            tracks = Tracks(listOf(Tracks.Group(TrackGroup(vp9), false, intArrayOf(C.FORMAT_EXCEEDS_CAPABILITIES), booleanArrayOf(true))))
        }
        fake.update {
            error = androidx.media3.common.PlaybackException(
                "boom", null, androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            )
            fState = Player.STATE_IDLE
        }
        assertEquals(PlaybackIssue(PlaybackIssue.Kind.UnsupportedFormat, "4K VP9"), controller.video.value.playbackError)

        fake.update { error = null }
        controller.playVideo(video)
        idle()
        assertNull(controller.video.value.playbackError)
    }

    @Test
    fun otherErrorsLeavePlaybackErrorNull() {
        controller.playVideo(video)
        idle()
        fake.update {
            error = androidx.media3.common.PlaybackException(
                "io", null, androidx.media3.common.PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            )
            fState = Player.STATE_IDLE
        }
        assertNull(controller.video.value.playbackError)
    }


    @Test
    fun aHoldReleasedBeforeTheConnectionArrivesLeavesTheSpeedAlone() {
        var deliver: ((PlayerConnection?) -> Unit)? = null
        val late = PlayerController(FakeLibraryDao(), { deliver = it }, scope)
        late.startSpeedBoost()
        late.endSpeedBoost()
        deliver!!(FakeConnection(fake))
        idle()
        assertEquals(1f, fake.params.speed)
    }

    @Test
    fun aFailedConnectionDoesNotBlockLaterHolds() {
        var connects = 0
        val flaky = PlayerController(FakeLibraryDao(), { onResult ->
            connects++
            onResult(if (connects == 1) null else FakeConnection(fake))
        }, scope)
        flaky.startSpeedBoost() // dropped: the service couldn't be reached
        flaky.startSpeedBoost() // the gesture never released: the next hold must still apply
        idle()
        assertEquals(2f, fake.params.speed)
        flaky.endSpeedBoost()
        idle()
        assertEquals(1f, fake.params.speed)
    }
}
