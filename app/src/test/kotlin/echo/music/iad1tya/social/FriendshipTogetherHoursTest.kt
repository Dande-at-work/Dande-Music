package echo.music.iad1tya.social

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryTogetherOutboxStore : TogetherSegmentOutboxStore {
  private var items: List<PendingTogetherSegment> = emptyList()
  override fun readAll(): List<PendingTogetherSegment> = items
  override fun writeAll(segments: List<PendingTogetherSegment>) {
    items = segments
  }
}

private class FakeTogetherRpcTransport(
  var uid: String? = "user-a",
  var handler: (method: String, path: String, body: String?) -> Pair<Int, String> = { _, _, _ -> 200 to "{}" },
) : TogetherHoursRpcTransport {
  val calls = mutableListOf<Triple<String, String, String?>>()
  override fun currentUserId(): String? = uid
  override fun executeRest(
    method: String,
    pathWithQuery: String,
    bodyJson: String?,
    prefer: String?,
  ): Pair<Int, String> {
    calls.add(Triple(method, pathWithQuery, bodyJson))
    return handler(method, pathWithQuery, bodyJson)
  }
}

class FriendshipTogetherHoursTest {

  @Test
  fun canonicalPairIsSymmetric() {
    assertEquals(
      FriendshipTogetherHoursRepository.canonicalPair("b-id", "a-id"),
      FriendshipTogetherHoursRepository.canonicalPair("a-id", "b-id"),
    )
  }

  @Test
  fun enqueueChunksOverTenMinutesAndDeduplicatesExactSegmentId() {
    val outbox = InMemoryTogetherOutboxStore()
    var seq = 0
    val repo =
      FriendshipTogetherHoursRepository(
        outbox = outbox,
        transport = FakeTogetherRpcTransport(),
        segmentIdFactory = { "seg-${++seq}" },
      )

    // 25 minutes = 1,500,000ms -> should chunk into 600k + 600k + 300k
    val chunks =
      repo.enqueueDuration(
        friendUid = "friend-1",
        roomCode = "ROOM1",
        endedAtEpochMs = 1_700_002_000_000L,
        durationMs = 1_500_000L,
      )
    assertEquals(3, chunks.size)
    assertTrue(chunks.all { it.durationMs <= FriendshipTogetherHoursRepository.MAX_SEGMENT_DURATION_MS })
    assertEquals(1_500_000L, chunks.sumOf { it.durationMs })

    // Duplicate explicit segmentId MUST be ignored
    val first =
      repo.enqueueDuration(
        friendUid = "friend-1",
        roomCode = "ROOM1",
        endedAtEpochMs = 1_700_003_000_000L,
        durationMs = 30_000L,
        explicitSegmentId = "fixed-uuid",
      )
    val dup =
      repo.enqueueDuration(
        friendUid = "friend-1",
        roomCode = "ROOM1",
        endedAtEpochMs = 1_700_003_000_000L,
        durationMs = 30_000L,
        explicitSegmentId = "fixed-uuid",
      )
    assertEquals(1, first.size)
    assertEquals(0, dup.size)
  }

  @Test
  fun flushRetainsOfflineAndMissingMigrationSegmentsAndRemovesOnAckOr403() {
    val outbox = InMemoryTogetherOutboxStore()
    var mode = "offline"
    val transport =
      FakeTogetherRpcTransport { _, _, _ ->
        when (mode) {
          "offline" -> throw IOException("No network")
          "missing" -> 404 to """{"code":"PGRST202","message":"Could not find the function public.record_together_segment"}"""
          "ok" -> 200 to """{"status":"recorded","added_ms":30000}"""
          else -> 403 to """{"message":"Accepted friendship required"}"""
        }
      }
    val repo = FriendshipTogetherHoursRepository(outbox, transport)
    repo.enqueueDuration("f1", "RM1", 1_700_000_000_000L, 30_000L, "s1")

    assertEquals(0, repo.flushPendingSegments())
    assertEquals(1, outbox.readAll().size)

    mode = "missing"
    assertEquals(0, repo.flushPendingSegments())
    assertEquals(1, outbox.readAll().size)

    mode = "ok"
    assertEquals(1, repo.flushPendingSegments())
    assertEquals(0, outbox.readAll().size)

    repo.enqueueDuration("f2", "RM2", 1_700_000_060_000L, 15_000L, "s2")
    mode = "forbidden"
    assertEquals(0, repo.flushPendingSegments())
    assertEquals(0, outbox.readAll().size)
  }

  @Test
  fun fetchTotalsMergesConfirmedServerRowsWithUnsyncedPendingLocalDuration() {
    val outbox = InMemoryTogetherOutboxStore()
    val transport =
      FakeTogetherRpcTransport(uid = "user-a") { method, _, _ ->
        if (method == "GET") {
          200 to """[{"user_low":"user-a","user_high":"friend-1","total_ms":120000,"session_count":2}]"""
        } else {
          500 to "Server error"
        }
      }
    val repo = FriendshipTogetherHoursRepository(outbox, transport)
    repo.enqueueDuration("friend-1", "RM1", 1_700_000_060_000L, 45_000L, "p1")
    repo.enqueueDuration("friend-2", "RM2", 1_700_000_090_000L, 20_000L, "p2")

    val res = repo.fetchAllFriendTotals()
    assertTrue(res is TogetherTotalsLoadResult.Loaded)
    val map = (res as TogetherTotalsLoadResult.Loaded).totalsByFriendUid
    assertEquals(120_000L, map["friend-1"]!!.confirmedServerTotalMs)
    assertEquals(45_000L, map["friend-1"]!!.pendingLocalMs)
    assertEquals(165_000L, map["friend-1"]!!.displayTotalMs)
    assertEquals(20_000L, map["friend-2"]!!.displayTotalMs)
  }
}
