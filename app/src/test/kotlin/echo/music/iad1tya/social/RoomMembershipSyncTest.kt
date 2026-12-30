package echo.music.iad1tya.social

import java.io.IOException
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomMembershipSyncTest {

  private class FakeTransport(
    var uid: String? = "me-uuid",
    var handler: (method: String, path: String, body: String?, prefer: String?) -> Pair<Int, String> =
      { _, _, _, _ -> 200 to "[]" },
  ) : RoomMembershipTransport {
    val calls = mutableListOf<Triple<String, String, String?>>()

    override fun currentUserId(): String? = uid

    override fun executeRest(
      method: String,
      pathWithQuery: String,
      bodyJson: String?,
      prefer: String?,
    ): Pair<Int, String> {
      calls.add(Triple(method, pathWithQuery, bodyJson))
      return handler(method, pathWithQuery, bodyJson, prefer)
    }
  }

  @Test
  fun normalizeRoomCodeRejectsInvalidAndUppercasesValid() {
    assertEquals("AB12CD", RoomMembershipRepository.normalizeRoomCode("  ab12cd  "))
    assertNull(RoomMembershipRepository.normalizeRoomCode(""))
    assertNull(RoomMembershipRepository.normalizeRoomCode("   "))
    assertNull(RoomMembershipRepository.normalizeRoomCode("AB CD"))
    assertNull(RoomMembershipRepository.normalizeRoomCode("A".repeat(33)))
    assertNull(RoomMembershipRepository.normalizeRoomCode("AB\nCD"))
  }

  @Test
  fun upsertMembershipNormalizesCodeAndCapsTtl() {
    val baseMs = Instant.parse("2026-12-29T10:00:00Z").toEpochMilli()
    val transport = FakeTransport(uid = "u-1") { _, _, _, _ -> 201 to "" }
    val repo = RoomMembershipRepository(transport, nowEpochMs = { baseMs })

    val result = repo.upsertMembership(" room99 ", ttlSeconds = 999_999L)
    assertTrue(result is RoomMembershipWriteResult.Success)
    assertEquals("ROOM99", (result as RoomMembershipWriteResult.Success).roomCode)

    val call = transport.calls.single()
    assertEquals("POST", call.first)
    assertTrue(call.second.startsWith("room_memberships?on_conflict=room_code,user_id"))
    val body = call.third.orEmpty()
    assertTrue(body.contains("\"room_code\":\"ROOM99\""))
    assertTrue(body.contains("\"user_id\":\"u-1\""))
    // Clamped to MAX_TTL_SECONDS (6 hours = 16:00:00Z)
    assertTrue(body.contains("2026-12-29T16:00:00Z"))
  }

  @Test
  fun resolveFiltersOutSelfNonFriendsAndExpiredRows() {
    val nowMs = Instant.parse("2026-12-29T10:00:00Z").toEpochMilli()
    val jsonResp =
      """
      [
        {"user_id": "me-uuid", "expires_at": "2026-12-29T12:00:00Z"},
        {"user_id": "friend-ok", "expires_at": "2026-12-29T12:00:00Z"},
        {"user_id": "friend-expired", "expires_at": "2026-12-29T09:59:59Z"},
        {"user_id": "stranger-uuid", "expires_at": "2026-12-29T12:00:00Z"}
      ]
      """.trimIndent()
    val transport = FakeTransport(uid = "me-uuid") { _, _, _, _ -> 200 to jsonResp }
    val repo = RoomMembershipRepository(transport, nowEpochMs = { nowMs })

    val result =
      repo.resolveAcceptedFriendsInRoom(
        rawRoomCode = "abc123",
        acceptedFriendIds = setOf("friend-ok", "friend-expired"),
      )
    assertEquals(
      RoomFriendsResolveResult.Resolved(setOf("friend-ok")),
      result,
    )
  }

  @Test
  fun handlesMigrationMissingAndOfflineErrorsCleanly() {
    val missingTransport =
      FakeTransport { _, _, _, _ ->
        404 to """{"code":"PGRST205","message":"Could not find the table 'public.room_memberships'"}"""
      }
    val missingRepo = RoomMembershipRepository(missingTransport)
    assertEquals(
      RoomMembershipWriteResult.MigrationMissing,
      missingRepo.upsertMembership("ROOM1"),
    )
    assertEquals(
      RoomFriendsResolveResult.MigrationMissing,
      missingRepo.resolveAcceptedFriendsInRoom("ROOM1", setOf("f-1")),
    )

    val offlineTransport = FakeTransport { _, _, _, _ -> throw IOException("No network") }
    val offlineRepo = RoomMembershipRepository(offlineTransport)
    val err = offlineRepo.upsertMembership("ROOM1")
    assertTrue(err is RoomMembershipWriteResult.Error)
  }

  @Test
  fun unauthenticatedRequestsNeverHitNetwork() {
    val transport = FakeTransport(uid = null)
    val repo = RoomMembershipRepository(transport)
    assertEquals(RoomMembershipWriteResult.Unauthenticated, repo.upsertMembership("ROOM1"))
    assertEquals(RoomMembershipWriteResult.Unauthenticated, repo.deleteMembership("ROOM1"))
    assertEquals(
      RoomFriendsResolveResult.Unauthenticated,
      repo.resolveAcceptedFriendsInRoom("ROOM1", setOf("f-1")),
    )
    assertTrue(transport.calls.isEmpty())
  }
}
