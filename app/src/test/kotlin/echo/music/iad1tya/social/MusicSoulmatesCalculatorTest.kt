package echo.music.iad1tya.social

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicSoulmatesCalculatorTest {

  @Test
  fun computesFullWeightedJaccardWhenBothUsersHaveGenres() {
    val mine =
      MusicTasteSnapshot(
        userId = "u1",
        optedIn = true,
        artistWeights = mapOf("anirudh" to 10.0, "weeknd" to 10.0),
        genreWeights = mapOf("tollywood" to 5.0, "pop" to 5.0),
        trackWeights = mapOf("t1" to 4.0, "t2" to 4.0),
        topTracks = listOf(TopTrackSummary("t1", "Song 1"), TopTrackSummary("t2", "Song 2")),
      )
    val friend =
      MusicTasteSnapshot(
        userId = "u2",
        optedIn = true,
        artistWeights = mapOf("anirudh" to 10.0, "weeknd" to 10.0),
        genreWeights = mapOf("tollywood" to 5.0, "pop" to 5.0),
        trackWeights = mapOf("t1" to 4.0, "t2" to 4.0),
        topTracks = listOf(TopTrackSummary("t1", "Song 1"), TopTrackSummary("t3", "Song 3")),
      )

    val result = MusicSoulmatesCalculator.compute(mine, friend)
    assertEquals(100, result.score)
    assertFalse(result.usedSparseGenreFallback)
    assertEquals(1.0, result.genreOverlap ?: 0.0, 0.0001)
    assertEquals(listOf("t1"), result.sharedTracks.map { it.id })
  }

  @Test
  fun appliesSparseGenreFallbackRenormalizationWhenEitherUserLacksGenres() {
    val mine =
      MusicTasteSnapshot(
        userId = "u1",
        optedIn = true,
        artistWeights = mapOf("ar_rahman" to 10.0, "taylor" to 10.0),
        genreWeights = emptyMap(), // Sparse genres
        trackWeights = mapOf("t1" to 5.0, "t2" to 5.0),
      )
    val friend =
      MusicTasteSnapshot(
        userId = "u2",
        optedIn = true,
        artistWeights = mapOf("ar_rahman" to 10.0),
        genreWeights = mapOf("pop" to 10.0),
        trackWeights = mapOf("t1" to 5.0),
      )

    // artistOverlap = 10/20 = 0.5, trackOverlap = 5/10 = 0.5
    // score = round(100 * (0.714 * 0.5 + 0.286 * 0.5)) = 50
    val result = MusicSoulmatesCalculator.compute(mine, friend)
    assertTrue(result.usedSparseGenreFallback)
    assertNull(result.genreOverlap)
    assertEquals(50, result.score)
  }

  @Test
  fun sanitizerEnforcesServerCapsAndFiltersInvalidWeightsAndTracks() {
    val raw =
      MusicTasteSnapshot(
        userId = "u1",
        optedIn = true,
        artistWeights = (1..70).associate { "a$it" to it.toDouble() } + mapOf("bad_nan" to Double.NaN, "bad_neg" to -5.0, "bad_inf" to Double.POSITIVE_INFINITY),
        genreWeights = (1..50).associate { "g$it" to it.toDouble() },
        trackWeights = (1..60).associate { "t$it" to 2_000_000.0 },
        topTracks =
          listOf(
            TopTrackSummary(id = " ", title = "Blank ID"),
            TopTrackSummary(id = "x".repeat(65), title = "Too long ID"),
            TopTrackSummary(id = "ok1", title = "   "),
          ) + (1..40).map { TopTrackSummary(id = "id$it", title = "Title $it") },
      )

    val clean = raw.sanitized()
    assertEquals(50, clean.artistWeights.size)
    assertFalse(clean.artistWeights.containsKey("bad_nan"))
    assertFalse(clean.artistWeights.containsKey("bad_neg"))
    assertFalse(clean.artistWeights.containsKey("bad_inf"))
    assertEquals(40, clean.genreWeights.size)
    assertEquals(50, clean.trackWeights.size)
    assertTrue(clean.trackWeights.values.all { it <= MusicTasteSnapshot.MAX_WEIGHT_VALUE })
    assertEquals(30, clean.topTracks.size)
    assertTrue(clean.topTracks.none { it.id.isBlank() || it.title.isBlank() || it.id.length > 64 })
  }
}
