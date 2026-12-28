package echo.music.iad1tya.ui.screens.weekly

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

data class WeeklyWeekBounds(
  val startDate: LocalDate,
  val endDateExclusive: LocalDate,
  val startMs: Long,
  val endMsExclusive: Long,
) {
  /** Closed upper bound for Room queries using `timestamp >= :from AND timestamp <= :to`. */
  val closedToMs: Long
    get() = endMsExclusive - 1L

  /** Exclusive lower bound for Room queries using `timestamp > :from AND timestamp <= :to`. */
  val strictFromMs: Long
    get() = startMs - 1L

  val dateRangeLabel: String
    get() {
      val fmt = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
      return "${startDate.format(fmt)} – ${endDateExclusive.minusDays(1).format(fmt)}"
    }
}

data class WeeklyEventRecord(
  val songId: String,
  val title: String,
  val artist: String,
  val thumbnailUrl: String?,
  val timestamp: LocalDateTime,
  val playTimeMs: Long,
)

data class WeeklyTrackSummary(
  val songId: String,
  val title: String,
  val artist: String,
  val thumbnailUrl: String?,
  val playTimeMs: Long,
  val playCount: Int = 1,
)

data class WeeklyArtistSummary(
  val artistId: String,
  val name: String,
  val thumbnailUrl: String?,
  val playTimeMs: Long,
)

data class DailyListenBucket(
  val date: LocalDate,
  val dayLabel: String,
  val playTimeMs: Long,
)

data class WeeklyVibeData(
  val bounds: WeeklyWeekBounds,
  val totalPlayTimeMs: Long,
  val uniqueSongs: Int,
  val uniqueArtists: Int,
  val topSongs: List<WeeklyTrackSummary>,
  val topArtists: List<WeeklyArtistSummary>,
  val dailyBuckets: List<DailyListenBucket>,
  val mostReplayedTrack: WeeklyTrackSummary?,
  val discoveryTrack: WeeklyTrackSummary?,
) {
  val isEmpty: Boolean
    get() = totalPlayTimeMs <= 0L && topSongs.isEmpty() && dailyBuckets.all { it.playTimeMs <= 0L }
}

sealed interface WeeklyVibeUiState {
  data object Loading : WeeklyVibeUiState
  data class Ready(val data: WeeklyVibeData) : WeeklyVibeUiState
}

/**
 * Pure calculator helpers for Weekly Vibe Receipt.
 *
 * Room's [echo.music.iad1tya.db.Converters] stores local wall-clock [LocalDateTime] values
 * using [ZoneOffset.UTC], so bounds are encoded with [ZoneOffset.UTC] to align exactly with
 * inserted `Event.timestamp` rows in the user's local calendar week.
 */
object WeeklyVibeCalculator {

  /** Previous completed 7 local calendar days: `[today - 7 days 00:00, today 00:00)`. */
  fun previousCompletedWeekBounds(today: LocalDate): WeeklyWeekBounds {
    val startDate = today.minusDays(7)
    val startMs = startDate.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    val endMsExclusive = today.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    return WeeklyWeekBounds(
      startDate = startDate,
      endDateExclusive = today,
      startMs = startMs,
      endMsExclusive = endMsExclusive,
    )
  }

  /** Groups events inside `[startDate, endDateExclusive)` into 7 ordered daily buckets. */
  fun buildDailyBuckets(
    bounds: WeeklyWeekBounds,
    events: List<WeeklyEventRecord>,
    locale: Locale = Locale.getDefault(),
  ): List<DailyListenBucket> {
    val totalsByDate = mutableMapOf<LocalDate, Long>()
    events.forEach { ev ->
      val date = ev.timestamp.toLocalDate()
      if (!date.isBefore(bounds.startDate) && date.isBefore(bounds.endDateExclusive)) {
        val safePlay = ev.playTimeMs.coerceAtLeast(0L)
        totalsByDate[date] = (totalsByDate[date] ?: 0L) + safePlay
      }
    }
    return (0L until 7L).map { offset ->
      val d = bounds.startDate.plusDays(offset)
      DailyListenBucket(
        date = d,
        dayLabel = d.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).take(3).uppercase(locale),
        playTimeMs = totalsByDate[d] ?: 0L,
      )
    }
  }

  /**
   * Returns the track with the highest aggregated `playTime` within `[start, end)`.
   * Breaks ties deterministically by play count then songId.
   */
  fun findMostReplayed(events: List<WeeklyEventRecord>): WeeklyTrackSummary? {
    if (events.isEmpty()) return null
    val grouped =
      events
        .groupBy { it.songId }
        .map { (songId, list) ->
          val sample = list.first()
          WeeklyTrackSummary(
            songId = songId,
            title = sample.title,
            artist = sample.artist,
            thumbnailUrl = sample.thumbnailUrl,
            playTimeMs = list.sumOf { it.playTimeMs.coerceAtLeast(0L) },
            playCount = list.size,
          )
        }
    return grouped.maxWithOrNull(
      compareBy<WeeklyTrackSummary> { it.playTimeMs }
        .thenBy { it.playCount }
        .thenByDescending { it.songId },
    )
  }

  /**
   * Selects one discovery track: a track played in `[start, end)` whose **first-ever**
   * `Event` timestamp in Room (`lifetimeFirstPlayedMs`) occurred within `[start, end)`.
   * Picks the discovery track with the highest weekly playTime; returns null if none qualify.
   */
  fun findDiscoveryTrack(
    bounds: WeeklyWeekBounds,
    weekEvents: List<WeeklyEventRecord>,
    lifetimeFirstPlayedMs: Map<String, Long>,
  ): WeeklyTrackSummary? {
    if (weekEvents.isEmpty() || lifetimeFirstPlayedMs.isEmpty()) return null
    val newSongIds =
      lifetimeFirstPlayedMs
        .filterValues { firstMs -> firstMs >= bounds.startMs && firstMs < bounds.endMsExclusive }
        .keys
    if (newSongIds.isEmpty()) return null
    return weekEvents
      .filter { it.songId in newSongIds }
      .let(::findMostReplayed)
  }

  fun formatListenDuration(ms: Long): String {
    val totalMinutes = (ms.coerceAtLeast(0L) / 60_000L)
    val hours = totalMinutes / 60L
    val mins = totalMinutes % 60L
    return when {
      hours > 0L && mins > 0L -> "${hours}h ${mins}m"
      hours > 0L -> "${hours}h"
      totalMinutes > 0L -> "${totalMinutes}m"
      else -> "0m"
    }
  }
}
