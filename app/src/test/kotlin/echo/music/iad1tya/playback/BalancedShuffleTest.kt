package echo.music.iad1tya.playback

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BalancedShuffleTest {
  @Test
  fun avoidsConsecutiveSameArtistAndIsExactPermutation() {
    val artists = listOf("A", "A", "A", "B", "B", "B", "C", "C", "D")
    val order =
      BalancedShuffle.buildShuffleOrderArray(
        currentIndex = 0,
        totalCount = artists.size,
        shufflePlaylistFirst = false,
        originalQueueSize = 0,
        balanced = true,
        artistByIndex = { artists[it] },
        random = Random(42),
      )

    assertEquals(0, order[0])
    assertEquals(artists.indices.toSet(), order.toSet())
    for (i in 1 until order.size) {
      assertTrue(
        "Consecutive artist repeat at $i: ${order.map { artists[it] }}",
        artists[order[i]] != artists[order[i - 1]],
      )
    }
  }

  @Test
  fun preservesManualQueuePartitionAndAvoidsSeamRepeat() {
    val artists = listOf("A", "A", "B", "B", "C", "D", "C", "D")
    val order =
      BalancedShuffle.buildShuffleOrderArray(
        currentIndex = 0,
        totalCount = artists.size,
        shufflePlaylistFirst = true,
        originalQueueSize = 4,
        balanced = true,
        artistByIndex = { artists[it] },
        random = Random(7),
      )

    assertEquals(0, order[0])
    assertEquals(setOf(0, 1, 2, 3), order.slice(0..3).toSet())
    assertEquals(setOf(4, 5, 6, 7), order.slice(4..7).toSet())
    assertTrue(
      "Expected different artists across playlist/manual seam: ${order.map { artists[it] }}",
      artists[order[3]] != artists[order[4]],
    )
  }

  @Test
  fun multiArtistStringsGroupByPrimaryArtistAndUnknownsDoNotCluster() {
    assertEquals("anirudh", BalancedShuffle.normalizeArtistKey("Anirudh, Jonita Gandhi", 0))
    assertEquals("anirudh", BalancedShuffle.normalizeArtistKey("Anirudh feat. Arivu", 1))
    assertEquals("__unknown_2", BalancedShuffle.normalizeArtistKey("   ", 2))
    assertEquals("__unknown_3", BalancedShuffle.normalizeArtistKey(null, 3))
  }

  @Test
  fun deprioritizesRecentlyPlayedTracksInsideArtistBucket() {
    val artists = listOf("A", "A", "B")
    val ids = listOf("oldA", "recentA", "freshB")
    val result =
      BalancedShuffle.balanceIndices(
        candidates = listOf(0, 1, 2),
        artistByIndex = { artists[it] },
        anchorArtist = null,
        recentlyPlayedIds = setOf("recentA"),
        idByIndex = { ids[it] },
        random = Random(1),
      )
    assertEquals(listOf(0, 1, 2).toSet(), result.toSet())
    assertTrue("oldA should appear before recentA: $result", result.indexOf(0) < result.indexOf(1))
  }

  @Test
  fun handlesUnavoidableSingleArtistWithoutDroppingTracks() {
    val artists = listOf("Solo", "Solo", "Solo", "Solo")
    val order =
      BalancedShuffle.buildShuffleOrderArray(
        currentIndex = 2,
        totalCount = artists.size,
        shufflePlaylistFirst = false,
        originalQueueSize = 0,
        balanced = true,
        artistByIndex = { artists[it] },
        random = Random(9),
      )
    assertEquals(2, order[0])
    assertEquals(setOf(0, 1, 2, 3), order.toSet())
  }
}
