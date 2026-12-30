package echo.music.iad1tya.social

import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

interface RoomMembershipTransport {
  fun currentUserId(): String?
  fun executeRest(
    method: String,
    pathWithQuery: String,
    bodyJson: String? = null,
    prefer: String? = null,
  ): Pair<Int, String>
}

@Serializable
private data class RoomMembershipUpsertBody(
  @SerialName("room_code") val roomCode: String,
  @SerialName("user_id") val userId: String,
  @SerialName("expires_at") val expiresAtIso: String? = null,
)

sealed interface RoomMembershipWriteResult {
  data class Success(val roomCode: String) : RoomMembershipWriteResult
  data object InvalidRoomCode : RoomMembershipWriteResult
  data object Unauthenticated : RoomMembershipWriteResult
  data object MigrationMissing : RoomMembershipWriteResult
  data class Error(val message: String) : RoomMembershipWriteResult
}

sealed interface RoomFriendsResolveResult {
  data class Resolved(val friendUids: Set<String>) : RoomFriendsResolveResult
  data object InvalidRoomCode : RoomFriendsResolveResult
  data object Unauthenticated : RoomFriendsResolveResult
  data object MigrationMissing : RoomFriendsResolveResult
  data class Error(val message: String) : RoomFriendsResolveResult
}

/**
 * Resolves accepted-friend Supabase UUIDs sharing a Listen Together `room_code` via short-lived
 * authenticated `public.room_memberships` rows.
 *
 * Security invariant: NEVER trusts WebSocket display names as user identities. Every returned UUID
 * comes from an RLS-protected unexpired row AND is intersected with the caller's accepted friends.
 */
