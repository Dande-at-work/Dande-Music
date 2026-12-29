package echo.music.iad1tya.listentogether

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import java.util.UUID
import kotlin.math.max
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Persisted local-only state for Together Hours.
 *
 * IMPORTANT: Historical totals (global and per-peer) live strictly on this device in
 * SharedPreferences and are completely separate from Supabase playback history.
 * There is no cross-device transfer or synchronization of historical totals.
 */
interface TogetherHoursStore {
  fun getHistoricalTotalMs(): Long
  fun setHistoricalTotalMs(value: Long)
  fun getPendingCheckpointMs(): Long
  fun setPendingCheckpointMs(value: Long)

  fun getPendingCheckpointId(): String? = null
  fun getLastCommittedCheckpointId(): String? = null
  fun getPeerTotalsMs(): Map<String, Long> = emptyMap()

  /**
   * Atomically commits a checkpoint segment so crash recovery can never double-count it.
   */
  fun commitSegmentAtomic(
    checkpointId: String,
    newHistoricalTotalMs: Long,
    newPeerTotalsMs: Map<String, Long>,
  ) {
    setHistoricalTotalMs(newHistoricalTotalMs)
    setPendingCheckpointMs(0L)
  }

  fun savePendingCheckpointAtomic(
    checkpointId: String,
    deltaMs: Long,
  ) {
    setPendingCheckpointMs(deltaMs)
  }
}

/**
 * Android [SharedPreferences] implementation for [TogetherHoursStore] with atomic editor commits
 * and deduplicated checkpoint IDs.
 */
class SharedPreferencesTogetherHoursStore(
  context: Context,
  prefsName: String = PREFS_NAME,
) : TogetherHoursStore {
  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
  private val json = Json { ignoreUnknownKeys = true }

  override fun getHistoricalTotalMs(): Long =
    prefs.getLong(KEY_HISTORICAL_TOTAL_MS, 0L).coerceAtLeast(0L)

  override fun setHistoricalTotalMs(value: Long) {
    prefs.edit().putLong(KEY_HISTORICAL_TOTAL_MS, value.coerceAtLeast(0L)).apply()
  }

  override fun getPendingCheckpointMs(): Long =
    prefs.getLong(KEY_PENDING_CHECKPOINT_MS, 0L).coerceAtLeast(0L)

  override fun setPendingCheckpointMs(value: Long) {
    prefs.edit().putLong(KEY_PENDING_CHECKPOINT_MS, value.coerceAtLeast(0L)).apply()
  }

  override fun getPendingCheckpointId(): String? =
    prefs.getString(KEY_PENDING_CHECKPOINT_ID, null)

  override fun getLastCommittedCheckpointId(): String? =
    prefs.getString(KEY_LAST_COMMITTED_CHECKPOINT_ID, null)

  override fun getPeerTotalsMs(): Map<String, Long> {
    val raw = prefs.getString(KEY_PEER_TOTALS_JSON, null) ?: return emptyMap()
    return runCatching {
      json.decodeFromString<Map<String, Long>>(raw)
        .filter { (k, v) -> k.isNotBlank() && v >= 0L }
    }.getOrDefault(emptyMap())
  }

  override fun savePendingCheckpointAtomic(checkpointId: String, deltaMs: Long) {
    prefs.edit()
      .putString(KEY_PENDING_CHECKPOINT_ID, checkpointId)
      .putLong(KEY_PENDING_CHECKPOINT_MS, deltaMs.coerceAtLeast(0L))
      .apply()
  }

  override fun commitSegmentAtomic(
    checkpointId: String,
    newHistoricalTotalMs: Long,
    newPeerTotalsMs: Map<String, Long>,
  ) {
    val encodedPeers = runCatching {
      json.encodeToString(newPeerTotalsMs.filterValues { it >= 0L })
    }.getOrDefault("{}")
    prefs.edit()
      .putLong(KEY_HISTORICAL_TOTAL_MS, newHistoricalTotalMs.coerceAtLeast(0L))
      .putString(KEY_PEER_TOTALS_JSON, encodedPeers)
      .putString(KEY_LAST_COMMITTED_CHECKPOINT_ID, checkpointId)
      .putLong(KEY_PENDING_CHECKPOINT_MS, 0L)
      .remove(KEY_PENDING_CHECKPOINT_ID)
      .apply()
  }

  companion object {
    const val PREFS_NAME = "dande_together_hours"
    private const val KEY_HISTORICAL_TOTAL_MS = "historical_total_ms"
    private const val KEY_PENDING_CHECKPOINT_MS = "pending_checkpoint_ms"
    private const val KEY_PENDING_CHECKPOINT_ID = "pending_checkpoint_id"
    private const val KEY_LAST_COMMITTED_CHECKPOINT_ID = "last_committed_checkpoint_id"
    private const val KEY_PEER_TOTALS_JSON = "peer_totals_json"
  }
}

