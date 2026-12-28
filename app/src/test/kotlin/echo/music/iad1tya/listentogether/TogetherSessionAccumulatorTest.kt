package echo.music.iad1tya.listentogether

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryTogetherHoursStore(
  private var historicalTotalMs: Long = 0L,
  private var pendingCheckpointMs: Long = 0L,
) : TogetherHoursStore {
  override fun getHistoricalTotalMs(): Long = historicalTotalMs
  override fun setHistoricalTotalMs(value: Long) {
    historicalTotalMs = value
  }
  override fun getPendingCheckpointMs(): Long = pendingCheckpointMs
  override fun setPendingCheckpointMs(value: Long) {
    pendingCheckpointMs = value
  }
}

class TogetherSessionAccumulatorTest {

  @Test
  fun countsOnlyWhenHostWithAtLeastTwoParticipantsAndPlaying() {
    var now = 1_000L
    val store = InMemoryTogetherHoursStore()
    val acc = TogetherSessionAccumulator(store = store, clockMs = { now }, sessionIdFactory = { "s1" })

    // Solo host playing -> does not accumulate
    var snap = acc.updateState(isHost = true, connectedParticipantCount = 1, isPlaying = true)
    assertFalse(snap.isAccumulating)
    now += 60_000L
    assertEquals(0L, acc.currentSnapshot().historicalTotalMs)

    // Guest joins while paused -> does not accumulate
    snap = acc.updateState(isHost = true, connectedParticipantCount = 2, isPlaying = false)
    assertFalse(snap.isAccumulating)
    now += 60_000L
    assertEquals(0L, acc.currentSnapshot().historicalTotalMs)

    // Playback starts -> accumulates
    snap = acc.updateState(isHost = true, connectedParticipantCount = 2, isPlaying = true)
    assertTrue(snap.isAccumulating)
    assertEquals("s1", snap.sessionId)
    now += 45_000L
    snap = acc.updateState(isHost = true, connectedParticipantCount = 2, isPlaying = false)
    assertFalse(snap.isAccumulating)
    assertEquals(45_000L, store.getHistoricalTotalMs())
    assertEquals(45_000L, snap.activeSessionMs)
  }

  @Test
  fun outgoingHostCommitsLocalDeltaAndStopsCounting() {
    var now = 5_000L
    val store = InMemoryTogetherHoursStore(historicalTotalMs = 120_000L)
    val acc = TogetherSessionAccumulator(store = store, clockMs = { now }, sessionIdFactory = { "host-s1" })

    acc.updateState(isHost = true, connectedParticipantCount = 3, isPlaying = true)
    now += 25_000L

    val afterTransfer = acc.onHostChange(nowIsHost = false, connectedParticipantCount = 3, isPlaying = true)
    assertFalse(afterTransfer.isHost)
    assertFalse(afterTransfer.isAccumulating)
    assertNull(afterTransfer.sessionId)
    assertEquals(0L, afterTransfer.activeSessionMs)
    assertEquals(145_000L, store.getHistoricalTotalMs())

    // Further time passes while no longer host -> must not count
    now += 120_000L
    assertEquals(145_000L, acc.currentSnapshot().historicalTotalMs)
  }

  @Test
  fun incomingNewHostStartsFreshSessionAtZeroUsingOwnLocalTotal() {
    var now = 10_000L
    var seq = 0
    val store = InMemoryTogetherHoursStore(historicalTotalMs = 300_000L)
    val acc = TogetherSessionAccumulator(
      store = store,
      clockMs = { now },
      sessionIdFactory = { "s-${++seq}" },
    )

    // Initially a guest
    val guestSnap = acc.updateState(isHost = false, connectedParticipantCount = 2, isPlaying = true)
    assertFalse(guestSnap.isAccumulating)
    now += 60_000L
    assertEquals(300_000L, store.getHistoricalTotalMs())

    // Promoted to host -> fresh sessionId starting at 0ms, preserving ONLY this device's local total
    val newHostSnap = acc.onHostChange(nowIsHost = true, connectedParticipantCount = 2, isPlaying = true)
    assertTrue(newHostSnap.isHost)
    assertTrue(newHostSnap.isAccumulating)
    assertEquals("s-1", newHostSnap.sessionId)
    assertEquals(0L, newHostSnap.activeSessionMs)
    assertEquals(300_000L, newHostSnap.historicalTotalMs)

    now += 15_000L
    val secondCheck = acc.checkpoint()
    assertEquals(15_000L, secondCheck.activeSessionMs)
    assertEquals(315_000L, store.getHistoricalTotalMs())

    // Lose and regain host -> distinct new sessionId
    acc.onHostChange(nowIsHost = false, connectedParticipantCount = 2, isPlaying = true)
    val regained = acc.onHostChange(nowIsHost = true, connectedParticipantCount = 2, isPlaying = true)
    assertNotEquals("s-1", regained.sessionId)
    assertEquals(0L, regained.activeSessionMs)
  }

  @Test
  fun crashRecoveryCommitsCheckpointDeltaWithoutWallClockSubtraction() {
    // Simulate a process crash after a 30s checkpoint was left pending in SharedPreferences.
    val store = InMemoryTogetherHoursStore(historicalTotalMs = 60_000L, pendingCheckpointMs = 30_000L)
    // Monotonic clock reset to 500ms after device reboot.
    val recovered = TogetherSessionAccumulator(store = store, clockMs = { 500L })

    assertEquals(90_000L, store.getHistoricalTotalMs())
    assertEquals(0L, store.getPendingCheckpointMs())
    assertEquals(90_000L, recovered.currentSnapshot().historicalTotalMs)
  }

  @Test
  fun negativeMonotonicDeltaIsClampedToZero() {
    var now = 50_000L
    val store = InMemoryTogetherHoursStore()
    val acc = TogetherSessionAccumulator(store = store, clockMs = { now })

    acc.updateState(isHost = true, connectedParticipantCount = 2, isPlaying = true)
    now = 10_000L // Simulate anomalous backward jump
    val snap = acc.checkpoint()
    assertEquals(0L, snap.activeSessionMs)
    assertEquals(0L, store.getHistoricalTotalMs())
  }
}
