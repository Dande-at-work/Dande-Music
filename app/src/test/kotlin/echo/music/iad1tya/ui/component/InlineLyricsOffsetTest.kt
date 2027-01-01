package echo.music.iad1tya.ui.component

import org.junit.Assert.assertEquals
import org.junit.Test

class InlineLyricsOffsetTest {
  @Test
  fun adjustStepsFineCoarseAndClamps() {
    assertEquals(50, adjustLyricsOffsetMs(0, INLINE_LYRICS_STEP_FINE_MS))
    assertEquals(-50, adjustLyricsOffsetMs(0, -INLINE_LYRICS_STEP_FINE_MS))
    assertEquals(500, adjustLyricsOffsetMs(0, INLINE_LYRICS_STEP_COARSE_MS))
    assertEquals(-500, adjustLyricsOffsetMs(0, -INLINE_LYRICS_STEP_COARSE_MS))
    assertEquals(INLINE_LYRICS_OFFSET_MAX_MS, adjustLyricsOffsetMs(9_800, 500))
    assertEquals(INLINE_LYRICS_OFFSET_MIN_MS, adjustLyricsOffsetMs(-9_800, -500))
  }

  @Test
  fun formatUsesSignedSecondsWithConsistentDecimal() {
    assertEquals("0.00s", formatLyricsOffsetSeconds(0))
    assertEquals("+0.05s", formatLyricsOffsetSeconds(50))
    assertEquals("-0.05s", formatLyricsOffsetSeconds(-50))
    assertEquals("+0.50s", formatLyricsOffsetSeconds(500))
    assertEquals("-1.25s", formatLyricsOffsetSeconds(-1250))
    assertEquals("+10.00s", formatLyricsOffsetSeconds(15_000))
    assertEquals("-10.00s", formatLyricsOffsetSeconds(-15_000))
  }
}
