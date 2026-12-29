package echo.music.iad1tya.listentogether

import kotlin.math.max
import kotlinx.serialization.json.Json

/**
 * Modular helper encapsulating authoritative host-control validation, hidden JSON CHAT control
 * envelope encode/decode (Protobuf-safe fallback), reserved message filtering, and duplicate /
 * echo suppression for Listen Together.
 */
object ParticipantControlRouter {
  const val HIDDEN_GUEST_CTRL_PREFIX = "__DANDE_CTRL__:"
  const val DEFAULT_DEDUP_WINDOW_MS = 1_500L
  const val POSITION_DEDUP_BUCKET_MS = 1_000L
  const val PREVIOUS_RESTART_THRESHOLD_MS = 3_000L

  fun isReservedControlMessage(message: String?): Boolean =
    message?.trimStart()?.startsWith(HIDDEN_GUEST_CTRL_PREFIX) == true

  fun encodeHiddenControlEnvelope(
    payload: PlaybackActionPayload,
    json: Json = defaultJson,
  ): String {
    val controlText =
      HIDDEN_GUEST_CTRL_PREFIX +
        json.encodeToString(PlaybackActionPayload.serializer(), payload)
    val chatElement =
      json.encodeToJsonElement(ChatPayload.serializer(), ChatPayload(controlText))
    return json.encodeToString(Message.serializer(), Message(MessageTypes.CHAT, chatElement))
  }

  fun decodeHiddenControl(
    message: String,
    json: Json = defaultJson,
  ): PlaybackActionPayload? {
    val trimmed = message.trimStart()
    if (!trimmed.startsWith(HIDDEN_GUEST_CTRL_PREFIX)) return null
    val rawJson = trimmed.removePrefix(HIDDEN_GUEST_CTRL_PREFIX)
    return runCatching {
      json.decodeFromString(PlaybackActionPayload.serializer(), rawJson)
    }.getOrNull()
  }

  fun canHostAcceptGuestControl(
    isHost: Boolean,
    allowParticipantControl: Boolean,
    senderUserId: String,
    roomUsers: List<UserInfo>,
  ): Boolean {
    if (!isHost || !allowParticipantControl) return false
    val cleanSender = senderUserId.trim()
    if (cleanSender.isEmpty()) return false
    return roomUsers.any { user ->
      user.isConnected && user.userId.trim() == cleanSender
    }
  }

  /**
   * Preserves standard Previous button semantics:
   * restart current song (`SEEK` to `0L`) when past 3s or no previous item exists;
   * otherwise skip to previous track (`SKIP_PREV`).
   */
  fun resolvePreviousCommand(
    currentPositionMs: Long,
    hasPreviousMediaItem: Boolean,
  ): Pair<String, Long?> =
    if (currentPositionMs > PREVIOUS_RESTART_THRESHOLD_MS || !hasPreviousMediaItem) {
      PlaybackActions.SEEK to 0L
    } else {
      PlaybackActions.SKIP_PREV to null
    }

  private val defaultJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }
}

/**
 * Time-windowed deduplicator that prevents:
 * 1. Double execution when a guest command arrives via BOTH hidden JSON `CHAT` and `PLAYBACK_ACTION`.
 * 2. Echo loops when the server reflects the host's own authoritative broadcast back as `SYNC_PLAYBACK`.
 */
class HostCommandDeduplicator(
  private val windowMs: Long = ParticipantControlRouter.DEFAULT_DEDUP_WINDOW_MS,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
  private val lock = Any()
  private val recentExecuted = LinkedHashMap<String, Long>()
  private val recentHostBroadcasts = LinkedHashMap<String, Long>()

  fun fingerprint(
    action: String,
    trackId: String?,
    position: Long?,
  ): String {
    val cleanTrack = trackId?.trim().orEmpty()
    val posBucket =
      when (action) {
        PlaybackActions.PLAY,
        PlaybackActions.PAUSE,
        PlaybackActions.SEEK,
        -> ((position ?: 0L).coerceAtLeast(0L) / ParticipantControlRouter.POSITION_DEDUP_BUCKET_MS).toString()
        else -> ""
      }
    return "$action|$cleanTrack|$posBucket"
  }

  /**
   * Records a host-originated authoritative broadcast so any server echo is suppressed.
   */
  fun recordHostBroadcast(
    action: String,
    trackId: String? = null,
    position: Long? = null,
  ) = synchronized(lock) {
    val now = clockMs()
    pruneLocked(recentHostBroadcasts, now)
    recentHostBroadcasts[fingerprint(action, trackId, position)] = now
  }

  /**
   * Attempts to claim execution of an incoming guest command.
   * Returns `true` if this command should execute, or `false` if it is a duplicate within [windowMs].
   */
  fun tryAcquireGuestExecution(
    action: String,
    trackId: String? = null,
    position: Long? = null,
    isFromPlaybackSyncFallback: Boolean = false,
  ): Boolean = synchronized(lock) {
    val now = clockMs()
    pruneLocked(recentExecuted, now)
    pruneLocked(recentHostBroadcasts, now)

    val key = fingerprint(action, trackId, position)
    if (isFromPlaybackSyncFallback) {
      val hostSentAt = recentHostBroadcasts[key]
      if (hostSentAt != null && max(0L, now - hostSentAt) <= windowMs) {
        return false
      }
      // Also match action-only echoes for track transitions/skips where position may differ slightly
      val actionEcho =
        recentHostBroadcasts.entries.any { (k, ts) ->
          k.startsWith("$action|") && max(0L, now - ts) <= windowMs &&
            (action == PlaybackActions.SKIP_NEXT || action == PlaybackActions.SKIP_PREV)
        }
      if (actionEcho) return false
    }

    val prev = recentExecuted[key]
    if (prev != null && max(0L, now - prev) <= windowMs) {
      return false
    }
    recentExecuted[key] = now
    true
  }

  fun clear() = synchronized(lock) {
    recentExecuted.clear()
    recentHostBroadcasts.clear()
  }

  private fun pruneLocked(map: LinkedHashMap<String, Long>, now: Long) {
    val it = map.entries.iterator()
    while (it.hasNext()) {
      val entry = it.next()
      if (max(0L, now - entry.value) > windowMs) {
        it.remove()
      }
    }
  }
}