class RoomMembershipRepository(
  private val transport: RoomMembershipTransport,
  private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = false },
  private val nowEpochMs: () -> Long = { System.currentTimeMillis() },
) {
  companion object {
    const val MAX_ROOM_CODE_LENGTH = 32
    const val DEFAULT_TTL_SECONDS = 4L * 60L * 60L // 4 hours (server cap: 6 hours)
    const val MAX_TTL_SECONDS = 6L * 60L * 60L

    fun normalizeRoomCode(raw: String): String? {
      val trimmed = raw.trim().uppercase()
      if (trimmed.isEmpty() || trimmed.length > MAX_ROOM_CODE_LENGTH) return null
      if (trimmed.any { it.isISOControl() || it.isWhitespace() }) return null
      return trimmed
    }

    private fun isMissingTable(code: Int, body: String): Boolean {
      return code == 404 && (body.contains("PGRST205") || body.contains("room_memberships") || body.contains("Could not find"))
    }
  }

  fun upsertMembership(
    rawRoomCode: String,
    ttlSeconds: Long = DEFAULT_TTL_SECONDS,
  ): RoomMembershipWriteResult {
    val uid = transport.currentUserId()?.takeIf { it.isNotBlank() }
      ?: return RoomMembershipWriteResult.Unauthenticated
    val codeNormalized = normalizeRoomCode(rawRoomCode)
      ?: return RoomMembershipWriteResult.InvalidRoomCode
    val safeTtl = ttlSeconds.coerceIn(60L, MAX_TTL_SECONDS)
    val expiresAtIso = Instant.ofEpochMilli(nowEpochMs() + safeTtl * 1000L).toString()
    val payload =
      json.encodeToString(
        RoomMembershipUpsertBody(
          roomCode = codeNormalized,
          userId = uid,
          expiresAtIso = expiresAtIso,
        ),
      )
    return try {
      val (status, body) =
        transport.executeRest(
          method = "POST",
          pathWithQuery = "room_memberships?on_conflict=room_code,user_id",
          bodyJson = payload,
          prefer = "resolution=merge-duplicates,return=minimal",
        )
      when {
        status in 200..299 -> RoomMembershipWriteResult.Success(codeNormalized)
        isMissingTable(status, body) -> RoomMembershipWriteResult.MigrationMissing
        status == 401 || status == 403 -> RoomMembershipWriteResult.Unauthenticated
        else -> RoomMembershipWriteResult.Error("HTTP $status: ${body.take(120)}")
      }
    } catch (e: IOException) {
      RoomMembershipWriteResult.Error(e.message ?: "Offline")
    } catch (e: Exception) {
      RoomMembershipWriteResult.Error(e.message ?: "Failed to bind room membership")
    }
  }

  fun deleteMembership(rawRoomCode: String): RoomMembershipWriteResult {
    val uid = transport.currentUserId()?.takeIf { it.isNotBlank() }
      ?: return RoomMembershipWriteResult.Unauthenticated
    val codeNormalized = normalizeRoomCode(rawRoomCode)
      ?: return RoomMembershipWriteResult.InvalidRoomCode
    return try {
      val (status, body) =
        transport.executeRest(
          method = "DELETE",
          pathWithQuery = "room_memberships?room_code=eq.${enc(codeNormalized)}&user_id=eq.${enc(uid)}",
        )
      when {
        status in 200..299 -> RoomMembershipWriteResult.Success(codeNormalized)
        isMissingTable(status, body) -> RoomMembershipWriteResult.MigrationMissing
        status == 401 || status == 403 -> RoomMembershipWriteResult.Unauthenticated
        else -> RoomMembershipWriteResult.Error("HTTP $status: ${body.take(120)}")
      }
    } catch (e: IOException) {
      RoomMembershipWriteResult.Error(e.message ?: "Offline")
    } catch (e: Exception) {
      RoomMembershipWriteResult.Error(e.message ?: "Failed to clear room membership")
    }
  }

  fun resolveAcceptedFriendsInRoom(
    rawRoomCode: String,
    acceptedFriendIds: Set<String>,
  ): RoomFriendsResolveResult {
    val myUid = transport.currentUserId()?.takeIf { it.isNotBlank() }
      ?: return RoomFriendsResolveResult.Unauthenticated
    val codeNormalized = normalizeRoomCode(rawRoomCode)
      ?: return RoomFriendsResolveResult.InvalidRoomCode
    if (acceptedFriendIds.isEmpty()) {
      return RoomFriendsResolveResult.Resolved(emptySet())
    }
    val nowMs = nowEpochMs()
    val nowIso = Instant.ofEpochMilli(nowMs).toString()
    return try {
      val (status, body) =
        transport.executeRest(
          method = "GET",
          pathWithQuery = "room_memberships?room_code=eq.${enc(codeNormalized)}&expires_at=gt.${enc(nowIso)}&select=user_id,expires_at",
        )
      when {
        isMissingTable(status, body) -> RoomFriendsResolveResult.MigrationMissing
        status == 401 || status == 403 -> RoomFriendsResolveResult.Unauthenticated
        status !in 200..299 -> RoomFriendsResolveResult.Error("HTTP $status: ${body.take(120)}")
        else -> {
          val resolved = linkedSetOf<String>()
          json.parseToJsonElement(body).jsonArray.forEach { el ->
            val obj = el.jsonObject
            val candidateUid = obj["user_id"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@forEach
            if (candidateUid.isEmpty() || candidateUid == myUid) return@forEach
            // Client-side defense in depth: verify unexpired timestamp and accepted friendship.
            val expIso = obj["expires_at"]?.jsonPrimitive?.contentOrNull
            if (expIso != null) {
              val expMs = runCatching { Instant.parse(expIso).toEpochMilli() }.getOrNull()
              if (expMs == null || expMs <= nowMs) return@forEach
            }
            if (candidateUid in acceptedFriendIds) {
              resolved.add(candidateUid)
            }
          }
          RoomFriendsResolveResult.Resolved(resolved)
        }
      }
    } catch (e: IOException) {
      RoomFriendsResolveResult.Error(e.message ?: "Offline")
    } catch (e: Exception) {
      RoomFriendsResolveResult.Error(e.message ?: "Failed to resolve room members")
    }
  }

  private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
