package echo.music.iad1tya.social

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SoulmatesResult(
  val score: Int,
  val artistOverlap: Double,
  val genreOverlap: Double?,
  val trackOverlap: Double,
  val usedSparseGenreFallback: Boolean,
  val sharedArtists: List<String>,
  val sharedTracks: List<TopTrackSummary>,
)

/**
 * Pure Kotlin Weighted Jaccard similarity calculator for Music Soulmates.
 *
 * Weights:
 * - Standard: `S = 100 * (0.50 * A + 0.30 * G + 0.20 * T)`
 * - Sparse-genre fallback (when either user has no genre weights):
 *   omit genre dimension and renormalize to `0.714 * A + 0.286 * T`.
 */
object MusicSoulmatesCalculator {
  const val WEIGHT_ARTIST = 0.50
  const val WEIGHT_GENRE = 0.30
  const val WEIGHT_TRACK = 0.20

  const val SPARSE_WEIGHT_ARTIST = 0.714
  const val SPARSE_WEIGHT_TRACK = 0.286

  fun compute(
    mine: MusicTasteSnapshot,
    friend: MusicTasteSnapshot,
  ): SoulmatesResult {
    val cleanMine = mine.sanitized()
    val cleanFriend = friend.sanitized()

    val artistOverlap = weightedJaccard(cleanMine.artistWeights, cleanFriend.artistWeights)
    val trackOverlap = weightedJaccard(cleanMine.trackWeights, cleanFriend.trackWeights)

    val hasGenres = cleanMine.genreWeights.isNotEmpty() && cleanFriend.genreWeights.isNotEmpty()
    val genreOverlap =
      if (hasGenres) weightedJaccard(cleanMine.genreWeights, cleanFriend.genreWeights) else null

    val rawScore =
      if (hasGenres && genreOverlap != null) {
        100.0 * (WEIGHT_ARTIST * artistOverlap + WEIGHT_GENRE * genreOverlap + WEIGHT_TRACK * trackOverlap)
      } else {
        100.0 * (SPARSE_WEIGHT_ARTIST * artistOverlap + SPARSE_WEIGHT_TRACK * trackOverlap)
      }

    val sharedArtists =
      cleanMine.artistWeights.keys
        .intersect(cleanFriend.artistWeights.keys)
        .sortedByDescending {
          min(cleanMine.artistWeights[it] ?: 0.0, cleanFriend.artistWeights[it] ?: 0.0)
        }
        .take(5)

    val friendTrackIds = cleanFriend.topTracks.map { it.id }.toSet()
    val sharedTracks = cleanMine.topTracks.filter { it.id in friendTrackIds }.take(5)

    return SoulmatesResult(
      score = rawScore.roundToInt().coerceIn(0, 100),
      artistOverlap = artistOverlap,
      genreOverlap = genreOverlap,
      trackOverlap = trackOverlap,
      usedSparseGenreFallback = !hasGenres,
      sharedArtists = sharedArtists,
      sharedTracks = sharedTracks,
    )
  }

  internal fun weightedJaccard(
    a: Map<String, Double>,
    b: Map<String, Double>,
  ): Double {
    if (a.isEmpty() || b.isEmpty()) return 0.0
    val keys = a.keys + b.keys
    var minSum = 0.0
    var maxSum = 0.0
    for (k in keys) {
      val va = (a[k] ?: 0.0).coerceAtLeast(0.0)
      val vb = (b[k] ?: 0.0).coerceAtLeast(0.0)
      minSum += min(va, vb)
      maxSum += max(va, vb)
    }
    if (maxSum <= 0.0) return 0.0
    return (minSum / maxSum).coerceIn(0.0, 1.0)
  }
}
