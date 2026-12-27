package echo.music.iad1tya.ui.screens.social

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import echo.music.iad1tya.ui.theme.isNothingTheme
import echo.music.iad1tya.ui.theme.nothing
import kotlinx.coroutines.delay

/** Unified banner payload for both Personal DMs and Listen Together Room Chat pop-ups. */
data class FloatingBannerNotification(
  val id: String,
  val senderId: String,
  val senderName: String,
  val senderAvatarUrl: String? = null,
  val previewText: String,
  val isRoomChat: Boolean = false,
)

/**
 * Global floating top-of-screen message pop-up banner for Personal DMs and Listen Together Room
 * Chat. Adapts cleanly across all Dande Music themes:
 * - Nothing OS Dark / Light (flat #111111 / crisp light, 1dp #2A2A2D border, #D71921 accent)
 * - Pure Black OLED (#000000 surface, 1dp outlineVariant border, primary accent)
 * - Liquid Glass (frosted translucent blur on Android 12+, specular 1dp gradient border, soft shadow)
 * - Material 3 / Material You (surfaceContainerHigh elevated pill, 1dp outlineVariant border)
 */
@Composable
fun IncomingMessageBanner(
  notification: FloatingBannerNotification?,
  onDismiss: () -> Unit,
  onClick: (FloatingBannerNotification) -> Unit,
  modifier: Modifier = Modifier,
  pureBlack: Boolean = false,
  useLiquidGlass: Boolean = false,
) {
  LaunchedEffect(notification?.id) {
    if (notification != null) {
      delay(4_000L)
      onDismiss()
    }
  }

  val isNothing = MaterialTheme.isNothingTheme
  val nothingTokens = MaterialTheme.nothing
  val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

  val nothingRed = Color(0xFFD71921)
  val accentColor =
    when {
      isNothing -> nothingRed
      else -> MaterialTheme.colorScheme.primary
    }
  val textPrimary = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface
  val textSecondary =
    if (isNothing) nothingTokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant

  val shape =
    when {
      isNothing -> RoundedCornerShape(nothingTokens.cardRadius)
      useLiquidGlass -> RoundedCornerShape(24.dp)
      else -> RoundedCornerShape(22.dp)
    }

  val elevation =
    when {
      isNothing -> 0.dp
      pureBlack -> 2.dp
      useLiquidGlass -> 14.dp
      else -> 8.dp
    }

  val borderBrush: Brush =
    when {
      isNothing -> {
        val line = if (isDark) Color(0xFF2A2A2D) else Color(0xFFD4D4D8)
        Brush.verticalGradient(listOf(line, line))
      }
      pureBlack -> {
        val line = MaterialTheme.colorScheme.outlineVariant
        Brush.verticalGradient(listOf(line, line))
      }
      useLiquidGlass -> {
        if (isDark) {
          Brush.verticalGradient(
            listOf(
              Color.White.copy(alpha = 0.40f),
              Color.White.copy(alpha = 0.12f),
              accentColor.copy(alpha = 0.28f),
            ),
          )
        } else {
          Brush.verticalGradient(
            listOf(
              Color.White.copy(alpha = 0.95f),
              Color.Black.copy(alpha = 0.08f),
              accentColor.copy(alpha = 0.22f),
            ),
          )
        }
      }
      else -> {
        val line = MaterialTheme.colorScheme.outlineVariant
        Brush.verticalGradient(listOf(line, line))
      }
    }

  val surfaceBrush: Brush =
    when {
      isNothing -> {
        val bg = if (isDark) Color(0xFF111111) else Color(0xFFFFFFFF)
        Brush.verticalGradient(listOf(bg, bg))
      }
      pureBlack -> {
        Brush.verticalGradient(listOf(Color.Black, Color.Black))
      }
      useLiquidGlass -> {
        if (isDark) {
          Brush.verticalGradient(
            listOf(
              Color(0xFF1E222B).copy(alpha = 0.78f),
              Color(0xFF12141A).copy(alpha = 0.86f),
            ),
          )
        } else {
          Brush.verticalGradient(
            listOf(
              Color.White.copy(alpha = 0.84f),
              Color(0xFFF1F5F9).copy(alpha = 0.90f),
            ),
          )
        }
      }
      else -> {
        val bg = MaterialTheme.colorScheme.surfaceContainerHigh
        Brush.verticalGradient(listOf(bg, bg))
      }
    }

  var dragSum by remember(notification?.id) { mutableFloatStateOf(0f) }

  AnimatedVisibility(
    visible = notification != null,
    enter = slideInVertically { -it } + fadeIn(),
    exit = slideOutVertically { -it } + fadeOut(),
    modifier =
      modifier.fillMaxWidth().statusBarsPadding().padding(top = 8.dp, start = 14.dp, end = 14.dp),
  ) {
    val active = notification ?: return@AnimatedVisibility
    val badgeLabel = if (active.isRoomChat) "Room Chat" else "DM"
    val badgeColor =
      when {
        isNothing -> nothingRed
        active.isRoomChat -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.primary
      }
    val badgeBg =
      when {
        isNothing -> nothingRed.copy(alpha = 0.16f)
        active.isRoomChat -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
      }
    val badgeText =
      when {
        isNothing -> nothingRed
        active.isRoomChat -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
      }

    Box(
      modifier =
        Modifier.fillMaxWidth()
          .shadow(elevation = elevation, shape = shape, clip = false)
          .clip(shape)
          .pointerInput(active.id) {
            detectVerticalDragGestures(
              onDragEnd = {
                if (dragSum < -36f) onDismiss()
                dragSum = 0f
              },
              onDragCancel = { dragSum = 0f },
              onVerticalDrag = { _, dragAmount ->
                if (dragAmount < 0f) dragSum += dragAmount
              },
            )
          }
          .clickable { onClick(active) },
    ) {
      // Backdrop layer (frosted blur only when Liquid Glass is active on Android 12+)
      Box(
        modifier =
          Modifier.matchParentSize()
            .then(
              if (useLiquidGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(20.dp)
              } else {
                Modifier
              },
            )
            .background(surfaceBrush),
      )
      // Foreground content & 1dp border
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .border(BorderStroke(1.dp, borderBrush), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
      ) {
        Box(
          modifier =
            Modifier.size(40.dp)
              .clip(CircleShape)
              .background(badgeColor.copy(alpha = 0.16f)),
          contentAlignment = Alignment.Center,
        ) {
          if (!active.senderAvatarUrl.isNullOrBlank()) {
            AsyncImage(
              model = active.senderAvatarUrl,
              contentDescription = active.senderName,
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
          } else {
            Text(
              text = active.senderName.take(1).uppercase().ifBlank { "?" },
              fontWeight = FontWeight.Bold,
              color = badgeColor,
              style = MaterialTheme.typography.titleMedium,
            )
          }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = active.senderName,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = textPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f, fill = false),
            )
            Surface(
              shape = RoundedCornerShape(999.dp),
              color = badgeBg,
            ) {
              Text(
                text = badgeLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = badgeText,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
              )
            }
          }
          Text(
            text = active.previewText,
            style = MaterialTheme.typography.bodySmall,
            color = textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Spacer(Modifier.width(8.dp))
        Box(
          modifier =
            Modifier.size(8.dp)
              .clip(CircleShape)
              .background(badgeColor),
        )
      }
    }
  }
}
