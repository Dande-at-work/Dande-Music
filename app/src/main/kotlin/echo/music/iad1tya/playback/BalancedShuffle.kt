package echo.music.iad1tya.playback

import kotlin.random.Random

/**
 * Pure Kotlin artist-balanced shuffle algorithm.
 *
 * Distributes tracks across artists using a greedy largest-remaining-bucket-first
 * scheduler that avoids consecutive tracks from the same primary artist whenever
 * mathematically possible, while softly deprioritizing recently played tracks
 * within each artist bucket.
 */
object BalancedShuffle {
  private val MULTI_ARTIST_SPLIT = Regex("""(?i)\s*(?:,|&|\bfeat\.?\b|\bft\.?\b|\bwith\b|\bx\b)\s*""")

  /**
   * Normalizes an artist display string to a stable primary-artist bucket key.
   * Blank values get a unique per-index key so unknown tracks don't cluster together.
   */
  fun normalizeArtistKey(rawArtist: String?, fallbackIndex: Int): String {
    val trimmed = rawArtist?.trim().orEmpty()
    if (trimmed.isEmpty()) return "__unknown_$fallbackIndex"
    val primary = trimmed.split(MULTI_ARTIST_SPLIT).firstOrNull()?.trim().orEmpty()
    val key = primary.ifEmpty { trimmed }.lowercase()
    return if (key.isEmpty()) "__unknown_$fallbackIndex" else key
  }

  /**
   * Returns an exact permutation of [candidates] that avoids consecutive tracks
   * sharing the same primary artist whenever possible.
   */
  fun balanceIndices(
    candidates: List<Int>,
    artistByIndex: (Int) -> String?,
    anchorArtist: String? = null,
    recentlyPlayedIds: Set<String> = emptySet(),
    idByIndex: ((Int) -> String?)? = null,
    random: Random = Random.Default,
  ): List<Int> {
    if (candidates.size <= 1) return candidates.toList()

    // Bucket candidates by normalized primary artist; keep unplayed/older tracks ahead
    // of recently played tracks inside each bucket while randomizing ties.
    val buckets = linkedMapOf<String, ArrayDeque<Int>>()
    val grouped = candidates.groupBy { idx -> normalizeArtistKey(artistByIndex(idx), idx) }
    for ((key, items) in grouped) {
      val ordered =
        if (recentlyPlayedIds.isEmpty() || idByIndex == null) {
          items.shuffled(random)
        } else {
          val fresh = items.filter { idx -> idByIndex(idx) !in recentlyPlayedIds }.shuffled(random)
          val recent = items.filter { idx -> idByIndex(idx) in recentlyPlayedIds }.shuffled(random)
          fresh + recent
        }
      buckets[key] = ArrayDeque(ordered)
    }

    val result = ArrayList<Int>(candidates.size)
    var lastArtistKey: String? =
      anchorArtist?.takeIf { it.isNotBlank() }?.let { normalizeArtistKey(it, -1) }

    while (result.size < candidates.size) {
      val nonEmpty = buckets.entries.filter { it.value.isNotEmpty() }
      val eligible =
        nonEmpty.filter { it.key != lastArtistKey }.ifEmpty { nonEmpty }

      // Prefer the largest remaining artist bucket so high-frequency artists spread evenly,
      // with slight preference for non-recent front items and random tie-breaking.
      val maxSize = eligible.maxOf { it.value.size }
      val topBuckets = eligible.filter { it.value.size == maxSize }
      val chosen =
        if (recentlyPlayedIds.isNotEmpty() && idByIndex != null && topBuckets.size > 1) {
          val freshTop = topBuckets.filter { idByIndex(it.value.first()) !in recentlyPlayedIds }
          (freshTop.ifEmpty { topBuckets }).random(random)
        } else {
          topBuckets.random(random)
        }

      val nextIndex = chosen.value.removeFirst()
      result.add(nextIndex)
      lastArtistKey = chosen.key
    }

    return result
  }

  /**
   * Builds the full Media3 shuffle order array keeping [currentIndex] at slot 0.
   *
   * When [shufflePlaylistFirst] is true and [originalQueueSize] separates the base
   * playlist from manually queued/added tracks, each partition is shuffled independently
   * so manually queued tracks stay in their preserved segment while avoiding artist
   * repeats across the boundary.
   */
  fun buildShuffleOrderArray(
    currentIndex: Int,
    totalCount: Int,
    shufflePlaylistFirst: Boolean,
    originalQueueSize: Int,
    balanced: Boolean,
    artistByIndex: (Int) -> String?,
    recentlyPlayedIds: Set<String> = emptySet(),
    idByIndex: ((Int) -> String?)? = null,
    random: Random = Random.Default,
  ): IntArray {
    if (totalCount <= 0) return IntArray(0)
    val safeCurrent = currentIndex.coerceIn(0, totalCount - 1)

    if (!balanced) {
      if (shufflePlaylistFirst && originalQueueSize in 1 until totalCount) {
        val originalIndices = (0 until originalQueueSize).filter { it != safeCurrent }.shuffled(random)
        val addedIndices = (originalQueueSize until totalCount).filter { it != safeCurrent }.shuffled(random)
        return IntArray(totalCount).apply {
          var pos = 0
          this[pos++] = safeCurrent
          originalIndices.forEach { this[pos++] = it }
          addedIndices.forEach { this[pos++] = it }
        }
      }
      val all = IntArray(totalCount) { it }
      all.shuffle(random)
      val curPos = all.indexOf(safeCurrent)
      if (curPos != -1) {
        val tmp = all[0]
        all[0] = all[curPos]
        all[curPos] = tmp
      }
      return all
    }

    val anchorArtist = artistByIndex(safeCurrent)
    if (shufflePlaylistFirst && originalQueueSize in 1 until totalCount) {
      val firstCandidates = (0 until originalQueueSize).filter { it != safeCurrent }
      val addedCandidates = (originalQueueSize until totalCount).filter { it != safeCurrent }

      val balancedFirst =
        balanceIndices(
          candidates = firstCandidates,
          artistByIndex = artistByIndex,
          anchorArtist = anchorArtist,
          recentlyPlayedIds = recentlyPlayedIds,
          idByIndex = idByIndex,
          random = random,
        )
      val seamArtist = balancedFirst.lastOrNull()?.let(artistByIndex) ?: anchorArtist
      val balancedAdded =
        balanceIndices(
          candidates = addedCandidates,
          artistByIndex = artistByIndex,
          anchorArtist = seamArtist,
          recentlyPlayedIds = recentlyPlayedIds,
          idByIndex = idByIndex,
          random = random,
        )
      return IntArray(totalCount).apply {
        var pos = 0
        this[pos++] = safeCurrent
        balancedFirst.forEach { this[pos++] = it }
        balancedAdded.forEach { this[pos++] = it }
      }
    }

    val remaining = (0 until totalCount).filter { it != safeCurrent }
    val balancedRest =
      balanceIndices(
        candidates = remaining,
        artistByIndex = artistByIndex,
        anchorArtist = anchorArtist,
        recentlyPlayedIds = recentlyPlayedIds,
        idByIndex = idByIndex,
        random = random,
      )
    return IntArray(totalCount).apply {
      this[0] = safeCurrent
      balancedRest.forEachIndexed { i, value -> this[i + 1] = value }
    }
  }
}
