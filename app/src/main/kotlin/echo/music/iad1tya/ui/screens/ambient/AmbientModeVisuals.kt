package echo.music.iad1tya.ui.screens.ambient

import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

const val AMBIENT_RING_BARS = 72

/** Point [part] around a rounded rectangle perimeter and its unit outward normal. */
data class AmbientEdgeSpot(
  val x: Float,
  val y: Float,
  val outX: Float,
  val outY: Float,
)

/**
 * Computes a point [part] (`0f..1f`) clockwise from top-center around a rounded rectangle
 * of size [width] x [height] with corner radius [corner], offset outward by [gap].
 */
fun ambientEdgeSpot(
  part: Float,
  width: Float,
  height: Float,
  corner: Float,
  gap: Float,
): AmbientEdgeSpot {
  val safeCorner = corner.coerceIn(0f, minOf(width, height) * 0.5f)
  val r = safeCorner + gap
  val w = (width - 2f * safeCorner).coerceAtLeast(0f)
  val h = (height - 2f * safeCorner).coerceAtLeast(0f)
  val arc = (PI / 2.0 * r).toFloat()
  val perimeter = 2f * w + 2f * h + 4f * arc
  if (perimeter <= 0f) return AmbientEdgeSpot(width / 2f, -gap, 0f, -1f)

  val p = ((part % 1f) + 1f) % 1f
  var s = p * perimeter

  fun turn(cx: Float, cy: Float, from: Double): AmbientEdgeSpot {
    val angle = if (r > 0f) from + s / r else from
    val nx = cos(angle).toFloat()
    val ny = sin(angle).toFloat()
    return AmbientEdgeSpot(cx + nx * r, cy + ny * r, nx, ny)
  }

  if (s <= w / 2f) return AmbientEdgeSpot(width / 2f + s, -gap, 0f, -1f)
  s -= w / 2f
  if (s <= arc) return turn(width - safeCorner, safeCorner, -PI / 2.0)
  s -= arc
  if (s <= h) return AmbientEdgeSpot(width + gap, safeCorner + s, 1f, 0f)
  s -= h
  if (s <= arc) return turn(width - safeCorner, height - safeCorner, 0.0)
  s -= arc
  if (s <= w) return AmbientEdgeSpot(width - safeCorner - s, height + gap, 0f, 1f)
  s -= w
  if (s <= arc) return turn(safeCorner, height - safeCorner, PI / 2.0)
  s -= arc
  if (s <= h) return AmbientEdgeSpot(-gap, height - safeCorner - s, -1f, 0f)
  s -= h
  if (s <= arc) return turn(safeCorner, safeCorner, PI)
  s -= arc
  return AmbientEdgeSpot(safeCorner + s, -gap, 0f, -1f)
}

/**
 * Produces a smooth, organic, multi-harmonic normalized bar height (`0f..1f`) mirrored
 * symmetrically from top-center downward around the cover ring without requiring `RECORD_AUDIO`.
 */
fun ambientBarAmplitude(
  phaseSeconds: Double,
  barIndex: Int,
  barCount: Int,
  pulse: Float,
): Float {
  if (barCount <= 0) return 0f
  val down = 1f - abs((barIndex + 0.5f) / barCount * 2f - 1f)
  val t = phaseSeconds - down * 1.15
  val wave1 = 0.5 + 0.5 * sin(t * 4.2 + barIndex * 0.28)
  val wave2 = 0.5 + 0.5 * sin(t * 7.1 - barIndex * 0.43)
  val wave3 = 0.5 + 0.5 * cos(t * 2.6 + down * 3.8)
  val envelope = (0.45 * wave1 + 0.35 * wave2 + 0.20 * wave3).toFloat()
  val scaled = (0.10f + envelope * envelope * (1f - 0.32f * down)) * (0.78f + 0.22f * pulse.coerceIn(0f, 1f))
  return scaled.coerceIn(0f, 1f)
}

/** Brightens an extracted swatch as a neon-safe glow color on black while keeping grays neutral. */
fun litCornerColor(argb: Int): Color {
  val hsv = FloatArray(3)
  android.graphics.Color.colorToHSV(argb, hsv)
  hsv[2] = 0.97f
  if (hsv[1] > 0.08f) {
    hsv[1] = (hsv[1] * 1.15f).coerceAtMost(0.95f)
  }
  return Color(android.graphics.Color.HSVToColor(hsv))
}

