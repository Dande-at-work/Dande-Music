package echo.music.iad1tya.social

import echo.music.iad1tya.db.MusicDatabase
import echo.music.iad1tya.db.entities.PlaylistEntity
import echo.music.iad1tya.db.entities.PlaylistSongMap
import echo.music.iad1tya.models.MediaMetadata
import echo.music.iad1tya.models.MediaMetadata.Artist
import java.time.LocalDateTime

interface LocalBlendPlaylistStore {
  suspend fun saveBlendPlaylist(
    playlistId: String,
    playlistName: String,
    tracks: List<TopTrackSummary>,
  )
}

/**
 * Local-only Room storage adapter for Shared Blend playlists using existing
 * [PlaylistEntity] and [PlaylistSongMap]. Does NOT synchronize playlists remotely.
 */
class RoomLocalBlendPlaylistStore(
  private val database: MusicDatabase,
) : LocalBlendPlaylistStore {
  override suspend fun saveBlendPlaylist(
    playlistId: String,
    playlistName: String,
    tracks: List<TopTrackSummary>,
  ) {
    if (tracks.isEmpty()) return
    database.withTransaction {
      clearPlaylist(playlistId)
      insert(
        PlaylistEntity(
          id = playlistId,
          name = playlistName,
          browseId = null,
          bookmarkedAt = LocalDateTime.now(),
          isLocal = true,
          isEditable = true,
        ),
      )
      tracks.forEachIndexed { index, track ->
        val metadata =
          MediaMetadata(
            id = track.id,
            title = track.title,
            artists =
              if (track.artist.isNotBlank()) {
                listOf(Artist(id = null, name = track.artist))
              } else {
                emptyList()
              },
            duration = -1,
            thumbnailUrl = track.thumbnailUrl,
          )
        insert(metadata)
        insert(
          PlaylistSongMap(
            playlistId = playlistId,
            songId = track.id,
            position = index,
          ),
        )
      }
    }
  }
}

sealed interface SharedBlendResult {
  data class Created(
    val playlistId: String,
    val playlistName: String,
    val tracks: List<TopTrackSummary>,
    val isPartial: Boolean,
    val message: String,
  ) : SharedBlendResult

  data class NoEligibleTracks(val message: String) : SharedBlendResult
}

/**
 * Deterministic Shared Blend playlist generator.
 *
 * Target allocation: 8 shared / 6 User A / 4 User B / 2 discovery (strict track-ID deduplication).
 * - When a bucket is short, deterministically backfills from remaining eligible unique tracks.
 * - NEVER duplicates tracks to force 20 songs.
 * - If `1..19` unique tracks exist, saves the actual `N` tracks locally with an honest message.
 * - If `0` eligible tracks exist, does NOT create an empty playlist.
 */
class SharedBlendGenerator(
  private val store: LocalBlendPlaylistStore? = null,
) {
  fun buildTracks(
    userATracks: List<TopTrackSummary>,
    userBTracks: List<TopTrackSummary>,
    discoveryTracks: List<TopTrackSummary> = emptyList(),
  ): List<TopTrackSummary> {
    val cleanA = userATracks.filter { it.id.isNotBlank() && it.title.isNotBlank() }.distinctBy { it.id }
    val cleanB = userBTracks.filter { it.id.isNotBlank() && it.title.isNotBlank() }.distinctBy { it.id }
    val cleanDiscovery =
      discoveryTracks.filter { it.id.isNotBlank() && it.title.isNotBlank() }.distinctBy { it.id }

    val bIds = cleanB.map { it.id }.toSet()
    val sharedPool = cleanA.filter { it.id in bIds }
    val aOnlyPool = cleanA.filterNot { it.id in bIds }
    val sharedIds = sharedPool.map { it.id }.toSet()
    val bOnlyPool = cleanB.filterNot { it.id in sharedIds }

    val selected = LinkedHashMap<String, TopTrackSummary>()

    fun addUpTo(pool: List<TopTrackSummary>, maxToAdd: Int) {
      var added = 0
      for (track in pool) {
        if (selected.size >= TARGET_TOTAL || added >= maxToAdd) break
        if (track.id !in selected) {
          selected[track.id] = track
          added++
        }
      }
    }

    // Primary allocation: 8 shared / 6 User A / 4 User B / 2 discovery
    addUpTo(sharedPool, TARGET_SHARED)
    addUpTo(aOnlyPool, TARGET_USER_A)
    addUpTo(bOnlyPool, TARGET_USER_B)
    addUpTo(cleanDiscovery, TARGET_DISCOVERY)

    // Deterministic backfill if any bucket was short
    if (selected.size < TARGET_TOTAL) {
      val backfillOrder = sharedPool + aOnlyPool + bOnlyPool + cleanDiscovery
      for (track in backfillOrder) {
        if (selected.size >= TARGET_TOTAL) break
        if (track.id !in selected) {
          selected[track.id] = track
        }
      }
    }

    return selected.values.toList()
  }

  suspend fun generateAndSaveLocally(
    friendUid: String,
    friendName: String,
    userATracks: List<TopTrackSummary>,
    userBTracks: List<TopTrackSummary>,
    discoveryTracks: List<TopTrackSummary> = emptyList(),
  ): SharedBlendResult {
    val tracks = buildTracks(userATracks, userBTracks, discoveryTracks)
    if (tracks.isEmpty()) {
      return SharedBlendResult.NoEligibleTracks(
        message = "No eligible tracks available yet to create a Shared Blend.",
      )
    }

    val safeFriendId = friendUid.trim().take(24).ifEmpty { "friend" }
    val playlistId = "shared_blend_$safeFriendId"
    val playlistName = "Blend with ${friendName.trim().ifEmpty { "Friend" }}"

    store?.saveBlendPlaylist(playlistId, playlistName, tracks)

    val isPartial = tracks.size < TARGET_TOTAL
    val message =
      if (isPartial) {
        "Saved ${tracks.size} songs locally (fewer than $TARGET_TOTAL eligible tracks were available)."
      } else {
        "Saved ${tracks.size} songs locally to $playlistName."
      }

    return SharedBlendResult.Created(
      playlistId = playlistId,
      playlistName = playlistName,
      tracks = tracks,
      isPartial = isPartial,
      message = message,
    )
  }

  companion object {
    const val TARGET_SHARED = 8
    const val TARGET_USER_A = 6
    const val TARGET_USER_B = 4
    const val TARGET_DISCOVERY = 2
    const val TARGET_TOTAL = 20
  }
}
