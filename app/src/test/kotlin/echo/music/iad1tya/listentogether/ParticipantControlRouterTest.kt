package echo.music.iad1tya.listentogether

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParticipantControlRouterTest {
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  @Test
  fun hiddenControlEnvelopeRoundTripsAsRawJsonEvenInProtobufMode() {
    val payload =
      PlaybackActionPayload(
        action = PlaybackActions.CHANGE_TRACK,
        trackId = "vid_123",
        position = 0L,
        trackInfo =
          TrackInfo(
            id = "vid_123",
            title = "Test Song",
            artist = "Test Artist",
            duration = 210_000L,
          ),
        serverTime = 1_700_000_000_000L,
      )

    val rawEnvelope = ParticipantControlRouter.encodeHiddenControlEnvelope(payload, json)
    val bytes = rawEnvelope.toByteArray()

    // Must be detected as JSON (starts with '{') even if client codec upgraded to PROTOBUF.
    assertEquals(MessageFormat.JSON, MessageCodec.detectMessageFormat(bytes))

    val codec = MessageCodec(format = MessageFormat.PROTOBUF, compressionEnabled = true)
    val (msgType, payloadBytes) = codec.decode(bytes)
    assertEquals(MessageTypes.CHAT, msgType)

    val chatMsg = json.decodeFromString(ChatPayload.serializer(), payloadBytes.decodeToString())
    assertTrue(ParticipantControlRouter.isReservedControlMessage(chatMsg.message))

    val decoded = ParticipantControlRouter.decodeHiddenControl(chatMsg.message, json)
    assertNotNull(decoded)
    assertEquals(PlaybackActions.CHANGE_TRACK, decoded!!.action)
    assertEquals("vid_123", decoded.trackInfo?.id)
    assertEquals("Test Song", decoded.trackInfo?.title)
  }

  @Test
  fun reservedControlMessagesAreDetectedAndMalformedPayloadsDropped() {
    assertTrue(ParticipantControlRouter.isReservedControlMessage("__DANDE_CTRL__:{\"action\":\"play\"}"))
    assertTrue(ParticipantControlRouter.isReservedControlMessage("   __DANDE_CTRL__:not-json"))
    assertFalse(ParticipantControlRouter.isReservedControlMessage("Hello everyone!"))

    // Malformed payload still detected as reserved (never emitted as chat) and decodes to null.
    assertNull(ParticipantControlRouter.decodeHiddenControl("   __DANDE_CTRL__:{broken", json))
  }

  @Test
  fun messageCodecFallsBackToUncompressedJsonForChatInProtobufMode() {
    val codec = MessageCodec(format = MessageFormat.PROTOBUF, compressionEnabled = true)
    val longMessage = "Hello room! ".repeat(20)
    val encoded = codec.encode(MessageTypes.CHAT, ChatPayload(longMessage))

    assertEquals(MessageFormat.JSON, MessageCodec.detectMessageFormat(encoded))
    val (msgType, payloadBytes) = codec.decode(encoded)
    assertEquals(MessageTypes.CHAT, msgType)
    val decoded = json.decodeFromString(ChatPayload.serializer(), payloadBytes.decodeToString())
    assertEquals(longMessage, decoded.message)
  }

  @Test
  fun hostAcceptsOnlyConnectedRoomParticipantsWhenControlEnabled() {
    val users =
      listOf(
        UserInfo(userId = "host-1", username = "Host", isHost = true, isConnected = true),
        UserInfo(userId = " guest-2 ", username = "Guest", isHost = false, isConnected = true),
        UserInfo(userId = "guest-3", username = "Away", isHost = false, isConnected = false),
      )

    assertTrue(
      ParticipantControlRouter.canHostAcceptGuestControl(
        isHost = true,
        allowParticipantControl = true,
        senderUserId = "guest-2",
        roomUsers = users,
      ),
    )
    assertFalse(
      ParticipantControlRouter.canHostAcceptGuestControl(
        isHost = true,
        allowParticipantControl = false,
        senderUserId = "guest-2",
        roomUsers = users,
      ),
    )
    assertFalse(
      ParticipantControlRouter.canHostAcceptGuestControl(
        isHost = false,
        allowParticipantControl = true,
        senderUserId = "guest-2",
        roomUsers = users,
      ),
    )
    assertFalse(
      ParticipantControlRouter.canHostAcceptGuestControl(
        isHost = true,
        allowParticipantControl = true,
        senderUserId = "guest-3",
        roomUsers = users,
      ),
    )
    assertFalse(
      ParticipantControlRouter.canHostAcceptGuestControl(
        isHost = true,
        allowParticipantControl = true,
        senderUserId = "stranger-9",
        roomUsers = users,
      ),
    )
  }

  @Test
  fun previousButtonPreservesRestartVsSkipBehavior() {
    assertEquals(
      PlaybackActions.SEEK to 0L,
      ParticipantControlRouter.resolvePreviousCommand(currentPositionMs = 4_500L, hasPreviousMediaItem = true),
    )
    assertEquals(
      PlaybackActions.SKIP_PREV to null,
      ParticipantControlRouter.resolvePreviousCommand(currentPositionMs = 2_000L, hasPreviousMediaItem = true),
    )
    assertEquals(
      PlaybackActions.SEEK to 0L,
      ParticipantControlRouter.resolvePreviousCommand(currentPositionMs = 1_000L, hasPreviousMediaItem = false),
    )
  }

  @Test
  fun deduplicatorPreventsDualChannelDuplicateAndHostEchoLoops() {
    var now = 10_000L
    val dedup = HostCommandDeduplicator(windowMs = 1_500L, clockMs = { now })

    // Hidden CHAT command arrives first -> accepted.
    assertTrue(
      dedup.tryAcquireGuestExecution(
        action = PlaybackActions.SKIP_NEXT,
        trackId = null,
        position = null,
        isFromPlaybackSyncFallback = false,
      ),
    )
    // PLAYBACK_ACTION mirror arrives 80ms later -> suppressed.
    now += 80L
    assertFalse(
      dedup.tryAcquireGuestExecution(
        action = PlaybackActions.SKIP_NEXT,
        trackId = null,
        position = null,
        isFromPlaybackSyncFallback = true,
      ),
    )

    // Host broadcasts PLAY at 12,200ms -> server echo at 12,500ms suppressed.
    dedup.recordHostBroadcast(PlaybackActions.PLAY, "track_a", 12_200L)
    now += 50L
    assertFalse(
      dedup.tryAcquireGuestExecution(
        action = PlaybackActions.PLAY,
        trackId = "track_a",
        position = 12_500L,
        isFromPlaybackSyncFallback = true,
      ),
    )

    // After dedup window expires, a new SKIP_NEXT is accepted.
    now += 2_000L
    assertTrue(
      dedup.tryAcquireGuestExecution(
        action = PlaybackActions.SKIP_NEXT,
        trackId = null,
        position = null,
        isFromPlaybackSyncFallback = false,
      ),
    )
  }
}
