package echo.music.iad1tya.social

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface SoulmatesPrefsStore {
  fun isOptedIn(): Boolean
  fun setOptedIn(value: Boolean)
  fun isPendingRemoteDeletion(): Boolean
  fun setPendingRemoteDeletion(value: Boolean)
}

class SharedPreferencesSoulmatesPrefsStore(
  context: Context,
  prefsName: String = PREFS_NAME,
) : SoulmatesPrefsStore {
  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

  override fun isOptedIn(): Boolean = prefs.getBoolean(KEY_OPTED_IN, false)

  override fun setOptedIn(value: Boolean) {
    prefs.edit().putBoolean(KEY_OPTED_IN, value).apply()
  }

  override fun isPendingRemoteDeletion(): Boolean = prefs.getBoolean(KEY_PENDING_DELETE, false)

  override fun setPendingRemoteDeletion(value: Boolean) {
    prefs.edit().putBoolean(KEY_PENDING_DELETE, value).apply()
  }

  companion object {
    const val PREFS_NAME = "dande_soulmates_prefs"
    private const val KEY_OPTED_IN = "opted_in"
    private const val KEY_PENDING_DELETE = "pending_remote_deletion"
  }
}

interface TasteSnapshotTransport {
  fun currentUserId(): String?
  fun executeRest(
    method: String,
    pathWithQuery: String,
    bodyJson: String? = null,
    prefer: String? = null,
  ): Pair<Int, String>
}

sealed interface OptOutOutcome {
  /** Remote DELETE confirmed with HTTP 200..299 or 404. */
  data object RemoteDeleted : OptOutOutcome

  /** Local sharing stopped immediately, but remote deletion is still pending retry. */
  data class LocalDisabledPendingDeletion(val reason: String) : OptOutOutcome
}

sealed interface SnapshotLoadResult {
  data class Loaded(val snapshot: MusicTasteSnapshot) : SnapshotLoadResult
  data object NotShared : SnapshotLoadResult
  data object MigrationMissing : SnapshotLoadResult
  data class Error(val message: String) : SnapshotLoadResult
}

sealed interface SnapshotUploadResult {
  data object Uploaded : SnapshotUploadResult
  data object SkippedOptedOutOrPendingDeletion : SnapshotUploadResult
  data object MigrationMissing : SnapshotUploadResult
  data class Error(val message: String) : SnapshotUploadResult
}

/**
 * Manages Music Soulmates opt-in, snapshot upload, friend snapshot fetch, and fail-safe opt-out.
 *
 * Fail-safe opt-out guarantees:
 * 1. Local `optedIn = false` and `pendingRemoteDeletion = true` are persisted BEFORE any network call.
 * 2. `pendingRemoteDeletion` is cleared ONLY on HTTP `200..299` or `404` (already absent).
 * 3. Background uploads are blocked while `pendingRemoteDeletion == true` or `!optedIn`.
 * 4. Callers never claim remote deletion succeeded before server confirmation.
 */
class MusicSoulmatesRepository(
  private val prefs: SoulmatesPrefsStore,
  private val transport: TasteSnapshotTransport,
  private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
) {
  val isOptedIn: Boolean
    get() = prefs.isOptedIn()

  val isPendingRemoteDeletion: Boolean
    get() = prefs.isPendingRemoteDeletion()

  fun optInLocalOnly() {
    prefs.setPendingRemoteDeletion(false)
    prefs.setOptedIn(true)
  }

  /**
   * Immediately disables local sharing and marks remote deletion pending,
   * then attempts remote `DELETE`. Clears the pending flag ONLY on confirmed `200..299`/`404`.
   */
  fun optOutAndDeleteRemote(): OptOutOutcome {
    prefs.setOptedIn(false)
    prefs.setPendingRemoteDeletion(true)
    return performPendingRemoteDeletion()
  }

  /**
   * Retries a previously unconfirmed remote `DELETE` (e.g., on app start or connectivity return).
   * Returns `null` if no deletion is currently pending.
   */
  fun retryPendingDeletionIfNeeded(): OptOutOutcome? {
    if (!prefs.isPendingRemoteDeletion()) return null
    return performPendingRemoteDeletion()
  }

  private fun performPendingRemoteDeletion(): OptOutOutcome {
    val uid = transport.currentUserId()
    if (uid.isNullOrBlank()) {
      return OptOutOutcome.LocalDisabledPendingDeletion("Not signed in — deletion queued")
    }
    return try {
      val (code, body) =
        transport.executeRest(
          method = "DELETE",
          pathWithQuery = "friend_taste_snapshots?user_id=eq.$uid",
        )
      if (code in 200..299 || code == 404) {
        prefs.setPendingRemoteDeletion(false)
        OptOutOutcome.RemoteDeleted
      } else {
        OptOutOutcome.LocalDisabledPendingDeletion("Server returned HTTP $code: ${body.take(120)}")
      }
    } catch (e: IOException) {
      OptOutOutcome.LocalDisabledPendingDeletion("Offline — server deletion pending until you're back online")
    } catch (e: Exception) {
      OptOutOutcome.LocalDisabledPendingDeletion(e.message ?: "Deletion failed — will retry")
    }
  }

  fun uploadSnapshotIfAllowed(snapshot: MusicTasteSnapshot): SnapshotUploadResult {
    if (!prefs.isOptedIn() || prefs.isPendingRemoteDeletion()) {
      return SnapshotUploadResult.SkippedOptedOutOrPendingDeletion
    }
    val uid = transport.currentUserId() ?: return SnapshotUploadResult.Error("Not signed in")
    val sanitized = snapshot.copy(userId = uid, optedIn = true).sanitized()
    return try {
      val (code, body) =
        transport.executeRest(
          method = "POST",
          pathWithQuery = "friend_taste_snapshots?on_conflict=user_id",
          bodyJson = json.encodeToString(sanitized),
          prefer = "resolution=merge-duplicates,return=minimal",
        )
      when {
        code in 200..299 -> SnapshotUploadResult.Uploaded
        isMissingTableError(code, body) -> SnapshotUploadResult.MigrationMissing
        else -> SnapshotUploadResult.Error("HTTP $code: ${body.take(160)}")
      }
    } catch (e: Exception) {
      SnapshotUploadResult.Error(e.message ?: "Upload failed")
    }
  }

  fun fetchFriendSnapshot(friendUid: String): SnapshotLoadResult {
    return try {
      val (code, body) =
        transport.executeRest(
          method = "GET",
          pathWithQuery = "friend_taste_snapshots?user_id=eq.$friendUid&select=*",
        )
      when {
        isMissingTableError(code, body) -> SnapshotLoadResult.MigrationMissing
        code in 200..299 -> {
          val list = json.decodeFromString<List<MusicTasteSnapshot>>(body)
          val row = list.firstOrNull()
          if (row == null || !row.optedIn) {
            SnapshotLoadResult.NotShared
          } else {
            SnapshotLoadResult.Loaded(row.sanitized())
          }
        }
        else -> SnapshotLoadResult.Error("HTTP $code")
      }
    } catch (e: Exception) {
      SnapshotLoadResult.Error(e.message ?: "Failed to load friend taste snapshot")
    }
  }

  private fun isMissingTableError(code: Int, body: String): Boolean =
    code == 404 && (body.contains("friend_taste_snapshots") || body.contains("PGRST205") || body.contains("42P01"))
}