data class TogetherHoursSnapshot(
  val isHost: Boolean = false,
  val sessionId: String? = null,
  val activeSessionMs: Long = 0L,
  val historicalTotalMs: Long = 0L,
  val peerTotalsMs: Map<String, Long> = emptyMap(),
  val isAccumulating: Boolean = false,
) {
  val totalDisplayMs: Long
    get() = historicalTotalMs + activeSessionMs
}

/**
 * Monotonic-clock accumulator for device-local Listen Together hours.
 *
 * Rules:
 * - Accumulates ONLY when `isHost && connectedParticipantCount >= 2 && isPlaying`.
 * - Tracks both device-local host total and device-local per-peer totals (`peerTotalsMs`).
 *   Completely decoupled from Supabase playback history; does NOT sync across devices.
 * - Uses injectable monotonic clock (`SystemClock.elapsedRealtime()` in production).
 * - Uses atomic checkpoint IDs so crash recovery NEVER double-counts an already-committed segment.
 * - On host change:
 *   - Outgoing host commits its local delta, clears its active session, and stops accumulating.
 *   - Incoming new host starts a fresh [sessionId] at `0ms` using only this device's local total.
 */
class TogetherSessionAccumulator(
  private val store: TogetherHoursStore,
  private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
  private val sessionIdFactory: () -> String = { UUID.randomUUID().toString() },
  private val checkpointIdFactory: () -> String = { UUID.randomUUID().toString() },
) {
  private val lock = Any()

  @Volatile var onSegmentCommitted: ((checkpointId: String, deltaMs: Long, peers: Set<String>) -> Unit)? = null

  private var isHost: Boolean = false
  private var sessionId: String? = null
  private var connectedParticipantCount: Int = 0
  private var activePeerKeys: Set<String> = emptySet()
  private var isPlaying: Boolean = false

  private var historicalTotalMs: Long = 0L
  private val peerTotalsMs: MutableMap<String, Long> = linkedMapOf()
  private var activeSessionCommittedMs: Long = 0L
  private var runningSinceMonotonicMs: Long? = null

  init {
    synchronized(lock) {
      val savedTotal = store.getHistoricalTotalMs().coerceAtLeast(0L)
      peerTotalsMs.putAll(store.getPeerTotalsMs().filterValues { it >= 0L })

      val pending = store.getPendingCheckpointMs().coerceAtLeast(0L)
      val pendingId = store.getPendingCheckpointId()
      val lastCommittedId = store.getLastCommittedCheckpointId()

      // Commit any unfinalized checkpoint ONLY if its ID wasn't already committed (prevents double-count).
      val alreadyCommitted = pendingId != null && pendingId == lastCommittedId
      if (pending > 0L && !alreadyCommitted) {
        historicalTotalMs = savedTotal + pending
        store.commitSegmentAtomic(
          checkpointId = pendingId ?: checkpointIdFactory(),
          newHistoricalTotalMs = historicalTotalMs,
          newPeerTotalsMs = peerTotalsMs.toMap(),
        )
      } else {
        historicalTotalMs = savedTotal
        if (pending > 0L && alreadyCommitted) {
          store.setPendingCheckpointMs(0L)
        }
      }
    }
  }

  private fun shouldAccumulateLocked(): Boolean =
    isHost && connectedParticipantCount >= MIN_PARTICIPANTS_FOR_TOGETHER && isPlaying

  private fun flushActiveDeltaLocked(nowMs: Long): Long {
    val startMs = runningSinceMonotonicMs ?: return 0L
    // Protect against non-monotonic anomalies by clamping negative deltas to 0.
    val deltaMs = max(0L, nowMs - startMs)
    runningSinceMonotonicMs = nowMs
    return deltaMs
  }

  private fun commitDeltaToStoreLocked(
    deltaMs: Long,
    peersForSegment: Set<String>,
    keepRunning: Boolean,
  ) {
    if (deltaMs > 0L) {
      val cpId = checkpointIdFactory()
      historicalTotalMs += deltaMs
      activeSessionCommittedMs += deltaMs
      for (peerKey in peersForSegment) {
        if (peerKey.isNotBlank()) {
          peerTotalsMs[peerKey] = (peerTotalsMs[peerKey] ?: 0L) + deltaMs
        }
      }
      store.commitSegmentAtomic(
        checkpointId = cpId,
        newHistoricalTotalMs = historicalTotalMs,
        newPeerTotalsMs = peerTotalsMs.toMap(),
      )
      onSegmentCommitted?.invoke(cpId, deltaMs, peersForSegment)
    } else if (!keepRunning) {
      store.setPendingCheckpointMs(0L)
    }
    if (!keepRunning) {
      runningSinceMonotonicMs = null
    }
  }

  fun updateState(
    isHost: Boolean,
    connectedParticipantCount: Int,
    isPlaying: Boolean,
    connectedPeerKeys: Set<String> = emptySet(),
  ): TogetherHoursSnapshot = synchronized(lock) {
    val now = clockMs()
    val cleanPeers = connectedPeerKeys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val previousPeers = activePeerKeys
    val hostChanged = this.isHost != isHost

    if (hostChanged) {
      handleHostChangeLocked(
        nowIsHost = isHost,
        connectedCount = connectedParticipantCount,
        playing = isPlaying,
        newPeers = cleanPeers,
        nowMs = now,
      )
    } else {
      val wasAccumulating = runningSinceMonotonicMs != null
      val peersChanged = previousPeers != cleanPeers

      if (wasAccumulating && peersChanged) {
        // Flush time accrued with the previous peer set before switching to the new peer set.
        val delta = flushActiveDeltaLocked(now)
        commitDeltaToStoreLocked(delta, peersForSegment = previousPeers, keepRunning = true)
      }

      this.connectedParticipantCount = connectedParticipantCount.coerceAtLeast(0)
      this.activePeerKeys = cleanPeers
      this.isPlaying = isPlaying
      val shouldRun = shouldAccumulateLocked()

      if (wasAccumulating && !shouldRun) {
        val delta = flushActiveDeltaLocked(now)
        commitDeltaToStoreLocked(delta, peersForSegment = previousPeers, keepRunning = false)
      } else if (!wasAccumulating && shouldRun) {
        if (sessionId == null) {
          sessionId = sessionIdFactory()
          activeSessionCommittedMs = 0L
        }
        runningSinceMonotonicMs = now
      } else if (wasAccumulating && shouldRun) {
        val elapsedSinceBaseline = max(0L, now - (runningSinceMonotonicMs ?: now))
        if (elapsedSinceBaseline >= CHECKPOINT_INTERVAL_MS) {
          val delta = flushActiveDeltaLocked(now)
          commitDeltaToStoreLocked(delta, peersForSegment = cleanPeers, keepRunning = true)
        }
      }
    }

    buildSnapshotLocked(now)
  }

  fun onHostChange(
    nowIsHost: Boolean,
    connectedParticipantCount: Int,
    isPlaying: Boolean,
    connectedPeerKeys: Set<String> = emptySet(),
  ): TogetherHoursSnapshot = synchronized(lock) {
    val cleanPeers = connectedPeerKeys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val now = clockMs()
    handleHostChangeLocked(
      nowIsHost = nowIsHost,
      connectedCount = connectedParticipantCount,
      playing = isPlaying,
      newPeers = cleanPeers,
      nowMs = now,
    )
    buildSnapshotLocked(now)
  }

  private fun handleHostChangeLocked(
    nowIsHost: Boolean,
    connectedCount: Int,
    playing: Boolean,
    newPeers: Set<String>,
    nowMs: Long,
  ) {
    if (this.isHost && !nowIsHost) {
      // Outgoing host: finalize local delta for previous peers, clear active session, stop accumulating.
      val delta = flushActiveDeltaLocked(nowMs)
      commitDeltaToStoreLocked(delta, peersForSegment = activePeerKeys, keepRunning = false)
      this.isHost = false
      this.sessionId = null
      this.activeSessionCommittedMs = 0L
      this.connectedParticipantCount = connectedCount.coerceAtLeast(0)
      this.activePeerKeys = newPeers
      this.isPlaying = playing
    } else if (!this.isHost && nowIsHost) {
      // Incoming new host: start a fresh local session at 0ms using ONLY this device's local total.
      this.isHost = true
      this.sessionId = sessionIdFactory()
      this.activeSessionCommittedMs = 0L
      this.connectedParticipantCount = connectedCount.coerceAtLeast(0)
      this.activePeerKeys = newPeers
      this.isPlaying = playing
      this.runningSinceMonotonicMs = if (shouldAccumulateLocked()) nowMs else null
    } else {
      this.connectedParticipantCount = connectedCount.coerceAtLeast(0)
      this.activePeerKeys = newPeers
      this.isPlaying = playing
    }
  }

  /**
   * Periodic checkpoint (recommended every 30s while accumulating).
   * Persists the delta atomically with a unique checkpoint ID and resets the monotonic baseline.
   */
  fun checkpoint(): TogetherHoursSnapshot = synchronized(lock) {
    val now = clockMs()
    val startMs = runningSinceMonotonicMs
    if (startMs != null && shouldAccumulateLocked()) {
      val delta = max(0L, now - startMs)
      if (delta > 0L) {
        runningSinceMonotonicMs = now
        commitDeltaToStoreLocked(delta, peersForSegment = activePeerKeys, keepRunning = true)
      }
    }
    buildSnapshotLocked(now)
  }

  /**
   * Finalizes any active session segment (e.g., when leaving a room or cleaning up).
   */
  fun endSession(): TogetherHoursSnapshot = synchronized(lock) {
    val now = clockMs()
    val delta = flushActiveDeltaLocked(now)
    commitDeltaToStoreLocked(delta, peersForSegment = activePeerKeys, keepRunning = false)
    isHost = false
    sessionId = null
    activeSessionCommittedMs = 0L
    connectedParticipantCount = 0
    activePeerKeys = emptySet()
    isPlaying = false
    buildSnapshotLocked(now)
  }

  fun currentSnapshot(): TogetherHoursSnapshot = synchronized(lock) {
    buildSnapshotLocked(clockMs())
  }

  private fun buildSnapshotLocked(nowMs: Long): TogetherHoursSnapshot {
    val pendingRunningMs = runningSinceMonotonicMs?.let { max(0L, nowMs - it) } ?: 0L
    val livePeers = LinkedHashMap<String, Long>(peerTotalsMs)
    if (pendingRunningMs > 0L) {
      for (peerKey in activePeerKeys) {
        livePeers[peerKey] = (livePeers[peerKey] ?: 0L) + pendingRunningMs
      }
    }
    return TogetherHoursSnapshot(
      isHost = isHost,
      sessionId = sessionId,
      activeSessionMs = activeSessionCommittedMs + pendingRunningMs,
      historicalTotalMs = historicalTotalMs + pendingRunningMs,
      peerTotalsMs = livePeers,
      isAccumulating = runningSinceMonotonicMs != null,
    )
  }

  companion object {
    const val MIN_PARTICIPANTS_FOR_TOGETHER = 2
    const val CHECKPOINT_INTERVAL_MS = 30_000L

    fun formatDuration(ms: Long): String {
      val totalMinutes = (ms.coerceAtLeast(0L) / 60_000L)
      val hours = totalMinutes / 60L
      val minutes = totalMinutes % 60L
      return when {
        hours > 0L -> "${hours}h ${minutes}m"
        minutes > 0L -> "${minutes}m"
        else -> "<1m"
      }
    }
  }
}
