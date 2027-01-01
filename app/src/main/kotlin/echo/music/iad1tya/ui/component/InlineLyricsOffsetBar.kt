package echo.music.iad1tya.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import echo.music.iad1tya.R
import echo.music.iad1tya.ui.theme.LocalIsNothingTheme
import echo.music.iad1tya.ui.theme.LocalNothingTokens
import echo.music.iad1tya.ui.theme.NothingFonts
import echo.music.iad1tya.ui.theme.NothingRed
import java.util.Locale
import kotlin.math.abs

const val INLINE_LYRICS_OFFSET_MIN_MS = -10_000
const val INLINE_LYRICS_OFFSET_MAX_MS = 10_000
const val INLINE_LYRICS_STEP_FINE_MS = 50
const val INLINE_LYRICS_STEP_COARSE_MS = 500

/** Adjusts and clamps a track's lyrics timing offset in milliseconds. */
fun adjustLyricsOffsetMs(currentMs: Int, deltaMs: Int): Int =
  (currentMs + deltaMs).coerceIn(INLINE_LYRICS_OFFSET_MIN_MS, INLINE_LYRICS_OFFSET_MAX_MS)

/** Formats a millisecond offset as signed seconds (e.g. "+0.50s", "-0.05s", "0.00s"). */
fun formatLyricsOffsetSeconds(offsetMs: Int): String {
  val clamped = offsetMs.coerceIn(INLINE_LYRICS_OFFSET_MIN_MS, INLINE_LYRICS_OFFSET_MAX_MS)
  val absSec = abs(clamped) / 1000.0
  val formatted = String.format(Locale.US, "%.2f", absSec)
  return when {
    clamped > 0 -> "+${formatted}s"
    clamped < 0 -> "-${formatted}s"
    else -> "0.00s"
  }
}

/** Compact floating chip used to toggle inline lyrics calibration on the lyrics screen. */
@Composable
fun InlineLyricsOffsetChip(
  offsetMs: Int,
  enabled: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isNothing = LocalIsNothingTheme.current
  val nothingTokens = LocalNothingTokens.current
  val containerColor =
    if (isNothing) nothingTokens.surface1 else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
  val contentColor =
    when {
      !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
      isNothing && offsetMs != 0 -> NothingRed
      isNothing -> nothingTokens.textPrimary
      offsetMs != 0 -> MaterialTheme.colorScheme.primary
      else -> MaterialTheme.colorScheme.onSurface
    }
  val border =
    when {
      isNothing -> BorderStroke(1.dp, nothingTokens.border)
      offsetMs != 0 -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
      else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }

  Surface(
    color = containerColor,
    shape = CircleShape,
    border = border,
    modifier = modifier.clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
      modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
    ) {
      Icon(
        painter = painterResource(R.drawable.timer),
        contentDescription = "Lyrics timing",
        tint = contentColor,
        modifier = Modifier.size(16.dp),
      )
      Text(
        text = if (offsetMs != 0) formatLyricsOffsetSeconds(offsetMs) else "Sync",
        style = MaterialTheme.typography.labelSmall,
        fontFamily = if (isNothing || offsetMs != 0) NothingFonts.Mono else null,
        fontWeight = FontWeight.SemiBold,
        color = contentColor,
        maxLines = 1,
      )
    }
  }
}

