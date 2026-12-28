package echo.music.iad1tya.ui.screens.story

import echo.music.iad1tya.lyrics.LyricsEntry

const val MAX_STORY_LINES = 4
const val MIN_STORY_LINES = 1

data class LyricStoryData(
  val trackId: String,
  val title: String,
  val artist: String,
  val artworkUrl: String?,
  val lines: List<LyricStoryLine>,
)

data class LyricStoryLine(
  val original: String,
  val romanized: String? = null,
  val translated: String? = null,
  val timestampMs: Long? = null,
)

/**
 * Maps existing [LyricsEntry] items into [LyricStoryLine] without modifying the lyrics engine.
 * Blank entries are dropped; optional romanized and translated text are preserved strictly
 * from existing flows (never synthesized or conflated).
 */
fun mapEntriesToStoryLines(entries: List<LyricsEntry>): List<LyricStoryLine> =
  entries
    .filter { it.text.isNotBlank() }
    .map { entry ->
      LyricStoryLine(
        original = entry.text.trim(),
        romanized = entry.romanizedTextFlow.value?.trim()?.takeIf { it.isNotEmpty() },
        translated = entry.translatedTextFlow.value?.trim()?.takeIf { it.isNotEmpty() },
        timestampMs = entry.time.takeIf { it >= 0L },
      )
    }

/**
 * Trims a candidate list of lyric lines to the Story Card's 1..4 line constraint.
 */
fun trimForStoryCard(
  lines: List<LyricStoryLine>,
  maxLines: Int = MAX_STORY_LINES,
): List<LyricStoryLine> {
  val safeMax = maxLines.coerceIn(MIN_STORY_LINES, MAX_STORY_LINES)
  return lines.filter { it.original.isNotBlank() }.take(safeMax)
}

/**
 * Toggles a line index in the editor's active Story Card selection while enforcing 1..4 lines.
 * Returns the updated ordered set of indices.
 */
fun toggleStoryLineIndex(
  selected: List<Int>,
  index: Int,
  totalAvailable: Int,
  maxLines: Int = MAX_STORY_LINES,
): List<Int> {
  if (index !in 0 until totalAvailable) return selected
  return if (index in selected) {
    if (selected.size <= MIN_STORY_LINES) selected else selected.filterNot { it == index }
  } else {
    if (selected.size >= maxLines) selected else (selected + index).sorted()
  }
}

/** True when at least one line already contains romanized text from the existing lyrics engine. */
fun List<LyricStoryLine>.hasExistingRomanized(): Boolean = any { !it.romanized.isNullOrBlank() }

/** True when at least one line already contains translated text from the existing lyrics engine. */
fun List<LyricStoryLine>.hasExistingTranslation(): Boolean = any { !it.translated.isNullOrBlank() }

/** Formats a millisecond timestamp as `mm:ss` for subtle card/metadata display. */
fun formatStoryTimestamp(timestampMs: Long?): String? {
  if (timestampMs == null || timestampMs < 0L) return null
  val totalSec = timestampMs / 1000L
  val min = totalSec / 60L
  val sec = totalSec % 60L
  return "%02d:%02d".format(min, sec)
}
