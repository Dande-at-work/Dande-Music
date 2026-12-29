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
  private var pendingCheckpointId: String? = null,
  private var lastCommittedCheckpointId: String? = null,
  private var peerTotalsMs: Map<String, Long> = emptyMap(),
) : TogetherHoursStore {
  override fun getHistoricalTotalMs(): Long = historicalTotalMs
  override fun setHistoricalTotalMs(value: Long) {
    historicalTotalMs = value
  }
  override fun getPendingCheckpointMs(): Long = pendingCheckpointMs
  override fun setPendingCheckpointMs(value: Long) {
    pendingCheckpointMs = value
  }
  override fun getPendingCheckpointId(): String? = pendingCheckpointId
  override fun getLastCommittedCheckpointId(): String? = lastCommittedCheckpointId
  override fun getPeerTotalsMs(): Map<String, Long> = peerTotalsMs

  override fun savePendingCheckpointAtomic(checkpointId: String, deltaMs: Long) {
    pendingCheckpointId = checkpointId
    pendingCheckpointMs = deltaMs
  }

  override fun commitSegmentAtomic(
    checkpointId: String,
    newHistoricalTotalMs: Long,
    newPeerTotalsMs: Map<String, Long>,
  ) {
    historicalTotalMs = newHistoricalTotalMs
    peerTotalsMs = newPeerTotalsMs
    lastCommittedCheckpointId = checkpointId
    pendingCheckpointMs = 0L
    pendingCheckpointId = null
  }
}

class TogetherSessionAccumulatorTest {

  @Test
  fun countsOnlyWhenHostWithAtLeastTwoParticipantsAndPlaying() {
    var now = 1_000L
    val store = InMemoryTogetherHoursStore()
    val acc = TogetherSessionAccumulator(store = store, clockMs = { now }, sessionIdFactory = { "s1" })

    var snap = acc.updateState(isHost = true, connectedParticipantCount = 1, isPlaying = true)
    assertFalse(snap.isAccumulating)
    now += 60_000L
    assertEquals(0L, acc.currentSnapshot().historicalTotalMs)

    snap = acc.updateState(isHost = true, connectedParticipantCount = 2, isPlaying = false, connectedPeerKeys = setOf("asha"))
    assertFalse(snap.isAccumulating)
    now += 60_000L
    assertEquals(0L, acc.currentSnapshot().historicalTotalMs)

    snap = acc.updateState(isHost = true, connectedParticipantCount = 2, isPlaying = true, connectedPeerKeys = setOf("asha"))
    assertTrue(snap.isAccumulating)
    assertEquals("s1", snap.sessionId)
    now += 45_000L
    snap = acc.updateState(isHost = true, connectedParticipantCount = 2, isPlaying = false, connectedPeerKeys = setOf("asha"))
    assertFalse(snap.isAccumulating)
    assertEquals(45_000L, store.getHistoricalTotalMs())
    assertEquals(45_000L, snap.activeSessionMs)
    assertEquals(45_000L, store.getPeerTotalsMs()["asha"])
  }

  @Test
  fun tracksLocalPerPeerTotalsIndependentlyWhenPeersJoinAndLeave() {
    var now = 1_000L
    val store = InMemoryTogetherHoursStore()
    val acc = TogetherSessionAccumulator(store = store, clockMs = { now })

    // 20s with Asha only
    acc.updateState(isHost = true, connectedParticipantCount = 2, isPlaying = true, connectedPeerKeys = setOf("asha"))
    now += 20_000L

    // Ravi joins -> 30s with both Asha and Ravi
    acc.updateState(isHost = true, connectedParticipantCount = 3, isPlaying = true, connectedPeerKeys = setOf("asha", "ravi"))
    now += 30_000L

    // Asha leaves -> 10s with Ravi only
    acc.updateState(isHost = true, connectedParticipantCount = 2, isPlaying = true, connectedPeerKeys = setOf("ravi"))
    now += 10_000L

    val ended = acc.endSession()
    assertEquals(60_000L, ended.historicalTotalMs)
    assertEquals(50_000L, store.getPeerTotalsMs()["asha"])
    assertEquals(40_000L, store.getPeerTotalsMs()["ravi"])
  }

