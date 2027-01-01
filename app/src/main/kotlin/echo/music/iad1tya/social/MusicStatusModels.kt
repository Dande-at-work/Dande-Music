package echo.music.iad1tya.social

import java.io.IOException
import java.net.UnknownHostException
import java.time.Instant

const val MAX_STATUS_CODE_POINTS = 60
const val DEFAULT_MUSIC_STATUS_TTL_MS = 24L * 60L * 60L * 1000L

private val ASCII_WHITESPACE_RUN = Regex("[ \\t\\n\\r\\u000B\\u000C]+")

/**
 * UI browsing categories for Music Status presets.
 * Never persisted as a closed DB enum — `category` is stored as open-ended nullable text.
 */
enum class MusicStatusCategory(val label: String, val key: String) {
  ALL("All", "all"),
  REGIONAL_INDIAN("Indian & Regional", "regional_indian"),
  GLOBAL_SCENES("Global", "global_scenes"),
  GENRES("Genres", "genres"),
  MOODS("Moods & Vibes", "moods"),
}

data class MusicStatusPreset(
  val id: String,
  val text: String,
  val category: MusicStatusCategory,
  val emoji: String,
  val keywords: List<String> = emptyList(),
)

data class MusicStatus(
  val userId: String,
  val text: String,
  val category: String? = null,
  val emoji: String? = null,
  val updatedAtMs: Long = 0L,
  val expiresAtMs: Long,
) {
  fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
    expiresAtMs <= nowMs

  fun remainingLabel(nowMs: Long = System.currentTimeMillis()): String {
    val diffMs = (expiresAtMs - nowMs).coerceAtLeast(0L)
    if (diffMs == 0L) return "Expired"
    val mins = diffMs / 60_000L
    val hrs = mins / 60L
    return when {
      hrs >= 1L -> "${hrs}h left"
      mins >= 1L -> "${mins}m left"
      else -> "<1m left"
    }
  }
}

sealed class MusicStatusError(val message: String) {
  data object MissingTable :
    MusicStatusError("Music Statuses aren't enabled on the server yet.")

  data object Unauthorized :
    MusicStatusError("Please sign in again to update your Music Status.")

  data class Network(val detail: String = "Offline — couldn't reach Music Statuses.") :
    MusicStatusError(detail)

  data class Validation(val detail: String) :
    MusicStatusError(detail)

  data class Unknown(val detail: String) :
    MusicStatusError(detail)
}

fun classifyMusicStatusHttpError(code: Int, body: String): MusicStatusError {
  val lower = body.lowercase()
  return when {
    code == 404 || lower.contains("pgrst205") || lower.contains("42p01") ->
      MusicStatusError.MissingTable
    code == 401 || code == 403 ->
      MusicStatusError.Unauthorized
    code == 400 || code == 422 -> {
      val msg =
        when {
          lower.contains("22023") && lower.contains("24 hours") ->
            "Status expiry cannot exceed 24 hours."
          lower.contains("22023") ->
            "Invalid status expiry value."
          lower.contains("music_statuses_text_len") ->
            "Status must be 1 to $MAX_STATUS_CODE_POINTS characters."
          lower.contains("music_statuses_text_normalized") ->
            "Status cannot contain tabs, newlines, or consecutive spaces."
          else -> {
            val detail =
              body
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                ?.take(80)
                ?.takeIf { it.isNotBlank() }
            if (detail != null) "Invalid Music Status ($code): $detail" else "Invalid Music Status."
          }
        }
      MusicStatusError.Validation(msg)
    }
    else -> MusicStatusError.Unknown("Server error ($code)")
  }
}

fun classifyMusicStatusThrowable(t: Throwable): MusicStatusError =
  when (t) {
    is UnknownHostException, is IOException ->
      MusicStatusError.Network("Network unavailable — showing cached statuses.")
    is IllegalArgumentException ->
      MusicStatusError.Validation(t.message ?: "Invalid Music Status.")
    else ->
      MusicStatusError.Unknown(t.message ?: "Could not load Music Statuses.")
  }

sealed class MusicStatusLoadResult {
  data class Success(val statuses: Map<String, MusicStatus>) : MusicStatusLoadResult()
  data class Failure(val error: MusicStatusError) : MusicStatusLoadResult()
}

