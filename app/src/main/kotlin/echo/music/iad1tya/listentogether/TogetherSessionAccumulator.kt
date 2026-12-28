package echo.music.iad1tya.listentogether

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import java.util.UUID
import kotlin.math.max

/**
 * Persisted local-only state for Together Hours.
 *
 * IMPORTANT: Historical totals live strictly on this host device in SharedPreferences.
 * There is no cross-device transfer or synchronization of historical totals.
 */
interface TogetherHoursStore {
  fun getHistoricalTotalMs(): Long
  fun setHistoricalTotalMs(value: Long)
  fun getPendingCheckpointMs(): Long
  fun setPendingCheckpointMs(value: Long)
}

/**
 * Android [SharedPreferences] implementation for [TogetherHoursStore].
 */
class SharedPreferencesTogetherHoursStore(
  context: Context,
  prefsName: String = PREFS_NAME,
) : TogetherHoursStore {
  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

  override fun getHistoricalTotalMs(): Long = prefs.getLong(KEY_HISTORICAL_TOTAL_MS, 0L).coerceAtLeast(0L)

  override fun setHistoricalTotalMs(value: Long) {
    prefs.edit().putLong(KEY_HISTORICAL_TOTAL_MS, value.coerceAtLeast(0L)).apply()
  }

  override fun getPendingCheckpointMs(): Long = prefs.getLong(KEY_PENDING_CHECKPOINT_MS, 0L).coerceAtLeast(0L)

  override fun setPendingCheckpointMs(value: Long) {
    prefs.edit().putLong(KEY_PENDING_CHECKPOINT_MS, value.coerceAtLeast(0L)).apply()
  }

  companion object {
    const val PREFS_NAME = "dande_together_hours"
    private const val KEY_HISTORICAL_TOTAL_MS = "historical_total_ms"
    private const val KEY_PENDING_CHECKPOINT_MS = "pending_checkpoint_ms"
  }
}

data class TogetherHoursSnapshot(
  val isHost: Boolean = false,
  val sessionId: String? = null,
  val activeSessionMs: Long = 0L,
  val historicalTotalMs: Long = 0L,
  val isAccumulating: Boolean = false,
) {
  val totalDisplayMs: Long
    get() = historicalTotalMs + activeSessionMs
}

/**
 * Monotonic-clock accumulator for host-local Together Hours.
 *
 * Rules:
 * - Accumulates ONLY when `isHost && connectedParticipantCount >= 2 && isPlaying`.
 * - Uses injectable monotonic clock (`SystemClock.elapsedRealtime()` in production).
 * - Checkpoints every [CHECKPOINT_INTERVAL_MS] (30s) and on every pause, participant drop `< 2`,
 *   or host change, resetting the baseline to the current monotonic reading.
 * - On startup recovery, any unfinalized `pendingCheckpointMs` is committed directly to
 *   `historicalTotalMs` without subtracting wall-clock time across reboot/process death.
 * - On host change:
 *   - Outgoing host commits its local delta, clears its active session, and stops accumulating.
 *   - Incoming new host starts a fresh [sessionId] at `0ms` using only this device's local total.
 */
