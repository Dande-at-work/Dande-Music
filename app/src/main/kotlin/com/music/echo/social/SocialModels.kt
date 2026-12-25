package echo.music.iad1tya.social

import com.google.firebase.Timestamp

data class SocialTrack(
  val title: String = "",
  val artist: String = "",
  val thumbnailUrl: String = "",
  val videoId: String = "",
  val updatedAt: Long = 0L,
) {
  fun toMap(): Map<String, Any> =
    mapOf(
      "title" to title,
      "artist" to artist,
      "thumbnailUrl" to thumbnailUrl,
      "videoId" to videoId,
      "updatedAt" to updatedAt,
    )

  companion object {
    fun fromMap(map: Map<*, *>?): SocialTrack? {
      if (map == null) return null
      val videoId = map["videoId"] as? String ?: return null
      val title = map["title"] as? String ?: ""
      if (videoId.isBlank() && title.isBlank()) return null
      return SocialTrack(
        title = title,
        artist = map["artist"] as? String ?: "",
        thumbnailUrl = map["thumbnailUrl"] as? String ?: "",
        videoId = videoId,
        updatedAt = (map["updatedAt"] as? Number)?.toLong() ?: 0L,
      )
    }
  }
}

data class SocialUser(
  val uid: String = "",
  val handle: String = "",
  val displayName: String = "",
  val photoUrl: String? = null,
  val friendCode: String = "",
  val isOnline: Boolean = false,
  val isPlaying: Boolean = false,
  val songTitle: String = "",
  val artist: String = "",
  val thumbnailUrl: String = "",
  val roomCode: String? = null,
  val updatedAt: Long = 0L,
  val currentTrack: SocialTrack? = null,
  val fcmToken: String? = null,
)

data class FriendRequest(
  val requestId: String = "",
  val fromUid: String = "",
  val fromHandle: String = "",
  val fromName: String = "",
  val toUid: String = "",
  val status: String = STATUS_PENDING,
  val createdAt: Timestamp? = null,
) {
  companion object {
    const val STATUS_PENDING = "pending"
    const val STATUS_ACCEPTED = "accepted"
    const val STATUS_REJECTED = "rejected"
  }
}

data class FriendEntry(
  val friendUid: String = "",
  val handle: String = "",
  val displayName: String = "",
  val friendCode: String = "",
  val addedAt: Timestamp? = null,
  val isOnline: Boolean = false,
  val isPlaying: Boolean = false,
  val songTitle: String = "",
  val artist: String = "",
  val thumbnailUrl: String = "",
  val roomCode: String? = null,
  val updatedAt: Long = 0L,
  val currentTrack: SocialTrack? = null,
) {
  val effectiveTitle: String
    get() = songTitle.ifBlank { currentTrack?.title.orEmpty() }

  val effectiveArtist: String
    get() = artist.ifBlank { currentTrack?.artist.orEmpty() }

  val effectiveThumbnail: String
    get() = thumbnailUrl.ifBlank { currentTrack?.thumbnailUrl.orEmpty() }

  val effectiveUpdatedAt: Long
    get() = if (updatedAt > 0L) updatedAt else currentTrack?.updatedAt ?: 0L

  val isActivelyListening: Boolean
    get() {
      if (!isPlaying || effectiveTitle.isBlank()) return false
      val ts = effectiveUpdatedAt
      if (ts <= 0L) return true
      return (System.currentTimeMillis() - ts) <= 5L * 60L * 1000L
    }
}

fun generateFriendCode(uid: String): String {
  val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
  val hash = uid.hashCode().toUInt()
  var value = hash.toLong()
  return buildString(6) {
    repeat(6) {
      append(chars[(value % chars.size).toInt()])
      value = value / chars.size + 7L
    }
  }
}

fun formatLastActive(updatedAtMs: Long): String {
  if (updatedAtMs <= 0L) return "Idle"
  val diffMs = (System.currentTimeMillis() - updatedAtMs).coerceAtLeast(0L)
  val mins = diffMs / 60_000L
  return when {
    mins < 1L -> "Idle"
    mins < 60L -> "Last active ${mins}m ago"
    mins < 24L * 60L -> "Last active ${mins / 60L}h ago"
    else -> "Last active ${mins / (24L * 60L)}d ago"
  }
}

data class ChatSummary(
  val chatId: String = "",
  val participants: List<String> = emptyList(),
  val lastMessage: String = "",
  val lastMessageTime: Timestamp? = null,
  val unreadCount: Map<String, Int> = emptyMap(),
)

data class ChatMessage(
  val messageId: String = "",
  val senderId: String = "",
  val type: String = TYPE_TEXT,
  val text: String = "",
  val roomCode: String? = null,
  val roomHostName: String? = null,
  val trackData: SocialTrack? = null,
  val timestamp: Timestamp? = null,
) {
  companion object {
    const val TYPE_TEXT = "text"
    const val TYPE_ROOM_INVITE = "room_invite"
    const val TYPE_TRACK_SHARE = "track_share"
  }
}

/** Deterministic 1-on-1 chat ID: sorted `uid1_uid2`. */
fun chatIdFor(uid1: String, uid2: String): String {
  return if (uid1 <= uid2) "${uid1}_${uid2}" else "${uid2}_${uid1}"
}

/** Normalize user handles to lowercase alphanumeric + underscore. */
fun normalizeHandle(raw: String): String {
  return raw.trim().removePrefix("@").lowercase().replace(Regex("[^a-z0-9._]"), "")
}
