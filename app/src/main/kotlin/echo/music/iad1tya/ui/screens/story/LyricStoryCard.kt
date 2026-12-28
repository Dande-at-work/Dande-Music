package echo.music.iad1tya.ui.screens.story

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import echo.music.iad1tya.ui.theme.NothingFonts

data class StoryArtworkPalette(
  val primary: Color,
  val secondary: Color,
  val accent: Color,
)

/**
 * Extracts a deterministic artwork palette safely on software bitmaps.
 * Always falls back cleanly to theme colors if artwork is absent.
 */
fun extractStoryArtworkPalette(
  artworkBitmap: Bitmap?,
  fallbackTheme: StoryCardTheme,
): StoryArtworkPalette {
  if (artworkBitmap == null || artworkBitmap.isRecycled) {
    return StoryArtworkPalette(
      primary = fallbackTheme.baseColor,
      secondary = fallbackTheme.secondaryColor,
      accent = fallbackTheme.accent,
    )
  }
  val palette = runCatching { Palette.from(artworkBitmap).generate() }.getOrNull()
  val vibrant = palette?.getVibrantColor(fallbackTheme.accent.toArgb())
  val darkVibrant = palette?.getDarkVibrantColor(fallbackTheme.baseColor.toArgb())
  val darkMuted = palette?.getDarkMutedColor(fallbackTheme.secondaryColor.toArgb())
  return StoryArtworkPalette(
    primary = darkVibrant?.let { Color(it) } ?: fallbackTheme.baseColor,
    secondary = darkMuted?.let { Color(it) } ?: fallbackTheme.secondaryColor,
    accent = vibrant?.let { Color(it) } ?: fallbackTheme.accent,
  )
}

/**
 * Renders any 1080x1920 9:16 card scaled to fit its parent width and optionally records it
 * into a [GraphicsLayer] for crisp offscreen PNG export across all API levels (26+).
 */
@Composable
fun StoryScaledFrame(
  modifier: Modifier,
  cornerRadius: Dp = 24.dp,
  layer: GraphicsLayer? = null,
  content: @Composable () -> Unit,
) {
  val density = LocalDensity.current
  BoxWithConstraints(
    modifier = modifier.clip(RoundedCornerShape(cornerRadius)),
    contentAlignment = Alignment.Center,
  ) {
    val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
    val scale = widthPx / StoryExportHelper.STORY_WIDTH_PX
    val (wDp, hDp) =
      with(density) {
        StoryExportHelper.STORY_WIDTH_PX.toDp() to StoryExportHelper.STORY_HEIGHT_PX.toDp()
      }
    Box(
      modifier =
        Modifier.requiredSize(wDp, hDp)
          .graphicsLayer {
            scaleX = scale
            scaleY = scale
          }
          .then(
            if (layer != null) {
              Modifier.drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
              }
            } else {
              Modifier
            },
          ),
    ) {
      content()
    }
  }
}

/**
 * 1080x1920 vertical 9:16 Lyric Story Card.
 *
 * Uses export-safe layered gradients, soft blurred artwork (when provided as a pre-blurred
 * software bitmap), and specular gradient borders instead of live `Modifier.liquidGlass(...)`,
 * guaranteeing crisp PNG export on API 26–37.
 */
