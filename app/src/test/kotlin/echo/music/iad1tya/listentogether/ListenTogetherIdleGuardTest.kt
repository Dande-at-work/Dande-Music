package echo.music.iad1tya.listentogether

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenTogetherIdleGuardTest {
  @Test
  fun disconnectsOnlyAfterFiveConsecutiveIdleMinutes() {
    val guard = ListenTogetherIdleGuard()
    val t0 = 10_000L

    assertFalse(guard.shouldDisconnect(inRoom = true, isPlaying = false, nowMs = t0))
    assertEquals(300_000L, guard.remainingMs(t0))

    assertFalse(guard.shouldDisconnect(inRoom = true, isPlaying = false, nowMs = t0 + 299_999L))
    assertEquals(1L, guard.remainingMs(t0 + 299_999L))

    assertTrue(guard.shouldDisconnect(inRoom = true, isPlaying = false, nowMs = t0 + 300_000L))
  }

  @Test
  fun resumingPlaybackResetsTimerCompletely() {
    val guard = ListenTogetherIdleGuard()
    val t0 = 1_000L

    assertFalse(guard.shouldDisconnect(inRoom = true, isPlaying = false, nowMs = t0))
    assertFalse(guard.shouldDisconnect(inRoom = true, isPlaying = false, nowMs = t0 + 290_000L))

    // Resume briefly -> timer clears
    assertFalse(guard.shouldDisconnect(inRoom = true, isPlaying = true, nowMs = t0 + 295_000L))
    assertNull(guard.remainingMs(t0 + 295_000L))

    // Pause again -> full 5 minutes required from new pause timestamp
    assertFalse(guard.shouldDisconnect(inRoom = true, isPlaying = false, nowMs = t0 + 300_000L))
    assertFalse(guard.shouldDisconnect(inRoom = true, isPlaying = false, nowMs = t0 + 599_999L))
    assertTrue(guard.shouldDisconnect(inRoom = true, isPlaying = false, nowMs = t0 + 600_000L))
  }

  @Test
  fun leavingRoomClearsTimer() {
    val guard = ListenTogetherIdleGuard()
    guard.onStateChanged(inRoom = true, isPlaying = false, nowMs = 0L)
    assertFalse(guard.shouldDisconnect(inRoom = false, isPlaying = false, nowMs = 999_999L))
    assertNull(guard.remainingMs(999_999L))
  }
}
