package echo.music.iad1tya.ui.screens.story

import echo.music.iad1tya.lyrics.LyricsEntry
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricStoryModelsTest {

  @Test
  fun mapEntriesToStoryLines_preservesExistingRomanizedAndTranslatedOnly() {
    val entries =
      listOf(
        LyricsEntry(
          time = 12_500L,
          text = "  నా ప్రాణం  ",
          romanizedTextFlow = MutableStateFlow("naa praanam"),
          translatedTextFlow = MutableStateFlow(null),
        ),
        LyricsEntry(
          time = 15_000L,
          text = "   ",
          romanizedTextFlow = MutableStateFlow("ignored"),
        ),
        LyricsEntry(
          time = 18_000L,
          text = "Midnight echo",
          romanizedTextFlow = MutableStateFlow(""),
          translatedTextFlow = MutableStateFlow("Echo at midnight"),
        ),
      )

    val mapped = mapEntriesToStoryLines(entries)

    assertEquals(2, mapped.size)
    assertEquals("నా ప్రాణం", mapped[0].original)
    assertEquals("naa praanam", mapped[0].romanized)
    assertNull(mapped[0].translated)
    assertEquals(12_500L, mapped[0].timestampMs)

    assertEquals("Midnight echo", mapped[1].original)
    assertNull(mapped[1].romanized)
    assertEquals("Echo at midnight", mapped[1].translated)
    assertTrue(mapped.hasExistingRomanized())
    assertTrue(mapped.hasExistingTranslation())
  }

  @Test
  fun trimForStoryCard_enforcesMaxFourLinesAndFiltersBlank() {
    val fiveLines =
      (1..5).map { i -> LyricStoryLine(original = "Line $i") } +
        listOf(LyricStoryLine(original = "   "))

    val trimmed = trimForStoryCard(fiveLines)

    assertEquals(4, trimmed.size)
    assertEquals(listOf("Line 1", "Line 2", "Line 3", "Line 4"), trimmed.map { it.original })
    assertFalse(trimmed.hasExistingRomanized())
    assertFalse(trimmed.hasExistingTranslation())
  }

  @Test
  fun toggleStoryLineIndex_enforcesMinOneAndMaxFour() {
    var selected = listOf(0, 1, 2, 3)

    // Cannot add a 5th line
    selected = toggleStoryLineIndex(selected, index = 4, totalAvailable = 5)
    assertEquals(listOf(0, 1, 2, 3), selected)

    // Removing one allows selecting index 4
    selected = toggleStoryLineIndex(selected, index = 1, totalAvailable = 5)
    assertEquals(listOf(0, 2, 3), selected)

    selected = toggleStoryLineIndex(selected, index = 4, totalAvailable = 5)
    assertEquals(listOf(0, 2, 3, 4), selected)

    // Cannot remove the final remaining line
    val single = toggleStoryLineIndex(listOf(2), index = 2, totalAvailable = 5)
    assertEquals(listOf(2), single)
  }

  @Test
  fun formatStoryTimestamp_formatsMmSsAndHandlesNullOrNegative() {
    assertNull(formatStoryTimestamp(null))
    assertNull(formatStoryTimestamp(-1L))
    assertEquals("00:00", formatStoryTimestamp(0L))
    assertEquals("01:05", formatStoryTimestamp(65_000L))
    assertEquals("12:34", formatStoryTimestamp(754_999L))
  }
}
