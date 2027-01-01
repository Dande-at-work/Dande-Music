package echo.music.iad1tya.ui.screens.weekly

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import echo.music.iad1tya.ui.component.GlassEffectConfig
import echo.music.iad1tya.ui.component.LocalAppBackdrop
import echo.music.iad1tya.ui.component.backdrop.backdrops.layerBackdrop
import echo.music.iad1tya.ui.component.backdrop.backdrops.rememberLayerBackdrop
import echo.music.iad1tya.ui.component.isGlassSupported
import echo.music.iad1tya.ui.component.liquidGlass
import echo.music.iad1tya.ui.screens.story.StoryCardTheme
import echo.music.iad1tya.ui.screens.story.extractStoryArtworkPalette
import echo.music.iad1tya.ui.theme.NothingFonts

/**
 * 1080x1920 9:16 Weekly Vibe Receipt card.
 * Designed as an aesthetic music-identity snapshot (no leaderboards or competitive rankings).
 */
@Composable
fun WeeklyVibeReceiptCard(
  data: WeeklyVibeData,
  theme: StoryCardTheme,
  accentArtwork: Bitmap? = null,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val artPalette = remember(accentArtwork, theme) { extractStoryArtworkPalette(accentArtwork, theme) }
  val topBg = if (theme.usesAlbumTint) artPalette.primary else theme.baseColor
  val bottomBg = if (theme.usesAlbumTint) artPalette.secondary else theme.secondaryColor
  val accentColor =
    if (theme.usesAlbumTint && theme == StoryCardTheme.LIQUID_GLASS) artPalette.accent else theme.accent

  val pad = with(density) { 78f.toDp() }
  val cardPad = with(density) { 56f.toDp() }
  val cardRadius = with(density) { 52f.toDp() }
  val borderW = with(density) { 3f.toDp() }

  val titleSp = with(density) { 56f.toSp() }
  val heroStatSp = with(density) { 78f.toSp() }
  val sectionSp = with(density) { 22f.toSp() }
  val rowTitleSp = with(density) { 30f.toSp() }
  val rowMetaSp = with(density) { 23f.toSp() }
  val monoSp = with(density) { 21f.toSp() }

  val bgBrush =
    remember(topBg, bottomBg, accentColor, theme) {
      if (theme.usesAlbumTint) {
        Brush.linearGradient(
          colors = listOf(topBg, bottomBg, accentColor.copy(alpha = 0.25f)),
          start = Offset.Zero,
          end = Offset(1080f, 1920f),
        )
      } else {
        Brush.verticalGradient(listOf(topBg, bottomBg))
      }
    }

  val cardFill =
    remember(theme) {
      if (theme.usesExportSafeGlass) {
        Brush.verticalGradient(
          listOf(Color.White.copy(alpha = 0.16f), Color(0xFF101018).copy(alpha = 0.50f)),
        )
      } else {
        Brush.verticalGradient(listOf(theme.cardSurface, theme.cardSurface))
      }
    }

  val cardBorder =
    remember(theme) {
      if (theme.usesExportSafeGlass) {
        Brush.verticalGradient(
          listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.14f)),
        )
      } else {
        Brush.verticalGradient(listOf(theme.cardBorder, theme.cardBorder))
      }
    }

  val maxBucket = remember(data.dailyBuckets) { (data.dailyBuckets.maxOfOrNull { it.playTimeMs } ?: 0L).coerceAtLeast(1L) }
  val useOpticalGlass = theme.usesExportSafeGlass && isGlassSupported()
  val receiptBackdrop = rememberLayerBackdrop()
  val receiptGlassConfig =
    remember(theme) {
      GlassEffectConfig(
        globalEnabled = true,
        blurRadius = 18f,
        surfaceOpacity = 0.22f,
        vibrancy = 1.25f,
        lensHeight = 0.45f,
        lensAmount = 0.45f,
        depthEffect = true,
        chromaticAberration = true,
      )
    }

  Box(modifier = modifier.fillMaxSize()) {
    Box(
      modifier =
        Modifier.fillMaxSize()
          .then(if (useOpticalGlass) Modifier.layerBackdrop(receiptBackdrop) else Modifier)
          .background(bgBrush),
    ) {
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

      if (theme.usesExportSafeGlass) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(accentColor.copy(alpha = 0.50f), Color.Transparent),
                center = Offset(size.width * 0.2f, size.height * 0.22f),
                radius = size.width * 0.78f,
              ),
          )
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(Color(0xFF0EA5E9).copy(alpha = 0.34f), Color.Transparent),
                center = Offset(size.width * 0.85f, size.height * 0.78f),
                radius = size.width * 0.70f,
              ),
          )
        }
      }
    }

    CompositionLocalProvider(LocalAppBackdrop provides receiptBackdrop) {
    Column(
      modifier = Modifier.fillMaxSize().padding(pad),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      // Header
      Column(verticalArrangement = Arrangement.spacedBy(with(density) { 14f.toDp() })) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
              modifier =
                Modifier.size(with(density) { 18f.toDp() })
                  .clip(CircleShape)
                  .background(accentColor),
            )
            Spacer(modifier = Modifier.width(with(density) { 14f.toDp() }))
            Text(
              text = "DANDE MUSIC",
              fontFamily = if (theme.usesDotMatrixHeader) NothingFonts.DotMatrix else NothingFonts.Mono,
              fontSize = monoSp,
              color = theme.secondaryText,
            )
          }
          Text(
            text = data.bounds.dateRangeLabel.uppercase(),
            fontFamily = NothingFonts.Mono,
            fontSize = monoSp,
            color = theme.secondaryText,
          )
        }
        Text(
          text = "WEEKLY VIBE RECEIPT",
          fontFamily = if (theme.usesDotMatrixHeader) NothingFonts.DotMatrix else NothingFonts.Sans,
          fontWeight = FontWeight.Bold,
          fontSize = titleSp,
          lineHeight = titleSp * 1.08f,
          color = theme.primaryText,
        )
      }

      // Main Receipt Body
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .then(
              if (useOpticalGlass) {
                Modifier.liquidGlass(
                  config = receiptGlassConfig,
                  shape = RoundedCornerShape(cardRadius),
                  applyEdgeEffects = true,
                )
              } else {
                Modifier.clip(RoundedCornerShape(cardRadius))
                  .background(cardFill)
                  .border(borderW, cardBorder, RoundedCornerShape(cardRadius))
              },
            )
            .padding(cardPad),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(with(density) { 34f.toDp() })) {
          // Total listening time + unique counts
          Column {
            Text(
              text = "TIME LISTENED",
              fontFamily = NothingFonts.Mono,
              fontSize = sectionSp,
              color = theme.secondaryText,
            )
            Text(
              text = WeeklyVibeCalculator.formatListenDuration(data.totalPlayTimeMs),
              fontFamily = NothingFonts.Mono,
              fontWeight = FontWeight.Bold,
              fontSize = heroStatSp,
              color = theme.primaryText,
            )
            Spacer(modifier = Modifier.height(with(density) { 10f.toDp() }))
            Row(horizontalArrangement = Arrangement.spacedBy(with(density) { 28f.toDp() })) {
              Text(
                text = "${data.uniqueSongs} SONGS",
                fontFamily = NothingFonts.Mono,
                fontSize = monoSp,
                color = theme.secondaryText,
              )
              Text(
                text = "${data.uniqueArtists} ARTISTS",
                fontFamily = NothingFonts.Mono,
                fontSize = monoSp,
                color = theme.secondaryText,
              )
            }
          }

          ReceiptDivider(theme.cardBorder.copy(alpha = 0.65f))

          // 7-day listening rhythm bar chart
          Column(verticalArrangement = Arrangement.spacedBy(with(density) { 18f.toDp() })) {
            Text(
              text = "DAILY RHYTHM",
              fontFamily = NothingFonts.Mono,
              fontSize = sectionSp,
              color = theme.secondaryText,
            )
            Row(
              modifier = Modifier.fillMaxWidth().height(with(density) { 150f.toDp() }),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.Bottom,
            ) {
              data.dailyBuckets.forEach { bucket ->
                val ratio = (bucket.playTimeMs.toFloat() / maxBucket.toFloat()).coerceIn(0.08f, 1f)
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.Bottom,
                  modifier = Modifier.weight(1f),
                ) {
                  Box(
                    modifier =
                      Modifier.width(with(density) { 46f.toDp() })
                        .height(with(density) { (104f * ratio).toDp() })
                        .clip(RoundedCornerShape(with(density) { 14f.toDp() }))
                        .background(
                          if (bucket.playTimeMs > 0L) accentColor
                          else theme.cardBorder.copy(alpha = 0.45f),
                        ),
                  )
                  Spacer(modifier = Modifier.height(with(density) { 10f.toDp() }))
                  Text(
                    text = bucket.dayLabel,
                    fontFamily = NothingFonts.Mono,
                    fontSize = with(density) { 18f.toSp() },
                    color = theme.secondaryText,
                  )
                }
              }
            }
          }

          ReceiptDivider(theme.cardBorder.copy(alpha = 0.65f))

          // Top 3 Songs & Top 3 Artists
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(with(density) { 28f.toDp() }),
          ) {
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(with(density) { 12f.toDp() }),
            ) {
              Text(
                text = "TOP SONGS",
                fontFamily = NothingFonts.Mono,
                fontSize = sectionSp,
                color = theme.secondaryText,
              )
              data.topSongs.take(3).forEachIndexed { i, song ->
                Text(
                  text = "${i + 1}. ${song.title}",
                  fontFamily = NothingFonts.Sans,
                  fontWeight = FontWeight.SemiBold,
                  fontSize = rowTitleSp,
                  color = theme.primaryText,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(with(density) { 12f.toDp() }),
            ) {
              Text(
                text = "TOP ARTISTS",
                fontFamily = NothingFonts.Mono,
                fontSize = sectionSp,
                color = theme.secondaryText,
              )
              data.topArtists.take(3).forEachIndexed { i, artist ->
                Text(
                  text = "${i + 1}. ${artist.name}",
                  fontFamily = NothingFonts.Sans,
                  fontWeight = FontWeight.SemiBold,
                  fontSize = rowTitleSp,
                  color = theme.primaryText,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }

          // Most Replayed & Discovery highlights
          if (data.mostReplayedTrack != null || data.discoveryTrack != null) {
            ReceiptDivider(theme.cardBorder.copy(alpha = 0.65f))
            Column(verticalArrangement = Arrangement.spacedBy(with(density) { 16f.toDp() })) {
              data.mostReplayedTrack?.let { replay ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "MOST REPLAYED",
                      fontFamily = NothingFonts.Mono,
                      fontSize = monoSp,
                      color = accentColor,
                    )
                    Text(
                      text = "${replay.title} — ${replay.artist}",
                      fontFamily = NothingFonts.Sans,
                      fontWeight = FontWeight.SemiBold,
                      fontSize = rowMetaSp,
                      color = theme.primaryText,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  Text(
                    text = WeeklyVibeCalculator.formatListenDuration(replay.playTimeMs),
                    fontFamily = NothingFonts.Mono,
                    fontSize = monoSp,
                    color = theme.secondaryText,
                  )
                }
              }
              data.discoveryTrack?.let { disc ->
                Column {
                  Text(
                    text = "NEW DISCOVERY",
                    fontFamily = NothingFonts.Mono,
                    fontSize = monoSp,
                    color = accentColor,
                  )
                  Text(
                    text = "${disc.title} — ${disc.artist}",
                    fontFamily = NothingFonts.Sans,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = rowMetaSp,
                    color = theme.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
          }
        }
      }

      // Footer
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "PERSONAL SNAPSHOT · 7 DAYS",
          fontFamily = NothingFonts.Mono,
          fontSize = monoSp,
          color = theme.secondaryText,
        )
        Text(
          text = "DANDE",
          fontFamily = NothingFonts.DotMatrix,
          fontSize = monoSp,
          color = accentColor,
        )
      }
    }
    }
  }
}

@Composable
private fun ReceiptDivider(color: Color) {
  Box(
    modifier =
      Modifier.fillMaxWidth()
        .height(with(LocalDensity.current) { 2f.toDp() })
        .background(color),
  )
}