@Composable
fun LyricStoryCard(
  data: LyricStoryData,
  theme: StoryCardTheme,
  artworkBitmap: Bitmap?,
  blurredArtworkBitmap: Bitmap?,
  showRomanized: Boolean,
  showTranslated: Boolean,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val artPalette = remember(artworkBitmap, theme) { extractStoryArtworkPalette(artworkBitmap, theme) }
  val topBg =
    if (theme.usesAlbumTint) artPalette.primary else theme.baseColor
  val bottomBg =
    if (theme.usesAlbumTint) artPalette.secondary else theme.secondaryColor
  val accentColor =
    if (theme.usesAlbumTint && theme == StoryCardTheme.LIQUID_GLASS) artPalette.accent else theme.accent

  val pad = with(density) { 84f.toDp() }
  val cardPad = with(density) { 68f.toDp() }
  val artSize = with(density) { 156f.toDp() }
  val cardRadius = with(density) { 56f.toDp() }
  val artRadius = with(density) { 30f.toDp() }
  val borderPx = with(density) { 3f.toDp() }

  val lyricFontSize =
    with(density) {
      when (data.lines.size) {
        1 -> 72f.toSp()
        2 -> 60f.toSp()
        3 -> 52f.toSp()
        else -> 44f.toSp()
      }
    }
  val subFontSize = with(density) { 30f.toSp() }
  val titleFontSize = with(density) { 38f.toSp() }
  val artistFontSize = with(density) { 28f.toSp() }
  val labelFontSize = with(density) { 22f.toSp() }

  val backgroundBrush =
    remember(topBg, bottomBg, accentColor, theme) {
      if (theme.usesAlbumTint) {
        Brush.linearGradient(
          colors = listOf(topBg, bottomBg, accentColor.copy(alpha = 0.28f)),
          start = Offset.Zero,
          end = Offset(1080f, 1920f),
        )
      } else {
        Brush.verticalGradient(listOf(topBg, bottomBg))
      }
    }

  val cardBorderBrush =
    remember(theme) {
      if (theme.usesExportSafeGlass) {
        Brush.verticalGradient(
          colors = listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.14f)),
        )
      } else {
        Brush.verticalGradient(listOf(theme.cardBorder, theme.cardBorder))
      }
    }

  val cardFillBrush =
    remember(theme, accentColor) {
      if (theme.usesExportSafeGlass) {
        Brush.verticalGradient(
          colors =
            listOf(
              Color.White.copy(alpha = 0.16f),
              Color(0xFF101018).copy(alpha = 0.48f),
            ),
        )
      } else {
        Brush.verticalGradient(listOf(theme.cardSurface, theme.cardSurface))
      }
    }

  Box(modifier = modifier.fillMaxSize().background(backgroundBrush)) {
    // Export-safe software blurred artwork backdrop for Liquid Glass / Album Tint
    if (theme.usesAlbumTint && blurredArtworkBitmap != null && !blurredArtworkBitmap.isRecycled) {
      Image(
        bitmap = blurredArtworkBitmap.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alpha = if (theme.usesExportSafeGlass) 0.62f else 0.34f,
        modifier = Modifier.fillMaxSize(),
      )
      Box(
        modifier =
          Modifier.fillMaxSize()
            .background(
              Brush.verticalGradient(
                listOf(
                  Color.Black.copy(alpha = 0.22f),
                  Color.Black.copy(alpha = 0.56f),
                ),
              ),
            ),
      )
    }

    // Subtle decorative dot-matrix grid for Nothing OS themes
    if (theme.usesDotMatrixHeader) {
      val dotColor = theme.cardBorder.copy(alpha = if (theme.isDark) 0.45f else 0.65f)
      Canvas(modifier = Modifier.fillMaxSize()) {
        val step = 54f
        var y = 36f
        while (y < size.height) {
          var x = 36f
          while (x < size.width) {
            drawCircle(color = dotColor, radius = 2.4f, center = Offset(x, y))
            x += step
          }
          y += step
        }
      }
    }

    // Soft ambient radial glow orbs for export-safe Liquid Glass
    if (theme.usesExportSafeGlass) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(accentColor.copy(alpha = 0.42f), Color.Transparent),
              center = Offset(size.width * 0.18f, size.height * 0.22f),
              radius = size.width * 0.68f,
            ),
        )
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(Color(0xFF6366F1).copy(alpha = 0.30f), Color.Transparent),
              center = Offset(size.width * 0.85f, size.height * 0.78f),
              radius = size.width * 0.62f,
            ),
        )
      }
    }

    Column(
      modifier = Modifier.fillMaxSize().padding(horizontal = pad, vertical = pad),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      // Top minimal branding header
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(
            modifier =
              Modifier.size(with(density) { 18f.toDp() })
                .clip(CircleShape)
                .background(accentColor),
          )
          Spacer(modifier = Modifier.width(with(density) { 16f.toDp() }))
          Text(
            text = "DANDE MUSIC",
            fontFamily = if (theme.usesDotMatrixHeader) NothingFonts.DotMatrix else NothingFonts.Mono,
            fontSize = labelFontSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp,
            color = theme.secondaryText,
          )
        }
        formatStoryTimestamp(data.lines.firstOrNull()?.timestampMs)?.let { ts ->
          Text(
            text = ts,
            fontFamily = NothingFonts.Mono,
            fontSize = labelFontSize,
            color = theme.secondaryText,
          )
        }
      }

      // Main Lyric Card Surface
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(cardRadius))
            .background(cardFillBrush)
            .border(borderPx, cardBorderBrush, RoundedCornerShape(cardRadius))
            .padding(cardPad),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(with(density) { 36f.toDp() })) {
          // Track header inside card
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
          ) {
            if (artworkBitmap != null && !artworkBitmap.isRecycled) {
              Image(
                bitmap = artworkBitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                  Modifier.size(artSize)
                    .clip(RoundedCornerShape(artRadius))
                    .border(
                      with(density) { 2f.toDp() },
                      Color.White.copy(alpha = if (theme.isDark) 0.16f else 0.08f),
                      RoundedCornerShape(artRadius),
                    ),
              )
            } else {
              Box(
                modifier =
                  Modifier.size(artSize)
                    .clip(RoundedCornerShape(artRadius))
                    .background(accentColor.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = "♪",
                  fontSize = with(density) { 64f.toSp() },
                  color = accentColor,
                )
              }
            }
            Spacer(modifier = Modifier.width(with(density) { 30f.toDp() }))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = data.title,
                fontFamily = NothingFonts.Sans,
                fontWeight = FontWeight.Bold,
                fontSize = titleFontSize,
                lineHeight = titleFontSize * 1.15f,
                color = theme.primaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              Spacer(modifier = Modifier.height(with(density) { 8f.toDp() }))
              Text(
                text = data.artist,
                fontFamily = NothingFonts.Sans,
                fontWeight = FontWeight.Medium,
                fontSize = artistFontSize,
                color = theme.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          // Subtle accent bar
          Box(
            modifier =
              Modifier.width(with(density) { 108f.toDp() })
                .height(with(density) { 6f.toDp() })
                .clip(CircleShape)
                .background(accentColor),
          )

          // 1–4 Lyric Lines (original + optional existing romanized/translated)
          Column(verticalArrangement = Arrangement.spacedBy(with(density) { 28f.toDp() })) {
            data.lines.forEach { line ->
              Column(verticalArrangement = Arrangement.spacedBy(with(density) { 8f.toDp() })) {
                Text(
                  text = line.original,
                  fontFamily = NothingFonts.Sans,
                  fontWeight = FontWeight.Bold,
                  fontSize = lyricFontSize,
                  lineHeight = lyricFontSize * 1.24f,
                  color = theme.primaryText,
                )
                if (showRomanized && !line.romanized.isNullOrBlank()) {
                  Text(
                    text = line.romanized,
                    fontFamily = NothingFonts.Sans,
                    fontWeight = FontWeight.Medium,
                    fontSize = subFontSize,
                    lineHeight = subFontSize * 1.25f,
                    color = theme.secondaryText,
                  )
                }
                if (showTranslated && !line.translated.isNullOrBlank()) {
                  Text(
                    text = line.translated,
                    fontFamily = NothingFonts.Sans,
                    fontStyle = FontStyle.Italic,
                    fontWeight = FontWeight.Normal,
                    fontSize = subFontSize,
                    lineHeight = subFontSize * 1.25f,
                    color = theme.secondaryText.copy(alpha = 0.9f),
                  )
                }
              }
            }
          }
        }
      }

      // Subtle footer caption
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "LYRIC STORY",
          fontFamily = NothingFonts.Mono,
          fontSize = labelFontSize,
          letterSpacing = 2.sp,
          color = theme.secondaryText,
        )
        Text(
          text = "com.music.dande",
          fontFamily = NothingFonts.Mono,
          fontSize = labelFontSize,
          color = theme.secondaryText.copy(alpha = 0.72f),
        )
      }
    }
  }
}
