package echo.music.iad1tya.social

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TrackNoteModelsTest {

  private class FakePlaybackBridge(initialTrackId: String? = null) : TrackPlaybackBridge {
    override var currentTrackId: String? = initialTrackId
    override val stateFlow = MutableStateFlow(PlaybackReadyState(initialTrackId, isReady = false))
    val playedIds = mutableListOf<String>()
    val seeks = mutableListOf<Long>()
    var playCalls = 0

    override fun playTrackById(videoId: String) {
      playedIds += videoId
      currentTrackId = videoId
      stateFlow.value = PlaybackReadyState(videoId, isReady = false)
    }

    override fun seekTo(positionMs: Long) {
      seeks += positionMs
    }

    override fun play() {
      playCalls++
    }
  }

  @Test
  fun formatPlaybackTimestamp_handlesEdgeCases() {
    assertNull(formatPlaybackTimestamp(null))
    assertNull(formatPlaybackTimestamp(-1L))
    assertEquals("00:00", formatPlaybackTimestamp(0L))
    assertEquals("01:05", formatPlaybackTimestamp(65_000L))
    assertEquals("1:01:01", formatPlaybackTimestamp(3_661_000L))
  }

  @Test
  fun encodeDecodeTrackNote_roundTripsAndHandlesOptionalFields() {
    val track =
      SocialTrack(
        title = "Naatu Naatu",
        artist = "Rahul Sipligunj",
        thumbnailUrl = "https://img/thumb.jpg",
        videoId = "vid123",
      )

    val full = encodeTrackNoteContent(track, "  Watch this drop!  ", 83_000L)
    val decodedFull = decodeTrackNoteContent(full)
    assertEquals("Naatu Naatu", decodedFull?.title)
    assertEquals("Watch this drop!", decodedFull?.note)
    assertEquals(83_000L, decodedFull?.positionMs)

    // Note only (no timestamp)
    val noteOnly = decodeTrackNoteContent(encodeTrackNoteContent(track, "Classic", null))
    assertEquals("Classic", noteOnly?.note)
    assertNull(noteOnly?.positionMs)

    // Timestamp only (blank note)
    val tsOnly = decodeTrackNoteContent(encodeTrackNoteContent(track, "   ", 45_000L))
    assertNull(tsOnly?.note)
    assertEquals(45_000L, tsOnly?.positionMs)

    // Overlong note capped at 140 chars
    val longNote = encodeTrackNoteContent(track, "x".repeat(200), null)
    assertEquals(MAX_SONG_NOTE_LENGTH, decodeTrackNoteContent(longNote)?.note?.length)

    // Legacy plain text and track share prefixes return null cleanly
    assertNull(decodeTrackNoteContent("hello friend"))
    assertNull(decodeTrackNoteContent("""__DANDE_TRACK__:{"title":"Song","artist":"A","video_id":"v1"}"""))
  }

  @Test
  fun chatMessage_preservesBackwardCompatibilityWithLegacyTypes() {
    val legacyText = ChatMessage(messageId = "1", senderId = "u1", type = ChatMessage.TYPE_TEXT, text = "hi")
    val legacyTrack =
      ChatMessage(
        messageId = "2",
        senderId = "u1",
        type = ChatMessage.TYPE_TRACK_SHARE,
        trackData = SocialTrack(title = "Song", videoId = "abc"),
      )
    assertNull(legacyText.positionMs)
    assertNull(legacyTrack.positionMs)
    assertEquals("track_note", ChatMessage.TYPE_TRACK_NOTE)
  }

  @Test
  fun coordinator_seeksImmediatelyWhenTrackAlreadyLoaded() = runTest {
    val bridge = FakePlaybackBridge(initialTrackId = "v1")
    val coordinator = TrackNotePlaybackCoordinator(backgroundScope, bridge)

    coordinator.playAndSeek("v1", 42_000L)

    assertTrue(bridge.playedIds.isEmpty())
    assertEquals(listOf(42_000L), bridge.seeks)
    assertEquals(1, bridge.playCalls)
    assertFalse(coordinator.hasPendingSeek)
  }

  @Test
  fun coordinator_waitsForReadyAndCancelsStaleSeekOnRapidRetap() = runTest {
    val bridge = FakePlaybackBridge(initialTrackId = "old")
    val coordinator = TrackNotePlaybackCoordinator(backgroundScope, bridge, timeoutMs = 5_000L)

    coordinator.playAndSeek("trackA", 30_000L)
    assertTrue(coordinator.hasPendingSeek)
    // Rapid second tap cancels trackA seek before it becomes ready
    coordinator.playAndSeek("trackB", 90_000L)
    bridge.stateFlow.value = PlaybackReadyState("trackA", isReady = true)
    runCurrent()
    assertTrue(bridge.seeks.isEmpty())

    bridge.stateFlow.value = PlaybackReadyState("trackB", isReady = true)
    runCurrent()
    assertEquals(listOf(90_000L), bridge.seeks)
    assertEquals(1, bridge.playCalls)
  }

  @Test
  fun coordinator_timesOutAndCancelsCleanly() = runTest {
    val bridge = FakePlaybackBridge(initialTrackId = null)
    val coordinator = TrackNotePlaybackCoordinator(backgroundScope, bridge, timeoutMs = 1_000L)

    coordinator.playAndSeek("slowTrack", 15_000L)
    assertTrue(coordinator.hasPendingSeek)
    advanceTimeBy(1_200L)
    runCurrent()
    assertTrue(bridge.seeks.isEmpty())
    assertFalse(coordinator.hasPendingSeek)

    coordinator.playAndSeek("cancelMe", 10_000L)
    coordinator.cancel()
    assertFalse(coordinator.hasPendingSeek)
  }
}
