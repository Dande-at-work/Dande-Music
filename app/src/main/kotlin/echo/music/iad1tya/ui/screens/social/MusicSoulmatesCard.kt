package echo.music.iad1tya.ui.screens.social

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import echo.music.iad1tya.social.SoulmatesResult
import echo.music.iad1tya.ui.theme.isNothingTheme
import echo.music.iad1tya.ui.theme.nothing

/**
 * Compact Music Soulmates & Shared Blend entry card styled for both Nothing OS and Material 3 themes.
 */
@Composable
fun MusicSoulmatesCard(
  friendName: String,
  optedIn: Boolean,
  pendingRemoteDeletion: Boolean,
  statusMessage: String?,
  result: SoulmatesResult?,
  isLoading: Boolean,
  onToggleOptIn: (Boolean) -> Unit,
  onRetryDeletion: () -> Unit,
  onCreateSharedBlend: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val isNothing = MaterialTheme.isNothingTheme
  val nothingTokens = MaterialTheme.nothing

  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(if (isNothing) nothingTokens.cardRadius else 16.dp),
    color = if (isNothing) nothingTokens.surface1 else MaterialTheme.colorScheme.surfaceContainerHigh,
    border = if (isNothing) BorderStroke(nothingTokens.borderWidth, nothingTokens.border) else null,
  ) {
    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Music Soulmates",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "Mutual opt-in taste match (30-day summary only)",
            style = MaterialTheme.typography.labelSmall,
            color = if (isNothing) nothingTokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = optedIn,
          onCheckedChange = onToggleOptIn,
        )
      }

      if (pendingRemoteDeletion) {
        Spacer(Modifier.height(6.dp))
        Text(
          text = "Sharing paused locally — server deletion pending until you're back online.",
          style = MaterialTheme.typography.bodySmall,
          color = if (isNothing) nothingTokens.accentRed else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onRetryDeletion) {
          Text("Retry Deletion")
        }
      } else if (!statusMessage.isNullOrBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(
          text = statusMessage,
          style = MaterialTheme.typography.bodySmall,
          color = if (isNothing) nothingTokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (optedIn && result != null) {
        Spacer(Modifier.height(8.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "${result.score}% match with $friendName",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = if (isNothing) nothingTokens.accentRed else MaterialTheme.colorScheme.primary,
            )
            val fallbackHint =
              if (result.usedSparseGenreFallback) {
                "Calculated from artists & tracks (genres unavailable)"
              } else {
                "Weighted by artists, genres & tracks"
              }
            Text(
              text = fallbackHint,
              style = MaterialTheme.typography.labelSmall,
              color = if (isNothing) nothingTokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (onCreateSharedBlend != null && !isLoading) {
            Button(
              onClick = onCreateSharedBlend,
              colors =
                if (isNothing) {
                  ButtonDefaults.buttonColors(containerColor = nothingTokens.accentRed)
                } else {
                  ButtonDefaults.buttonColors()
                },
            ) {
              Text("Blend")
            }
          }
        }
        if (result.sharedArtists.isNotEmpty()) {
          Spacer(Modifier.height(4.dp))
          Text(
            text = "Shared artists: ${result.sharedArtists.joinToString(", ")}",
            style = MaterialTheme.typography.bodySmall,
            color = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    }
  }
}
