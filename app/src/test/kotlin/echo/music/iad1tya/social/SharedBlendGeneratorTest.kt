package echo.music.iad1tya.social

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeLocalBlendPlaylistStore : LocalBlendPlaylistStore {
  var saveCalls = 0
  var lastPlaylistId: String? = null
  var lastTracks: List<TopTrackSummary> = emptyList()

  override suspend fun saveBlendPlaylist(
    playlistId: String,
    playlistName: String,
    tracks: List<TopTrackSummary>,
  ) {
    saveCalls++
    lastPlaylistId = playlistId
    lastTracks = tracks
  }
}

class SharedBlendGeneratorTest {

  private fun track(id: String) = TopTrackSummary(id = id, title = "Song $id", artist = "Artist $id")

  @Test
  fun allocatesExactEightSixFourTwoWhenSufficientUniqueTracksExist() = runBlocking {
    val store = FakeLocalBlendPlaylistStore()
    val gen = SharedBlendGenerator(store)

    val shared = (1..10).map { track("s$it") }
    val userA = shared + (1..10).map { track("a$it") }
    val userB = shared + (1..10).map { track("b$it") }
    val discovery = (1..5).map { track("d$it") }

    val res = gen.generateAndSaveLocally("f1", "Aarav", userA, userB, discovery)
    assertTrue(res is SharedBlendResult.Created)
    val created = res as SharedBlendResult.Created
    assertEquals(20, created.tracks.size)
    assertEquals(20, created.tracks.distinctBy { it.id }.size)
    assertFalse(created.isPartial)
    assertEquals(1, store.saveCalls)

    val ids = created.tracks.map { it.id }
    assertEquals(8, ids.count { it.startsWith("s") })
    assertEquals(6, ids.count { it.startsWith("a") })
    assertEquals(4, ids.count { it.startsWith("b") })
    assertEquals(2, ids.count { it.startsWith("d") })
  }

  @Test
  fun returnsExactElevenDeduplicatedTracksWhenOnlyElevenEligibleExist() = runBlocking {
    val store = FakeLocalBlendPlaylistStore()
    val gen = SharedBlendGenerator(store)

    // 3 shared + 4 A-only + 2 B-only + 2 discovery = 11 unique tracks (with duplicates included)
    val userA = listOf(track("s1"), track("s2"), track("s3"), track("s1"), track("a1"), track("a2"), track("a3"), track("a4"))
    val userB = listOf(track("s1"), track("s2"), track("s3"), track("b1"), track("b2"), track("b2"))
    val discovery = listOf(track("d1"), track("d2"), track("a1")) // a1 duplicates A-only

    val res = gen.generateAndSaveLocally("f2", "Meera", userA, userB, discovery)
    assertTrue(res is SharedBlendResult.Created)
    val created = res as SharedBlendResult.Created
    assertEquals(11, created.tracks.size)
    assertEquals(11, created.tracks.distinctBy { it.id }.size)
    assertTrue(created.isPartial)
    assertTrue(created.message.contains("Saved 11 songs locally"))
    assertEquals(1, store.saveCalls)
  }

  @Test
  fun returnsNoEligibleTracksAndDoesNotPersistEmptyPlaylist() = runBlocking {
    val store = FakeLocalBlendPlaylistStore()
    val gen = SharedBlendGenerator(store)

    val res = gen.generateAndSaveLocally("f3", "Kiran", emptyList(), emptyList(), emptyList())
    assertTrue(res is SharedBlendResult.NoEligibleTracks)
    assertEquals(0, store.saveCalls)
  }
}