  @Test
  fun outgoingHostCommitsLocalDeltaAndStopsCounting() {
    var now = 5_000L
    val store = InMemoryTogetherHoursStore(historicalTotalMs = 120_000L)
    val acc = TogetherSessionAccumulator(store = store, clockMs = { now }, sessionIdFactory = { "host-s1" })

    acc.updateState(isHost = true, connectedParticipantCount = 3, isPlaying = true, connectedPeerKeys = setOf("asha", "ravi"))
    now += 25_000L

    val afterTransfer = acc.onHostChange(nowIsHost = false, connectedParticipantCount = 3, isPlaying = true)
    assertFalse(afterTransfer.isHost)
    assertFalse(afterTransfer.isAccumulating)
    assertNull(afterTransfer.sessionId)
    assertEquals(0L, afterTransfer.activeSessionMs)
    assertEquals(145_000L, store.getHistoricalTotalMs())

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

    val guestSnap = acc.updateState(isHost = false, connectedParticipantCount = 2, isPlaying = true)
    assertFalse(guestSnap.isAccumulating)
    now += 60_000L
    assertEquals(300_000L, store.getHistoricalTotalMs())

    val newHostSnap = acc.onHostChange(nowIsHost = true, connectedParticipantCount = 2, isPlaying = true, connectedPeerKeys = setOf("meera"))
    assertTrue(newHostSnap.isHost)
    assertTrue(newHostSnap.isAccumulating)
    assertEquals("s-1", newHostSnap.sessionId)
    assertEquals(0L, newHostSnap.activeSessionMs)
    assertEquals(300_000L, newHostSnap.historicalTotalMs)

    now += 15_000L
    val secondCheck = acc.checkpoint()
    assertEquals(15_000L, secondCheck.activeSessionMs)
    assertEquals(315_000L, store.getHistoricalTotalMs())

    acc.onHostChange(nowIsHost = false, connectedParticipantCount = 2, isPlaying = true)
    val regained = acc.onHostChange(nowIsHost = true, connectedParticipantCount = 2, isPlaying = true, connectedPeerKeys = setOf("meera"))
    assertNotEquals("s-1", regained.sessionId)
    assertEquals(0L, regained.activeSessionMs)
  }

  @Test
  fun crashRecoveryCommitsUncommittedCheckpointAndDeduplicatesAlreadyCommittedId() {
    // Uncommitted pending checkpoint -> recovered cleanly without wall-clock subtraction.
    val uncommittedStore =
      InMemoryTogetherHoursStore(
        historicalTotalMs = 60_000L,
        pendingCheckpointMs = 30_000L,
        pendingCheckpointId = "cp-2",
        lastCommittedCheckpointId = "cp-1",
      )
    val recovered = TogetherSessionAccumulator(store = uncommittedStore, clockMs = { 500L })
    assertEquals(90_000L, uncommittedStore.getHistoricalTotalMs())
    assertEquals(0L, uncommittedStore.getPendingCheckpointMs())
    assertEquals("cp-2", uncommittedStore.getLastCommittedCheckpointId())
    assertEquals(90_000L, recovered.currentSnapshot().historicalTotalMs)

    // Already-committed checkpoint left pending after crash -> MUST NOT double-count.
    val dupStore =
      InMemoryTogetherHoursStore(
        historicalTotalMs = 90_000L,
        pendingCheckpointMs = 30_000L,
        pendingCheckpointId = "cp-2",
        lastCommittedCheckpointId = "cp-2",
      )
    val deduped = TogetherSessionAccumulator(store = dupStore, clockMs = { 100L })
    assertEquals(90_000L, dupStore.getHistoricalTotalMs())
    assertEquals(0L, dupStore.getPendingCheckpointMs())
    assertEquals(90_000L, deduped.currentSnapshot().historicalTotalMs)
  }

  @Test
  fun negativeMonotonicDeltaIsClampedToZero() {
    var now = 50_000L
    val store = InMemoryTogetherHoursStore()
    val acc = TogetherSessionAccumulator(store = store, clockMs = { now })

    acc.updateState(isHost = true, connectedParticipantCount = 2, isPlaying = true, connectedPeerKeys = setOf("asha"))
    now = 10_000L
    val snap = acc.checkpoint()
    assertEquals(0L, snap.activeSessionMs)
    assertEquals(0L, store.getHistoricalTotalMs())
  }
}
