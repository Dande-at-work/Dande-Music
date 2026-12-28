package echo.music.iad1tya.social

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemorySoulmatesPrefsStore(
  private var optedIn: Boolean = false,
  private var pendingDeletion: Boolean = false,
) : SoulmatesPrefsStore {
  override fun isOptedIn(): Boolean = optedIn
  override fun setOptedIn(value: Boolean) {
    optedIn = value
  }
  override fun isPendingRemoteDeletion(): Boolean = pendingDeletion
  override fun setPendingRemoteDeletion(value: Boolean) {
    pendingDeletion = value
  }
}

private class FakeTasteSnapshotTransport(
  var uid: String? = "user-1",
  var handler: (method: String, path: String, body: String?) -> Pair<Int, String> = { _, _, _ -> 200 to "[]" },
) : TasteSnapshotTransport {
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

class MusicSoulmatesRepositoryTest {

  @Test
  fun optOutImmediatelyDisablesLocalSharingAndRetainsPendingFlagOnNetworkFailure() {
    val prefs = InMemorySoulmatesPrefsStore(optedIn = true, pendingDeletion = false)
    val transport =
      FakeTasteSnapshotTransport { method, _, _ ->
        // Verify local flags were already flipped BEFORE the network call fires.
        assertFalse(prefs.isOptedIn())
        assertTrue(prefs.isPendingRemoteDeletion())
        if (method == "DELETE") throw IOException("No internet")
        200 to "[]"
      }
    val repo = MusicSoulmatesRepository(prefs, transport)

    val outcome = repo.optOutAndDeleteRemote()
    assertTrue(outcome is OptOutOutcome.LocalDisabledPendingDeletion)
    assertFalse(repo.isOptedIn)
    assertTrue(repo.isPendingRemoteDeletion)

    // Background uploads MUST be blocked while pendingRemoteDeletion == true
    val upload = repo.uploadSnapshotIfAllowed(MusicTasteSnapshot(userId = "user-1", optedIn = true))
    assertEquals(SnapshotUploadResult.SkippedOptedOutOrPendingDeletion, upload)
    assertEquals(1, transport.calls.size) // Only the failed DELETE, no POST upload
  }

  @Test
  fun retryPendingDeletionClearsFlagOnlyAfterConfirmed200Or404() {
    val prefs = InMemorySoulmatesPrefsStore(optedIn = false, pendingDeletion = true)
    var codeToReturn = 500
    val transport = FakeTasteSnapshotTransport { _, _, _ -> codeToReturn to "error" }
    val repo = MusicSoulmatesRepository(prefs, transport)

    val firstRetry = repo.retryPendingDeletionIfNeeded()
    assertTrue(firstRetry is OptOutOutcome.LocalDisabledPendingDeletion)
    assertTrue(repo.isPendingRemoteDeletion)

    codeToReturn = 404
    val secondRetry = repo.retryPendingDeletionIfNeeded()
    assertEquals(OptOutOutcome.RemoteDeleted, secondRetry)
    assertFalse(repo.isPendingRemoteDeletion)
  }

  @Test
  fun optOutConfirmsDeletionOnHttp200() {
    val prefs = InMemorySoulmatesPrefsStore(optedIn = true, pendingDeletion = false)
    val transport = FakeTasteSnapshotTransport { _, _, _ -> 200 to "" }
    val repo = MusicSoulmatesRepository(prefs, transport)

    val outcome = repo.optOutAndDeleteRemote()
    assertEquals(OptOutOutcome.RemoteDeleted, outcome)
    assertFalse(repo.isOptedIn)
    assertFalse(repo.isPendingRemoteDeletion)
  }

  @Test
  fun fetchFriendSnapshotHandlesMissingMigrationGracefully() {
    val prefs = InMemorySoulmatesPrefsStore(optedIn = true)
    val transport =
      FakeTasteSnapshotTransport { _, _, _ ->
        404 to """{"code":"PGRST205","message":"Could not find the table 'public.friend_taste_snapshots'"}"""
      }
    val repo = MusicSoulmatesRepository(prefs, transport)

    val res = repo.fetchFriendSnapshot("friend-2")
    assertEquals(SnapshotLoadResult.MigrationMissing, res)
  }
}