/**
 * Explicit whitespace policy matching PostgreSQL `music_statuses_text_normalized` & `music_statuses_text_len`:
 * trims leading/trailing ASCII whitespace (space, tab, LF, CR, VT, FF), collapses internal runs to a
 * single ASCII space, and validates 1..60 Unicode code points (matching PostgreSQL `char_length()`).
 */
fun validateAndNormalizeStatus(raw: String): Result<String> {
  val normalized =
    raw
      .trim { it == ' ' || it == '\t' || it == '\n' || it == '\r' || it == '\u000B' || it == '\u000C' }
      .replace(ASCII_WHITESPACE_RUN, " ")
  val codePoints = normalized.codePointCount(0, normalized.length)
  return when {
    codePoints == 0 ->
      Result.failure(IllegalArgumentException("Status cannot be empty"))
    codePoints > MAX_STATUS_CODE_POINTS ->
      Result.failure(
        IllegalArgumentException("Status must be $MAX_STATUS_CODE_POINTS characters or fewer"),
      )
    else -> Result.success(normalized)
  }
}

fun countStatusCodePoints(raw: String): Int {
  val normalized =
    raw
      .trim { it == ' ' || it == '\t' || it == '\n' || it == '\r' || it == '\u000B' || it == '\u000C' }
      .replace(ASCII_WHITESPACE_RUN, " ")
  return normalized.codePointCount(0, normalized.length)
}

fun createLocalMusicStatus(
  userId: String,
  rawText: String,
  category: String? = null,
  emoji: String? = null,
  nowMs: Long = System.currentTimeMillis(),
): Result<MusicStatus> =
  validateAndNormalizeStatus(rawText).map { normalized ->
    MusicStatus(
      userId = userId,
      text = normalized,
      category = category?.takeIf { it.isNotBlank() },
      emoji = emoji?.takeIf { it.isNotBlank() },
      updatedAtMs = nowMs,
      expiresAtMs = nowMs + DEFAULT_MUSIC_STATUS_TTL_MS,
    )
  }

fun parseIsoEpochMs(raw: String?): Long? {
  if (raw.isNullOrBlank()) return null
  return runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
}

/**
 * Filters a map of statuses for display:
 * - Owner row is retained when non-blank (even if expired, for editing/clearing).
 * - Friend rows are retained ONLY if [friendUid] is currently in [acceptedFriendIds]
 *   AND the status is not expired locally.
 */
fun filterVisibleStatuses(
  raw: Map<String, MusicStatus>,
  ownerUid: String?,
  acceptedFriendIds: Set<String>,
  nowMs: Long = System.currentTimeMillis(),
): Map<String, MusicStatus> {
  if (raw.isEmpty()) return emptyMap()
  val result = linkedMapOf<String, MusicStatus>()
  raw.forEach { (uid, status) ->
    if (status.text.isBlank()) return@forEach
    when {
      uid == ownerUid -> result[uid] = status
      uid in acceptedFriendIds && !status.isExpired(nowMs) -> result[uid] = status
    }
  }
  return result
}

/**
 * Globally inclusive, open-ended client-side preset catalog.
 * Adding presets here never requires a database migration.
 */