/** Samples average colors from the four quadrants of a software [bitmap]. */
fun extractQuadrantColors(bitmap: Bitmap): List<Color> {
  val w = bitmap.width
  val h = bitmap.height
  if (w < 2 || h < 2) return List(4) { Color.White }
  val halfW = w / 2
  val halfH = h / 2

  fun averageColor(x0: Int, y0: Int, x1: Int, y1: Int): Color {
    var r = 0L
    var g = 0L
    var b = 0L
    var count = 0L
    val stepX = maxOf(1, (x1 - x0) / 8)
    val stepY = maxOf(1, (y1 - y0) / 8)
    var y = y0
    while (y < y1) {
      var x = x0
      while (x < x1) {
        val px = bitmap.getPixel(x, y)
        r += android.graphics.Color.red(px)
        g += android.graphics.Color.green(px)
        b += android.graphics.Color.blue(px)
        count++
        x += stepX
      }
      y += stepY
    }
    if (count == 0L) return Color.White
    return litCornerColor(
      android.graphics.Color.rgb(
        (r / count).toInt(),
        (g / count).toInt(),
        (b / count).toInt(),
      ),
    )
  }

  return listOf(
    averageColor(0, 0, halfW, halfH),
    averageColor(halfW, 0, w, halfH),
    averageColor(0, halfH, halfW, h),
    averageColor(halfW, halfH, w, h),
  )
}

/**
 * Minimal bedside wall clock respecting the device's 12h/24h format (no AM/PM clutter).
 * Wakes strictly on minute boundaries so it uses negligible battery.
 */
@Composable
fun AmbientWallClock(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val now by produceState(initialValue = Date()) {
    while (true) {
      value = Date()
      val waitMs = (60_000L - (System.currentTimeMillis() % 60_000L)).coerceAtLeast(1_000L)
      delay(waitMs)
    }
  }
  val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
  val label = SimpleDateFormat(pattern, Locale.getDefault()).format(now)
  Text(
    text = label,
    fontSize = 52.sp,
    lineHeight = 56.sp,
    fontWeight = FontWeight.Light,
    color = Color.White.copy(alpha = 0.90f),
    letterSpacing = (-1.5).sp,
    modifier = modifier,
  )
}

/**
 * Draws a 4-corner radial cover glow and rounded-rectangle ring of colored bars
 * orbiting the Ambient Mode album artwork (inspired by Appy Music's `soundAround`).
 */
fun Modifier.ambientSoundRing(
  tints: List<State<Color>>,
  cornerRadiusDp: Dp,
  phaseSeconds: State<Double>,
  pulse: State<Float>,
  awake: State<Float>,
  barCount: Int = AMBIENT_RING_BARS,
): Modifier = drawWithCache {
  val gap = 11.dp.toPx()
  val maxBarLen = 16.dp.toPx()
  val strokeWidth = 2.8.dp.toPx()
  val spots = List(barCount) { i ->
    ambientEdgeSpot((i + 0.5f) / barCount, size.width, size.height, cornerRadiusDp.toPx(), gap)
  }
  val center = Offset(size.width / 2f, size.height / 2f)
  val far = size.maxDimension * 0.85f

  onDrawBehind {
    val on = awake.value
    if (on <= 0.01f) return@onDrawBehind
    val beat = pulse.value
    // Four-quadrant ambient glow pulsing gently behind the artwork.
    for (i in 0 until minOf(4, tints.size)) {
      val origin =
        Offset(
          center.x + size.width * (if (i % 2 == 0) -0.22f else 0.22f),
          center.y + size.height * (if (i < 2) -0.22f else 0.22f),
        )
      drawCircle(
        brush = Brush.radialGradient(listOf(tints[i].value, Color.Transparent), origin, far * 0.8f),
        radius = far * 0.8f,
        center = origin,
        alpha = on * (0.10f + 0.22f * beat),
      )
    }

    val phase = phaseSeconds.value
    spots.forEachIndexed { i, spot ->
      val level = ambientBarAmplitude(phase, i, barCount, beat)
      val barLen = level * maxBarLen * on
      val across = (spot.x / size.width).coerceIn(0f, 1f)
      val down = (spot.y / size.height).coerceIn(0f, 1f)
      val tint =
        if (tints.size >= 4) {
          lerp(lerp(tints[0].value, tints[1].value, across), lerp(tints[2].value, tints[3].value, across), down)
        } else {
          Color.White
        }
      drawLine(
        color = tint,
        start = Offset(spot.x, spot.y),
        end = Offset(spot.x + spot.outX * barLen, spot.y + spot.outY * barLen),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
        alpha = on * (0.40f + 0.56f * level),
      )
    }
  }
}
