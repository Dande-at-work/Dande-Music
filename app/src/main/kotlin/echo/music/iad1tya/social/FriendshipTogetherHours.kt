package echo.music.iad1tya.social

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Immutable shared listening segment queued locally and submitted idempotently to
 * `public.record_together_segment(...)`. Completely separate from Supabase playback history.
 */
@Serializable
data class PendingTogetherSegment(
  @SerialName("p_segment_id") val segmentId: String,
  @SerialName("p_friend_id") val friendUid: String,
  @SerialName("p_room_code") val roomCode: String,
  @SerialName("p_started_at") val startedAtIso: String,
  @SerialName("p_ended_at") val endedAtIso: String,
  val durationMs: Long,
)

@Serializable
private data class RecordSegmentRpcBody(
  @SerialName("p_segment_id") val segmentId: String,
  @SerialName("p_friend_id") val friendId: String,
  @SerialName("p_room_code") val roomCode: String,
  @SerialName("p_started_at") val startedAtIso: String,
  @SerialName("p_ended_at") val endedAtIso: String,
)

data class FriendshipTogetherTotal(
  val friendUid: String,
  val confirmedServerTotalMs: Long,
  val pendingLocalMs: Long,
  val sessionCount: Int,
) {
  val displayTotalMs: Long
    get() = confirmedServerTotalMs + pendingLocalMs
}

sealed interface TogetherTotalsLoadResult {
  data class Loaded(val totalsByFriendUid: Map<String, FriendshipTogetherTotal>) : TogetherTotalsLoadResult
  data object MigrationMissing : TogetherTotalsLoadResult
  data class Error(val message: String) : TogetherTotalsLoadResult
}

interface TogetherSegmentOutboxStore {
  fun readAll(): List<PendingTogetherSegment>
  fun writeAll(segments: List<PendingTogetherSegment>)
}

class SharedPreferencesTogetherSegmentOutboxStore(
  context: Context,
  prefsName: String = PREFS_NAME,
) : TogetherSegmentOutboxStore {
  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
  private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

  override fun readAll(): List<PendingTogetherSegment> {
    val raw = prefs.getString(KEY_PENDING_SEGMENTS, null) ?: return emptyList()
    return runCatching {
      json.decodeFromString<List<PendingTogetherSegment>>(raw)
    }.getOrDefault(emptyList())
  }

  override fun writeAll(segments: List<PendingTogetherSegment>) {
    val encoded = runCatching { json.encodeToString(segments) }.getOrDefault("[]")
    prefs.edit().putString(KEY_PENDING_SEGMENTS, encoded).apply()
  }

  companion object {
    const val PREFS_NAME = "dande_friendship_together_outbox"
    private const val KEY_PENDING_SEGMENTS = "pending_segments_json"
  }
}

interface TogetherHoursRpcTransport {
  fun currentUserId(): String?
  fun executeRest(
    method: String,
    pathWithQuery: String,
    bodyJson: String? = null,
    prefer: String? = null,
  ): Pair<Int, String>
}

/**
 * Repository managing friendship-specific cumulative Together Hours with an offline-first,
 * idempotent outbox. Server RPC enforces accepted-friend RLS, duplicate segment deduplication,
 * overlap prevention, and server-side duration computation (zero forged client totals).
 */