class TogetherSessionAccumulator(
  private val store: TogetherHoursStore,
  private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
  private val sessionIdFactory: () -> String = { UUID.randomUUID().toString() },
) {
  private val lock = Any()

  private var isHost: Boolean = false
  private var sessionId: String? = null
  private var connectedParticipantCount: Int = 0
  private var isPlaying: Boolean = false

  private var historicalTotalMs: Long = 0L
  private var activeSessionCommittedMs: Long = 0L
  private var runningSinceMonotonicMs: Long? = null

  init {
    synchronized(lock) {
      val savedTotal = store.getHistoricalTotalMs().coerceAtLeast(0L)
      val pending = store.getPendingCheckpointMs().coerceAtLeast(0L)
      // Commit any unfinalized checkpoint directly without subtracting wall-clock time.
      historicalTotalMs = savedTotal + pending
      if (pending > 0L) {
        store.setHistoricalTotalMs(historicalTotalMs)
        store.setPendingCheckpointMs(0L)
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

  private fun commitDeltaToStoreLocked(deltaMs: Long, keepRunning: Boolean) {
    if (deltaMs > 0L) {
      historicalTotalMs += deltaMs
      activeSessionCommittedMs += deltaMs
      store.setHistoricalTotalMs(historicalTotalMs)
    }
    store.setPendingCheckpointMs(0L)
    if (!keepRunning) {
      runningSinceMonotonicMs = null
    }
  }

  fun updateState(
    isHost: Boolean,
    connectedParticipantCount: Int,
    isPlaying: Boolean,
  ): TogetherHoursSnapshot = synchronized(lock) {
    val now = clockMs()
    val hostChanged = this.isHost != isHost

    if (hostChanged) {
      handleHostChangeLocked(nowIsHost = isHost, connectedCount = connectedParticipantCount, playing = isPlaying, nowMs = now)
    } else {
      val wasAccumulating = runningSinceMonotonicMs != null
      this.connectedParticipantCount = connectedParticipantCount.coerceAtLeast(0)
      this.isPlaying = isPlaying
      val shouldRun = shouldAccumulateLocked()

      if (wasAccumulating && !shouldRun) {
        val delta = flushActiveDeltaLocked(now)
        commitDeltaToStoreLocked(delta, keepRunning = false)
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
          commitDeltaToStoreLocked(delta, keepRunning = true)
        }
      }
    }

    buildSnapshotLocked(now)
  }

  fun onHostChange(
    nowIsHost: Boolean,
    connectedParticipantCount: Int,
    isPlaying: Boolean,
  ): TogetherHoursSnapshot = synchronized(lock) {
    handleHostChangeLocked(
      nowIsHost = nowIsHost,
      connectedCount = connectedParticipantCount,
      playing = isPlaying,
      nowMs = clockMs(),
    )
    buildSnapshotLocked(clockMs())
  }

  private fun handleHostChangeLocked(
    nowIsHost: Boolean,
    connectedCount: Int,
    playing: Boolean,
    nowMs: Long,
  ) {
    if (this.isHost && !nowIsHost) {
      // Outgoing host: finalize local delta, clear active session, and stop accumulating.
      val delta = flushActiveDeltaLocked(nowMs)
      commitDeltaToStoreLocked(delta, keepRunning = false)
      this.isHost = false
      this.sessionId = null
      this.activeSessionCommittedMs = 0L
      this.connectedParticipantCount = connectedCount.coerceAtLeast(0)
      this.isPlaying = playing
    } else if (!this.isHost && nowIsHost) {
      // Incoming new host: start a fresh local session at 0ms using ONLY this device's local total.
      this.isHost = true
      this.sessionId = sessionIdFactory()
      this.activeSessionCommittedMs = 0L
      this.connectedParticipantCount = connectedCount.coerceAtLeast(0)
      this.isPlaying = playing
      this.runningSinceMonotonicMs = if (shouldAccumulateLocked()) nowMs else null
    } else {
      this.connectedParticipantCount = connectedCount.coerceAtLeast(0)
      this.isPlaying = playing
    }
  }

  /**
   * Periodic checkpoint (recommended every 30s while accumulating).
   * Persists the delta since the last baseline to [TogetherHoursStore] and resets the baseline.
   */
  fun checkpoint(): TogetherHoursSnapshot = synchronized(lock) {
    val now = clockMs()
    val startMs = runningSinceMonotonicMs
    if (startMs != null && shouldAccumulateLocked()) {
      val delta = max(0L, now - startMs)
      if (delta > 0L) {
        runningSinceMonotonicMs = now
        activeSessionCommittedMs += delta
        // Persist in pending checkpoint first, then fold into historical total.
        store.setPendingCheckpointMs(delta)
        historicalTotalMs += delta
        store.setHistoricalTotalMs(historicalTotalMs)
        store.setPendingCheckpointMs(0L)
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
    commitDeltaToStoreLocked(delta, keepRunning = false)
    isHost = false
    sessionId = null
    activeSessionCommittedMs = 0L
    connectedParticipantCount = 0
    isPlaying = false
    buildSnapshotLocked(now)
  }

  fun currentSnapshot(): TogetherHoursSnapshot = synchronized(lock) {
    buildSnapshotLocked(clockMs())
  }

  private fun buildSnapshotLocked(nowMs: Long): TogetherHoursSnapshot {
    val pendingRunningMs = runningSinceMonotonicMs?.let { max(0L, nowMs - it) } ?: 0L
    return TogetherHoursSnapshot(
      isHost = isHost,
      sessionId = sessionId,
      activeSessionMs = activeSessionCommittedMs + pendingRunningMs,
      historicalTotalMs = historicalTotalMs + pendingRunningMs,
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
