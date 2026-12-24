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
  val isOnline: Boolean = false,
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
  val addedAt: Timestamp? = null,
  val isOnline: Boolean = false,
  val currentTrack: SocialTrack? = null,
)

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
