package echo.music.iad1tya.social

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val MAX_SONG_NOTE_LENGTH = 140
const val PREFIX_TRACK_NOTE = "__DANDE_NOTE__:"
private const val SEEK_READY_TIMEOUT_MS = 15_000L

@Serializable
data class TrackNotePayload(
  val title: String,
  val artist: String = "",
  @SerialName("thumbnail_url") val thumbnailUrl: String = "",
  @SerialName("video_id") val videoId: String = "",
  val note: String? = null,
  @SerialName("position_ms") val positionMs: Long? = null,
)

private val noteJson = Json {
  ignoreUnknownKeys = true
  encodeDefaults = true
  explicitNulls = false
}

/** Normalizes optional playback position; returns null for null or negative values. */
fun clampPositionMs(positionMs: Long?): Long? =
  positionMs?.takeIf { it >= 0L }

/** Validates/trims optional Song Note text up to [MAX_SONG_NOTE_LENGTH] chars. */
fun normalizeSongNote(raw: String?): String? =
  raw?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_SONG_NOTE_LENGTH)

/** Formats millisecond playback position as `mm:ss`, or `h:mm:ss` when >= 1 hour. */
fun formatPlaybackTimestamp(positionMs: Long?): String? {
  val safeMs = clampPositionMs(positionMs) ?: return null
  val totalSec = safeMs / 1000L
  val hours = totalSec / 3600L
  val mins = (totalSec % 3600L) / 60L
  val secs = totalSec % 60L
  return if (hours > 0L) {
    "%d:%02d:%02d".format(hours, mins, secs)
  } else {
    "%02d:%02d".format(mins, secs)
  }
}

fun encodeTrackNoteContent(
  track: SocialTrack,
  note: String?,
  positionMs: Long?,
): String {
  val payload =
    TrackNotePayload(
      title = track.title,
      artist = track.artist,
      thumbnailUrl = track.thumbnailUrl,
      videoId = track.videoId,
      note = normalizeSongNote(note),
      positionMs = clampPositionMs(positionMs),
    )
  return PREFIX_TRACK_NOTE + noteJson.encodeToString(TrackNotePayload.serializer(), payload)
}

fun decodeTrackNoteContent(rawContent: String): TrackNotePayload? {
  if (!rawContent.startsWith(PREFIX_TRACK_NOTE)) return null
  val body = rawContent.removePrefix(PREFIX_TRACK_NOTE)
  return runCatching { noteJson.decodeFromString(TrackNotePayload.serializer(), body) }.getOrNull()
}

/**
 * Abstraction over `PlayerConnection` so Song Note tap-to-play + seek logic is isolated
 * and deterministically unit-testable without Android/ExoPlayer runtime dependencies.
 */
interface TrackPlaybackBridge {
  val currentTrackId: String?
  val stateFlow: Flow<PlaybackReadyState>

  fun playTrackById(videoId: String)
  fun seekTo(positionMs: Long)
  fun play()
}

data class PlaybackReadyState(
  val trackId: String?,
  val isReady: Boolean,
)

/**
 * Lifecycle-safe coordinator for playing a shared track / Song Note and seeking accurately
 * to `positionMs` once the matching media item is ready.
 *
 * - If the target track is already loaded, seeks and plays immediately.
 * - If a new track must load, triggers playback and waits (up to 15s) for matching `trackId` + `isReady`.
 * - Rapid subsequent taps cancel the previous pending job so stale seeks never fire on later tracks.
 * - Call [cancel] from `DisposableEffect.onDispose` on screen exit.
 */
class TrackNotePlaybackCoordinator(
  private val scope: CoroutineScope,
  private val bridge: TrackPlaybackBridge,
  private val timeoutMs: Long = SEEK_READY_TIMEOUT_MS,
) {
  private var pendingJob: Job? = null

  val hasPendingSeek: Boolean
    get() = pendingJob?.isActive == true

  fun playAndSeek(videoId: String, positionMs: Long?) {
    if (videoId.isBlank()) return
    cancel()
    val targetPos = clampPositionMs(positionMs)

    if (bridge.currentTrackId == videoId) {
      if (targetPos != null) bridge.seekTo(targetPos)
      bridge.play()
      return
    }

    bridge.playTrackById(videoId)
    if (targetPos == null) return

    pendingJob =
      scope.launch {
        val ready =
          withTimeoutOrNull(timeoutMs) {
            bridge.stateFlow.firstOrNull { state ->
              state.trackId == videoId && state.isReady
            }
          }
        if (ready != null) {
          bridge.seekTo(targetPos)
          bridge.play()
        }
      }
  }

  fun cancel() {
    pendingJob?.cancel()
    pendingJob = null
  }
}