object MusicStatusCatalog {
  val presets: List<MusicStatusPreset> =
    listOf(
      // Indian & Regional
      MusicStatusPreset("tollywood", "Tollywood on repeat", MusicStatusCategory.REGIONAL_INDIAN, "🎬", listOf("telugu", "hyderabad", "south", "anirudh", "thaman", "dsp")),
      MusicStatusPreset("kollywood", "Kollywood bangers", MusicStatusCategory.REGIONAL_INDIAN, "🔥", listOf("tamil", "chennai", "ar rahman", "anirudh", "ilayaraja")),
      MusicStatusPreset("malayalam", "Malayalam indie chill", MusicStatusCategory.REGIONAL_INDIAN, "🌧️", listOf("mollywood", "kerala", "sushin", "indie")),
      MusicStatusPreset("kannada", "Kannada melodies", MusicStatusCategory.REGIONAL_INDIAN, "🎧", listOf("sandalwood", "bengaluru", "south")),
      MusicStatusPreset("bollywood", "Bollywood classics", MusicStatusCategory.REGIONAL_INDIAN, "✨", listOf("hindi", "retro", "arijit")),
      MusicStatusPreset("punjabi", "Punjabi drive vibes", MusicStatusCategory.REGIONAL_INDIAN, "🚗", listOf("diljit", "karan aujla", "bhangra")),
      MusicStatusPreset("dhh", "DHH bars mode", MusicStatusCategory.REGIONAL_INDIAN, "🎤", listOf("desi hip hop", "rap", "seedhe maut", "krsna", "divine")),
      MusicStatusPreset("pan_indian", "Pan-Indian playlist", MusicStatusCategory.REGIONAL_INDIAN, "🇮🇳", listOf("india", "regional", "mix")),

      // Global Scenes
      MusicStatusPreset("english_pop", "Pop perfection", MusicStatusCategory.GLOBAL_SCENES, "💿", listOf("english", "pop", "charts")),
      MusicStatusPreset("kpop", "K-pop loop", MusicStatusCategory.GLOBAL_SCENES, "💜", listOf("korean", "k-pop", "idol")),
      MusicStatusPreset("jpop", "J-pop & anime OST", MusicStatusCategory.GLOBAL_SCENES, "🌸", listOf("japanese", "j-pop", "city pop", "anime")),
      MusicStatusPreset("latin", "Latin rhythms", MusicStatusCategory.GLOBAL_SCENES, "💃", listOf("reggaeton", "salsa", "spanish", "global")),
      MusicStatusPreset("indie_pop", "Bedroom indie pop", MusicStatusCategory.GLOBAL_SCENES, "🌙", listOf("indie", "alt", "dream pop")),

      // Open Genres
      MusicStatusPreset("rock", "Rock anthems", MusicStatusCategory.GENRES, "🎸", listOf("alternative", "classic rock", "guitar")),
      MusicStatusPreset("metal", "Heavy metal / punk", MusicStatusCategory.GENRES, "⚡", listOf("metal", "punk", "hardcore")),
      MusicStatusPreset("edm", "EDM festival energy", MusicStatusCategory.GENRES, "🎛️", listOf("house", "techno", "trance", "electronic")),
      MusicStatusPreset("ambient", "Ambient soundscapes", MusicStatusCategory.GENRES, "🌌", listOf("ambient", "synth", "chill")),
      MusicStatusPreset("hiphop", "Hip-hop & R&B", MusicStatusCategory.GENRES, "🧢", listOf("rap", "rnb", "soul", "groove")),
      MusicStatusPreset("jazz", "Late-night jazz", MusicStatusCategory.GENRES, "🎷", listOf("jazz", "soul", "blues")),
      MusicStatusPreset("classical", "Classical & orchestral", MusicStatusCategory.GENRES, "🎻", listOf("carnatic", "hindustani", "score", "ost")),
      MusicStatusPreset("lofi", "Lo-fi study beats", MusicStatusCategory.GENRES, "☕", listOf("lo-fi", "beats", "study", "focus")),
      MusicStatusPreset("folk", "Folk & acoustic", MusicStatusCategory.GENRES, "🪕", listOf("folk", "reggae", "country", "experimental")),

      // Listening Situations & Moods
      MusicStatusPreset("late_night", "Late-night headphones", MusicStatusCategory.MOODS, "🌃", listOf("night", "sleep", "alone", "2am")),
      MusicStatusPreset("focus", "Study / focus flow", MusicStatusCategory.MOODS, "📚", listOf("work", "coding", "exam", "deep work")),
      MusicStatusPreset("long_drive", "Long drive soundtrack", MusicStatusCategory.MOODS, "🛣️", listOf("road trip", "car", "highway")),
      MusicStatusPreset("workout", "Gym PR energy", MusicStatusCategory.MOODS, "🏋️", listOf("workout", "run", "hype")),
      MusicStatusPreset("rainy", "Rainy-day comfort", MusicStatusCategory.MOODS, "☔", listOf("rain", "chai", "cozy")),
      MusicStatusPreset("deep_dive", "Album deep-dive", MusicStatusCategory.MOODS, "📀", listOf("full album", "no skips")),
      MusicStatusPreset("discovery", "Discovery mode", MusicStatusCategory.MOODS, "🧭", listOf("new music", "explore")),
    )

  fun search(
    query: String,
    category: MusicStatusCategory = MusicStatusCategory.ALL,
  ): List<MusicStatusPreset> {
    val q = query.trim().lowercase()
    return presets.filter { preset ->
      val catOk = category == MusicStatusCategory.ALL || preset.category == category
      if (!catOk) return@filter false
      if (q.isEmpty()) return@filter true
      preset.text.lowercase().contains(q) ||
        preset.category.label.lowercase().contains(q) ||
        preset.keywords.any { it.lowercase().contains(q) }
    }
  }
}
