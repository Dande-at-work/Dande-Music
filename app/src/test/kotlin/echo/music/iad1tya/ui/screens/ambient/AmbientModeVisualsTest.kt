package echo.music.iad1tya.ui.screens.ambient

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientModeVisualsTest {
  @Test
  fun edgeSpotStartsAtTopCenterWithUpwardNormal() {
    val spot = ambientEdgeSpot(part = 0f, width = 200f, height = 200f, corner = 20f, gap = 10f)
    assertEquals(100f, spot.x, 0.01f)
    assertEquals(-10f, spot.y, 0.01f)
    assertEquals(0f, spot.outX, 0.01f)
    assertEquals(-1f, spot.outY, 0.01f)
  }

  @Test
  fun edgeSpotNormalsAreUnitLengthAroundEntirePerimeter() {
    for (i in 0 until AMBIENT_RING_BARS) {
      val spot =
        ambientEdgeSpot(
          part = (i + 0.5f) / AMBIENT_RING_BARS,
          width = 240f,
          height = 240f,
          corner = 18f,
          gap = 11f,
        )
      val len = hypot(spot.outX, spot.outY)
      assertTrue("Expected unit normal at $i, got $len", abs(len - 1f) < 0.01f)
    }
  }

  @Test
  fun barAmplitudeStaysNormalizedAndReactsToPulse() {
    for (i in 0 until AMBIENT_RING_BARS) {
      val low = ambientBarAmplitude(phaseSeconds = 1.25, barIndex = i, barCount = AMBIENT_RING_BARS, pulse = 0f)
      val high = ambientBarAmplitude(phaseSeconds = 1.25, barIndex = i, barCount = AMBIENT_RING_BARS, pulse = 1f)
      assertTrue(low in 0f..1f)
      assertTrue(high in 0f..1f)
      assertTrue("Expected higher pulse to boost amplitude at $i", high >= low)
    }
  }
}
