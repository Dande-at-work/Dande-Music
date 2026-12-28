package echo.music.iad1tya.social

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TopTrackSummary(
  val id: String,
  val title: String,
  val artist: String = "",
  val thumbnailUrl: String? = null,
)

@Serializable
data class MusicTasteSnapshot(
  @SerialName("user_id") val userId: String,
  @SerialName("opted_in") val optedIn: Boolean = false,
  @SerialName("window_days") val windowDays: Int = WINDOW_DAYS,
  @SerialName("total_plays") val totalPlays: Int = 0,
  @SerialName("artist_weights") val artistWeights: Map<String, Double> = emptyMap(),
  @SerialName("genre_weights") val genreWeights: Map<String, Double> = emptyMap(),
  @SerialName("track_weights") val trackWeights: Map<String, Double> = emptyMap(),
  @SerialName("top_tracks") val topTracks: List<TopTrackSummary> = emptyList(),
  @SerialName("updated_at") val updatedAt: String? = null,
) {
  /**
   * Produces a sanitized copy that matches all server-side SQL validation limits:
   * - `artist_weights <= 50`, `genre_weights <= 40`, `track_weights <= 50`, `top_tracks <= 30`
   * - Every weight is finite and in `0.0..1_000_000.0`
   * - Every `top_tracks` entry has non-blank `id` (`1..64` chars) and `title` (`1..200` chars)
   */
  fun sanitized(): MusicTasteSnapshot {
    fun cleanWeights(raw: Map<String, Double>, limit: Int): Map<String, Double> =
      raw.entries
        .filter { (k, v) -> k.isNotBlank() && v.isFinite() && v >= 0.0 }
        .sortedByDescending { it.value }
        .take(limit)
        .associate { (k, v) -> k.trim().lowercase() to v.coerceIn(0.0, MAX_WEIGHT_VALUE) }

    val cleanTracks =
      topTracks
        .mapNotNull { track ->
          val cleanId = track.id.trim()
          val cleanTitle = track.title.trim()
          if (cleanId.length !in 1..MAX_TRACK_ID_LENGTH || cleanTitle.length !in 1..MAX_TRACK_TITLE_LENGTH) {
            null
          } else {
            TopTrackSummary(
              id = cleanId,
              title = cleanTitle,
              artist = track.artist.trim().take(MAX_TRACK_TITLE_LENGTH),
              thumbnailUrl = track.thumbnailUrl?.trim()?.take(512)?.takeIf { it.isNotEmpty() },
            )
          }
        }
        .distinctBy { it.id }
        .take(MAX_TOP_TRACKS)

    return copy(
      windowDays = WINDOW_DAYS,
      totalPlays = totalPlays.coerceAtLeast(0),
      artistWeights = cleanWeights(artistWeights, MAX_ARTIST_WEIGHTS),
      genreWeights = cleanWeights(genreWeights, MAX_GENRE_WEIGHTS),
      trackWeights = cleanWeights(trackWeights, MAX_TRACK_WEIGHTS),
      topTracks = cleanTracks,
    )
  }

  companion object {
    const val WINDOW_DAYS = 30
    const val MAX_ARTIST_WEIGHTS = 50
    const val MAX_GENRE_WEIGHTS = 40
    const val MAX_TRACK_WEIGHTS = 50
    const val MAX_TOP_TRACKS = 30
    const val MAX_WEIGHT_VALUE = 1_000_000.0
    const val MAX_TRACK_ID_LENGTH = 64
    const val MAX_TRACK_TITLE_LENGTH = 200
  }
}