/** Inline live-preview lyrics timing calibration bar anchored directly on the lyrics screen. */
@Composable
fun InlineLyricsOffsetBar(
  visible: Boolean,
  offsetMs: Int,
  enabled: Boolean,
  onAdjust: (deltaMs: Int) -> Unit,
  onReset: () -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isNothing = LocalIsNothingTheme.current
  val nothingTokens = LocalNothingTokens.current
  val containerColor =
    if (isNothing) nothingTokens.surface1 else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f)
  val border =
    if (isNothing) {
      BorderStroke(1.dp, nothingTokens.border)
    } else {
      BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
  val primaryText = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface
  val secondaryText = if (isNothing) nothingTokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant
  val accentColor = if (isNothing) NothingRed else MaterialTheme.colorScheme.primary

  AnimatedVisibility(
    visible = visible,
    enter = slideInVertically { it } + fadeIn(),
    exit = slideOutVertically { it } + fadeOut(),
    modifier = modifier,
  ) {
    Surface(
      color = containerColor,
      shape = RoundedCornerShape(20.dp),
      border = border,
      shadowElevation = if (isNothing) 0.dp else 6.dp,
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(start = 6.dp),
          ) {
            Icon(
              painter = painterResource(R.drawable.timer),
              contentDescription = null,
              tint = accentColor,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = if (isNothing) "LYRICS SYNC · LIVE" else "Lyrics Sync · Live",
              style = MaterialTheme.typography.labelMedium,
              fontFamily = if (isNothing) NothingFonts.Mono else null,
              fontWeight = FontWeight.SemiBold,
              color = primaryText,
            )
          }

          Row(verticalAlignment = Alignment.CenterVertically) {
            if (offsetMs != 0 && enabled) {
              TextButton(
                onClick = onReset,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
              ) {
                Icon(
                  painter = painterResource(R.drawable.replay),
                  contentDescription = "Reset offset",
                  tint = accentColor,
                  modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                  text = "Reset",
                  style = MaterialTheme.typography.labelSmall,
                  color = accentColor,
                )
              }
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
              Icon(
                painter = painterResource(R.drawable.close),
                contentDescription = "Close lyrics sync",
                tint = secondaryText,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          OffsetStepButton(
            label = "-0.5s",
            enabled = enabled && offsetMs > INLINE_LYRICS_OFFSET_MIN_MS,
            accent = false,
            onClick = { onAdjust(-INLINE_LYRICS_STEP_COARSE_MS) },
            modifier = Modifier.weight(1f),
          )
          OffsetStepButton(
            label = "-0.05s",
            enabled = enabled && offsetMs > INLINE_LYRICS_OFFSET_MIN_MS,
            accent = false,
            onClick = { onAdjust(-INLINE_LYRICS_STEP_FINE_MS) },
            modifier = Modifier.weight(1f),
          )
          Text(
            text = formatLyricsOffsetSeconds(offsetMs),
            fontFamily = NothingFonts.Mono,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = if (offsetMs != 0) accentColor else primaryText,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.weight(1.15f),
          )
          OffsetStepButton(
            label = "+0.05s",
            enabled = enabled && offsetMs < INLINE_LYRICS_OFFSET_MAX_MS,
            accent = true,
            onClick = { onAdjust(INLINE_LYRICS_STEP_FINE_MS) },
            modifier = Modifier.weight(1f),
          )
          OffsetStepButton(
            label = "+0.5s",
            enabled = enabled && offsetMs < INLINE_LYRICS_OFFSET_MAX_MS,
            accent = true,
            onClick = { onAdjust(INLINE_LYRICS_STEP_COARSE_MS) },
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }
}

@Composable
private fun OffsetStepButton(
  label: String,
  enabled: Boolean,
  accent: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isNothing = LocalIsNothingTheme.current
  val nothingTokens = LocalNothingTokens.current
  val bg =
    when {
      isNothing -> nothingTokens.surface2
      accent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
      else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
    }
  val fg =
    when {
      !enabled -> Color.Gray
      isNothing -> nothingTokens.textPrimary
      accent -> MaterialTheme.colorScheme.onPrimaryContainer
      else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
  TextButton(
    onClick = onClick,
    enabled = enabled,
    shape = RoundedCornerShape(10.dp),
    colors = ButtonDefaults.textButtonColors(containerColor = bg, contentColor = fg),
    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
    modifier = modifier,
  ) {
    Text(
      text = label,
      fontFamily = NothingFonts.Mono,
      fontSize = 11.sp,
      fontWeight = FontWeight.SemiBold,
      maxLines = 1,
    )
  }
}