class FriendshipTogetherHoursRepository(
  private val outbox: TogetherSegmentOutboxStore,
  private val transport: TogetherHoursRpcTransport,
  private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
  private val segmentIdFactory: () -> String = { UUID.randomUUID().toString() },
) {
  private val lock = Any()

  /**
   * Splits [durationMs] into server-compliant chunks (`<= 600_000ms`), assigns unique UUIDs,
   * and appends them to the local outbox atomically. Deduplicates exact `segmentId` entries.
   */
  fun enqueueDuration(
    friendUid: String,
    roomCode: String,
    endedAtEpochMs: Long,
    durationMs: Long,
    explicitSegmentId: String? = null,
  ): List<PendingTogetherSegment> = synchronized(lock) {
    val cleanFriend = friendUid.trim()
    val cleanRoom = roomCode.trim().take(32)
    if (cleanFriend.isEmpty() || cleanRoom.isEmpty() || durationMs <= 0L) {
      return emptyList()
    }

    val existing = outbox.readAll().toMutableList()
    val existingIds = existing.mapTo(hashSetOf()) { it.segmentId }
    val created = mutableListOf<PendingTogetherSegment>()

    var remaining = durationMs
    var chunkEndMs = endedAtEpochMs
    var chunkIndex = 0
    while (remaining > 0L) {
      val chunkMs = minOf(remaining, MAX_SEGMENT_DURATION_MS)
      val chunkStartMs = (chunkEndMs - chunkMs).coerceAtLeast(0L)
      val segId =
        if (explicitSegmentId != null && chunkIndex == 0 && remaining == durationMs) {
          explicitSegmentId
        } else {
          segmentIdFactory()
        }
      if (segId !in existingIds) {
        val seg =
          PendingTogetherSegment(
            segmentId = segId,
            friendUid = cleanFriend,
            roomCode = cleanRoom,
            startedAtIso = Instant.ofEpochMilli(chunkStartMs).toString(),
            endedAtIso = Instant.ofEpochMilli(chunkEndMs).toString(),
            durationMs = chunkMs,
          )
        existing.add(seg)
        existingIds.add(segId)
        created.add(seg)
      }
      remaining -= chunkMs
      chunkEndMs = chunkStartMs
      chunkIndex++
    }

    // Bound local queue size defensively while preserving newest segments.
    val bounded = if (existing.size > MAX_OUTBOX_SIZE) existing.takeLast(MAX_OUTBOX_SIZE) else existing
    outbox.writeAll(bounded)
    created
  }

  /**
   * Attempts to flush pending segments to `rpc/record_together_segment`.
   * Removes segments on confirmed server ack (`200..299` — including `duplicate` and `overlapped`
   * responses) or permanent client errors (`400`, `403`, `422`), and retains them on offline / 5xx /
   * missing-migration (`404 PGRST202`/`PGRST205`).
   */
  fun flushPendingSegments(): Int = synchronized(lock) {
    if (transport.currentUserId().isNullOrBlank()) return 0
    val pending = outbox.readAll()
    if (pending.isEmpty()) return 0

    val remaining = mutableListOf<PendingTogetherSegment>()
    var acknowledged = 0

    for (seg in pending) {
      val body =
        json.encodeToString(
          RecordSegmentRpcBody(
            segmentId = seg.segmentId,
            friendId = seg.friendUid,
            roomCode = seg.roomCode,
            startedAtIso = seg.startedAtIso,
            endedAtIso = seg.endedAtIso,
          ),
        )
      val keep =
        try {
          val (code, respBody) =
            transport.executeRest(
              method = "POST",
              pathWithQuery = "rpc/record_together_segment",
              bodyJson = body,
            )
          when {
            code in 200..299 -> {
              acknowledged++
              false
            }
            isMissingRpcError(code, respBody) -> true // Wait until migration is applied
            code in listOf(400, 403, 422) -> false // Permanent rejection; don't poison queue
            else -> true // Retry on 401/429/5xx
          }
        } catch (_: IOException) {
          true
        } catch (_: Exception) {
          true
        }
      if (keep) remaining.add(seg)
    }

    outbox.writeAll(remaining)
    acknowledged
  }

  fun pendingLocalByFriend(): Map<String, Long> = synchronized(lock) {
    val map = linkedMapOf<String, Long>()
    for (seg in outbox.readAll()) {
      map[seg.friendUid] = (map[seg.friendUid] ?: 0L) + seg.durationMs
    }
    map
  }

  fun fetchAllFriendTotals(): TogetherTotalsLoadResult {
    val myUid = transport.currentUserId()
      ?: return TogetherTotalsLoadResult.Error("Not signed in")
    val pendingByFriend = pendingLocalByFriend()
    return try {
      val (code, body) =
        transport.executeRest(
          method = "GET",
          pathWithQuery = "friendship_together_hours?select=user_low,user_high,total_ms,session_count",
        )
      when {
        isMissingTableError(code, body) -> TogetherTotalsLoadResult.MigrationMissing
        code in 200..299 -> {
          val map = linkedMapOf<String, FriendshipTogetherTotal>()
          json.parseToJsonElement(body).jsonArray.forEach { el ->
            val obj = el.jsonObject
            val low = obj["user_low"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val high = obj["user_high"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val friendUid = if (low == myUid) high else if (high == myUid) low else return@forEach
            val totalMs = obj["total_ms"]?.jsonPrimitive?.longOrNull ?: 0L
            val sessions = obj["session_count"]?.jsonPrimitive?.intOrNull ?: 0
            map[friendUid] =
              FriendshipTogetherTotal(
                friendUid = friendUid,
                confirmedServerTotalMs = totalMs.coerceAtLeast(0L),
                pendingLocalMs = pendingByFriend[friendUid] ?: 0L,
                sessionCount = sessions.coerceAtLeast(0),
              )
          }
          // Include friends with only pending local unsynced segments so UI remains honest.
          for ((friendUid, pendingMs) in pendingByFriend) {
            if (friendUid !in map && pendingMs > 0L) {
              map[friendUid] =
                FriendshipTogetherTotal(
                  friendUid = friendUid,
                  confirmedServerTotalMs = 0L,
                  pendingLocalMs = pendingMs,
                  sessionCount = 0,
                )
            }
          }
          TogetherTotalsLoadResult.Loaded(map)
        }
        else -> TogetherTotalsLoadResult.Error("HTTP $code")
      }
    } catch (e: Exception) {
      TogetherTotalsLoadResult.Error(e.message ?: "Failed to load Together Hours")
    }
  }

  private fun isMissingTableError(code: Int, body: String): Boolean =
    code == 404 && (body.contains("friendship_together_hours") || body.contains("PGRST205") || body.contains("42P01"))

  private fun isMissingRpcError(code: Int, body: String): Boolean =
    code == 404 && (body.contains("record_together_segment") || body.contains("PGRST202") || body.contains("42883"))

  companion object {
    const val MAX_SEGMENT_DURATION_MS = 600_000L // 10 minutes max per RPC call
    const val MAX_OUTBOX_SIZE = 200

    fun canonicalPair(uidA: String, uidB: String): Pair<String, String> =
      if (uidA < uidB) uidA to uidB else uidB to uidA
  }
}
