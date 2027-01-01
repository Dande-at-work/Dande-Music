package echo.music.iad1tya.listentogether

/**
 * Pure monotonic-clock idle guard for Listen Together rooms.
 *
 * Triggers auto-disconnect only after playback stays inactive for [timeoutMs]
 * consecutive milliseconds while connected to a room.
 */
class ListenTogetherIdleGuard(
  val timeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
) {
  private var idleSinceMs: Long? = null

  fun onStateChanged(inRoom: Boolean, isPlaying: Boolean, nowMs: Long) {
    if (!inRoom || isPlaying) {
      idleSinceMs = null
      return
    }
    if (idleSinceMs == null) {
      idleSinceMs = nowMs
    }
  }

  fun shouldDisconnect(inRoom: Boolean, isPlaying: Boolean, nowMs: Long): Boolean {
    if (!inRoom || isPlaying) {
      idleSinceMs = null
      return false
    }
    val started = idleSinceMs ?: run {
      idleSinceMs = nowMs
      return false
    }
    val elapsed = nowMs - started
    return elapsed >= timeoutMs
  }

  fun remainingMs(nowMs: Long): Long? {
    val started = idleSinceMs ?: return null
    return (timeoutMs - (nowMs - started)).coerceAtLeast(0L)
  }

  fun reset() {
    idleSinceMs = null
  }

  companion object {
    const val DEFAULT_IDLE_TIMEOUT_MS = 5L * 60L * 1_000L
  }
}
