package echo.music.iad1tya.ui.screens.weekly

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import echo.music.iad1tya.db.MusicDatabase
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class WeeklyVibeViewModel
internal constructor(
  private val database: MusicDatabase,
  private val todayProvider: () -> LocalDate,
) : ViewModel() {

  @Inject
  constructor(database: MusicDatabase) : this(
    database = database,
    todayProvider = { LocalDate.now(ZoneId.systemDefault()) },
  )

  private val _uiState = MutableStateFlow<WeeklyVibeUiState>(WeeklyVibeUiState.Loading)
  val uiState: StateFlow<WeeklyVibeUiState> = _uiState.asStateFlow()

  init {
    refresh()
  }

  fun refresh() {
    viewModelScope.launch {
      _uiState.value = WeeklyVibeUiState.Loading
      val data = withContext(Dispatchers.IO) { loadWeeklyVibe(todayProvider()) }
      _uiState.value = WeeklyVibeUiState.Ready(data)
    }
  }

  private suspend fun loadWeeklyVibe(today: LocalDate): WeeklyVibeData {
    val bounds = WeeklyVibeCalculator.previousCompletedWeekBounds(today)

    val totalPlayTime =
      runCatching {
          database.getTotalPlayTimeInRange(bounds.startMs, bounds.closedToMs).first() ?: 0L
        }
        .getOrDefault(0L)

    val uniqueSongs =
      runCatching {
          database.getUniqueSongCountInRange(bounds.startMs, bounds.closedToMs).first()
        }
        .getOrDefault(0)

    val uniqueArtists =
      runCatching {
          database.getUniqueArtistCountInRange(bounds.startMs, bounds.closedToMs).first()
        }
        .getOrDefault(0)

    val topSongs =
      runCatching {
          database
            .mostPlayedSongs(
              fromTimeStamp = bounds.strictFromMs,
              limit = 3,
              toTimeStamp = bounds.closedToMs,
            )
            .first()
            .map { song ->
              WeeklyTrackSummary(
                songId = song.id,
                title = song.title,
                artist = song.artists.joinToString(", ") { it.name }.ifBlank { "Various Artists" },
                thumbnailUrl = song.thumbnailUrl,
                playTimeMs = song.song.totalPlayTime,
              )
            }
        }
        .getOrDefault(emptyList())

    val topArtists =
      runCatching {
          database
            .mostPlayedArtists(
              fromTimeStamp = bounds.strictFromMs,
              limit = 3,
              toTimeStamp = bounds.closedToMs,
            )
            .first()
            .map { artist ->
              WeeklyArtistSummary(
                artistId = artist.id,
                name = artist.title,
                thumbnailUrl = artist.thumbnailUrl,
                playTimeMs = (artist.timeListened ?: 0).toLong(),
              )
            }
        }
        .getOrDefault(emptyList())

    val eventRecords =
      runCatching {
          database.eventsInRange(bounds.startMs, bounds.closedToMs).first().map { ev ->
            WeeklyEventRecord(
              songId = ev.event.songId,
              title = ev.song.title,
              artist = ev.song.artists.joinToString(", ") { it.name }.ifBlank { "Various Artists" },
              thumbnailUrl = ev.song.thumbnailUrl,
              timestamp = ev.event.timestamp,
              playTimeMs = ev.event.playTime,
            )
          }
        }
        .getOrDefault(emptyList())

    val distinctSongIds = eventRecords.map { it.songId }.distinct()
    val lifetimeFirstPlayed =
      runCatching {
          val map = mutableMapOf<String, Long>()
          // Chunk under SQLite's 999 bind parameter limit.
          distinctSongIds.chunked(500).forEach { chunk ->
            database.lifetimeSongPlaySpans(chunk).forEach { span ->
              map[span.songId] = span.firstPlayedAt
            }
          }
          map
        }
        .getOrDefault(emptyMap())

    val dailyBuckets = WeeklyVibeCalculator.buildDailyBuckets(bounds, eventRecords)
    val mostReplayed = WeeklyVibeCalculator.findMostReplayed(eventRecords)
    val discovery = WeeklyVibeCalculator.findDiscoveryTrack(bounds, eventRecords, lifetimeFirstPlayed)

    return WeeklyVibeData(
      bounds = bounds,
      totalPlayTimeMs = totalPlayTime,
      uniqueSongs = uniqueSongs,
      uniqueArtists = uniqueArtists,
      topSongs = topSongs,
      topArtists = topArtists,
      dailyBuckets = dailyBuckets,
      mostReplayedTrack = mostReplayed,
      discoveryTrack = discovery,
    )
  }
}
