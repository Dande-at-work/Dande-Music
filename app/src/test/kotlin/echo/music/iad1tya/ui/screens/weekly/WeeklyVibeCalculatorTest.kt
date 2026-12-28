package echo.music.iad1tya.ui.screens.weekly

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeeklyVibeCalculatorTest {

  private fun ev(
    songId: String,
    title: String,
    dt: LocalDateTime,
    playTimeMs: Long,
  ) =
    WeeklyEventRecord(
      songId = songId,
      title = title,
      artist = "Artist $songId",
      thumbnailUrl = null,
      timestamp = dt,
      playTimeMs = playTimeMs,
    )

  @Test
  fun previousCompletedWeekBounds_usesHalfOpenSevenDayWindow() {
    val today = LocalDate.of(2026, 12, 28)
    val bounds = WeeklyVibeCalculator.previousCompletedWeekBounds(today)

    assertEquals(LocalDate.of(2026, 12, 21), bounds.startDate)
    assertEquals(LocalDate.of(2026, 12, 28), bounds.endDateExclusive)
    assertEquals(
      LocalDateTime.of(2026, 12, 21, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
      bounds.startMs,
    )
    assertEquals(
      LocalDateTime.of(2026, 12, 28, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
      bounds.endMsExclusive,
    )
    assertEquals(bounds.endMsExclusive - 1L, bounds.closedToMs)
    assertEquals(bounds.startMs - 1L, bounds.strictFromMs)
  }

  @Test
  fun buildDailyBuckets_groupsExactlySevenDaysAndExcludesOutOfRangeEvents() {
    val bounds = WeeklyVibeCalculator.previousCompletedWeekBounds(LocalDate.of(2026, 12, 28))
    val events =
      listOf(
        // Before window — excluded
        ev("old", "Old", LocalDateTime.of(2026, 12, 20, 23, 59), 90_000L),
        // Inside window (start boundary included)
        ev("s1", "One", LocalDateTime.of(2026, 12, 21, 0, 0), 60_000L),
        ev("s1", "One", LocalDateTime.of(2026, 12, 21, 14, 0), 120_000L),
        ev("s2", "Two", LocalDateTime.of(2026, 12, 24, 21, 30), 180_000L),
        // At exclusive end boundary — excluded
        ev("today", "Today", LocalDateTime.of(2026, 12, 28, 0, 0), 300_000L),
      )

    val buckets = WeeklyVibeCalculator.buildDailyBuckets(bounds, events, Locale.US)

    assertEquals(7, buckets.size)
    assertEquals(LocalDate.of(2026, 12, 21), buckets.first().date)
    assertEquals(180_000L, buckets[0].playTimeMs)
    assertEquals(0L, buckets[1].playTimeMs)
    assertEquals(180_000L, buckets[3].playTimeMs)
    assertEquals(LocalDate.of(2026, 12, 27), buckets.last().date)
    assertEquals(0L, buckets.last().playTimeMs)
  }

  @Test
  fun findMostReplayed_aggregatesPlayTimeBySongId() {
    val events =
      listOf(
        ev("a", "Track A", LocalDateTime.of(2026, 12, 22, 10, 0), 100_000L),
        ev("b", "Track B", LocalDateTime.of(2026, 12, 22, 11, 0), 180_000L),
        ev("a", "Track A", LocalDateTime.of(2026, 12, 23, 10, 0), 120_000L),
      )

    val top = WeeklyVibeCalculator.findMostReplayed(events)

    assertNotNull(top)
    assertEquals("a", top!!.songId)
    assertEquals(220_000L, top.playTimeMs)
    assertEquals(2, top.playCount)
  }

  @Test
  fun findDiscoveryTrack_requiresFirstEverEventInsideWindow() {
    val bounds = WeeklyVibeCalculator.previousCompletedWeekBounds(LocalDate.of(2026, 12, 28))
    val events =
      listOf(
        ev("repeat", "Repeat Hit", LocalDateTime.of(2026, 12, 22, 9, 0), 500_000L),
        ev("new1", "Fresh Gem", LocalDateTime.of(2026, 12, 23, 20, 0), 210_000L),
        ev("new2", "Second Gem", LocalDateTime.of(2026, 12, 25, 22, 0), 90_000L),
      )
    val lifetimeFirst =
      mapOf(
        // Played months earlier — NOT a discovery
        "repeat" to LocalDateTime.of(2026, 8, 1, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
        // First ever play inside window — QUALIFIES
        "new1" to LocalDateTime.of(2026, 12, 23, 20, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
        // At exact startMs — QUALIFIES (half-open lower bound is inclusive)
        "new2" to bounds.startMs,
      )

    val discovery = WeeklyVibeCalculator.findDiscoveryTrack(bounds, events, lifetimeFirst)

    assertNotNull(discovery)
    assertEquals("new1", discovery!!.songId)
    assertEquals("Fresh Gem", discovery.title)
  }

  @Test
  fun findDiscoveryTrack_returnsNullWhenAllTracksAreOldOrHistoryEmpty() {
    val bounds = WeeklyVibeCalculator.previousCompletedWeekBounds(LocalDate.of(2026, 12, 28))
    assertNull(WeeklyVibeCalculator.findDiscoveryTrack(bounds, emptyList(), emptyMap()))

    val events = listOf(ev("old", "Old Song", LocalDateTime.of(2026, 12, 22, 10, 0), 120_000L))
    val lifetime = mapOf("old" to bounds.startMs - 1L)
    assertNull(WeeklyVibeCalculator.findDiscoveryTrack(bounds, events, lifetime))

    val emptyData =
      WeeklyVibeData(
        bounds = bounds,
        totalPlayTimeMs = 0L,
        uniqueSongs = 0,
        uniqueArtists = 0,
        topSongs = emptyList(),
        topArtists = emptyList(),
        dailyBuckets = WeeklyVibeCalculator.buildDailyBuckets(bounds, emptyList()),
        mostReplayedTrack = null,
        discoveryTrack = null,
      )
    assertTrue(emptyData.isEmpty)
  }

  @Test
  fun formatListenDuration_formatsMinutesAndHoursCleanly() {
    assertEquals("0m", WeeklyVibeCalculator.formatListenDuration(0L))
    assertEquals("0m", WeeklyVibeCalculator.formatListenDuration(45_000L))
    assertEquals("12m", WeeklyVibeCalculator.formatListenDuration(12 * 60_000L))
    assertEquals("2h", WeeklyVibeCalculator.formatListenDuration(120 * 60_000L))
    assertEquals("2h 15m", WeeklyVibeCalculator.formatListenDuration(135 * 60_000L))
  }
}
