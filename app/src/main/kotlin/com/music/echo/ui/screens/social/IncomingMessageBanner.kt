package echo.music.iad1tya.ui.screens.social

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import echo.music.iad1tya.social.IncomingDirectMessage
import echo.music.iad1tya.ui.theme.isNothingTheme
import echo.music.iad1tya.ui.theme.nothing
import kotlinx.coroutines.delay

/**
 * Floating top-of-screen in-app personal message pop-up banner.
 * Supports Material 3 and Nothing UI themes, swipe-up dismiss, tap-to-open, and 4s auto-hide.
 */
@Composable
fun IncomingMessageBanner(
  message: IncomingDirectMessage?,
  onDismiss: () -> Unit,
  onClick: (IncomingDirectMessage) -> Unit,
  modifier: Modifier = Modifier,
) {
  LaunchedEffect(message?.messageId) {
    if (message != null) {
      delay(4_000L)
      onDismiss()
    }
  }

  val isNothing = MaterialTheme.isNothingTheme
  val nothingTokens = MaterialTheme.nothing
  val bgColor = if (isNothing) nothingTokens.surface2 else MaterialTheme.colorScheme.surfaceContainerHigh
  val border = if (isNothing) BorderStroke(nothingTokens.borderWidth, nothingTokens.border) else null
  val accentColor = if (isNothing) nothingTokens.accentRed else MaterialTheme.colorScheme.primary
  val textPrimary = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface
  val textSecondary = if (isNothing) nothingTokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant
  val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

  var dragSum by remember(message?.messageId) { mutableFloatStateOf(0f) }

  AnimatedVisibility(
    visible = message != null,
    enter = slideInVertically { -it } + fadeIn(),
    exit = slideOutVertically { -it } + fadeOut(),
    modifier = modifier.fillMaxWidth().padding(top = topInset + 8.dp, start = 14.dp, end = 14.dp),
  ) {
    val active = message ?: return@AnimatedVisibility
    Surface(
      onClick = { onClick(active) },
      color = bgColor,
      border = border,
      shape = RoundedCornerShape(if (isNothing) nothingTokens.cardRadius else 18.dp),
      shadowElevation = 8.dp,
      tonalElevation = if (isNothing) 0.dp else 4.dp,
      modifier =
        Modifier.fillMaxWidth().pointerInput(active.messageId) {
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
        },
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
      ) {
        Box(
          modifier =
            Modifier.size(40.dp)
              .clip(CircleShape)
              .background(accentColor.copy(alpha = 0.16f)),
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
              color = accentColor,
              style = MaterialTheme.typography.titleMedium,
            )
          }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = active.senderName,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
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
              .background(Color(0xFF22C55E)),
        )
      }
    }
  }
}
