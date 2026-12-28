package echo.music.iad1tya.ui.screens.social

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import echo.music.iad1tya.R
import echo.music.iad1tya.social.ChatMessage
import echo.music.iad1tya.social.MAX_SONG_NOTE_LENGTH
import echo.music.iad1tya.social.SocialTrack
import echo.music.iad1tya.social.formatPlaybackTimestamp
import echo.music.iad1tya.ui.theme.NothingFonts
import echo.music.iad1tya.ui.theme.NothingRed

/**
 * Dialog for sharing the currently playing track in a DM.
 * Allows immediate 1-tap sharing without a note/timestamp, OR optionally attaching a
 * personal note (<= 140 chars) and/or an adjustable playback timestamp (`positionMs`).
 */
@Composable
fun ShareTrackNoteDialog(
  track: SocialTrack,
  initialPositionMs: Long,
  onSend: (note: String?, positionMs: Long?) -> Unit,
  onDismiss: () -> Unit,
) {
  var noteText by remember { mutableStateOf("") }
  var includeTimestamp by remember { mutableStateOf(initialPositionMs > 0L) }
  var positionMs by remember { mutableStateOf(initialPositionMs.coerceAtLeast(0L)) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = "Share Song",
        fontWeight = FontWeight.Bold,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Track preview
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (track.thumbnailUrl.isNotBlank()) {
            AsyncImage(
              model = track.thumbnailUrl,
              contentDescription = null,
              contentScale = ContentScale.Crop,
              modifier = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)),
            )
          } else {
            Box(
              modifier =
                Modifier.size(46.dp)
                  .clip(RoundedCornerShape(10.dp))
                  .background(NothingRed.copy(alpha = 0.16f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                painter = painterResource(R.drawable.music_note),
                contentDescription = null,
                tint = NothingRed,
                modifier = Modifier.size(22.dp),
              )
            }
          }
          Spacer(Modifier.width(10.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = track.title,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (track.artist.isNotBlank()) {
              Text(
                text = track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }

        // Optional personal note (<= 140 chars)
        OutlinedTextField(
          value = noteText,
          onValueChange = { if (it.length <= MAX_SONG_NOTE_LENGTH) noteText = it },
          label = { Text("Add a note (optional)") },
          placeholder = { Text("That drop hits different…") },
          maxLines = 3,
          supportingText = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
              Text("${noteText.length}/$MAX_SONG_NOTE_LENGTH", fontFamily = NothingFonts.Mono)
            }
          },
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        )

        // Optional timestamp toggle + quick -10s / +10s adjustments
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          FilterChip(
            selected = includeTimestamp,
            onClick = { includeTimestamp = !includeTimestamp },
            label = {
              val label =
                if (includeTimestamp) {
                  "At ${formatPlaybackTimestamp(positionMs) ?: "00:00"}"
                } else {
                  "Add timestamp"
                }
              Text(label, fontFamily = NothingFonts.Mono, fontSize = 12.sp)
            },
          )
          if (includeTimestamp) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              TextButton(onClick = { positionMs = (positionMs - 10_000L).coerceAtLeast(0L) }) {
                Text("-10s", fontFamily = NothingFonts.Mono)
              }
              TextButton(onClick = { positionMs += 10_000L }) {
                Text("+10s", fontFamily = NothingFonts.Mono)
              }
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSend(
            noteText.trim().takeIf { it.isNotEmpty() },
            if (includeTimestamp) positionMs else null,
          )
          onDismiss()
        },
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(containerColor = NothingRed, contentColor = Color.White),
      ) {
        Text("Send", fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel")
      }
    },
  )
}

/**
 * DM card rendering both legacy `TYPE_TRACK_SHARE` and timestamped `TYPE_TRACK_NOTE` messages.
 */
@Composable
fun TrackNoteMessageCard(
  message: ChatMessage,
  isMe: Boolean,
  cardColor: Color,
  border: BorderStroke?,
  accentColor: Color,
  textPrimary: Color,
  textSecondary: Color,
  onPlayAt: (videoId: String, positionMs: Long?) -> Unit,
) {
  val track = message.trackData
  val videoId = track?.videoId.orEmpty()
  val timestampLabel = formatPlaybackTimestamp(message.positionMs)
  val noteText =
    if (message.type == ChatMessage.TYPE_TRACK_NOTE) {
      message.text.takeIf { it.isNotBlank() }
    } else {
      null
    }

  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
  ) {
    Surface(
      color = cardColor,
      border = border,
      shape = RoundedCornerShape(18.dp),
      modifier =
        Modifier.widthIn(max = 296.dp)
          .clip(RoundedCornerShape(18.dp))
          .clickable(enabled = videoId.isNotBlank()) { onPlayAt(videoId, message.positionMs) },
    ) {
      Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (!track?.thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
              model = track!!.thumbnailUrl,
              contentDescription = null,
              contentScale = ContentScale.Crop,
              modifier = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)),
            )
          } else {
            Box(
              modifier =
                Modifier.size(46.dp)
                  .clip(RoundedCornerShape(10.dp))
                  .background(accentColor.copy(alpha = 0.16f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                painter = painterResource(R.drawable.music_note),
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(22.dp),
              )
            }
          }
          Spacer(Modifier.width(10.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = track?.title?.ifBlank { message.text } ?: message.text,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold,
              color = textPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            track?.artist?.takeIf { it.isNotBlank() }?.let { artist ->
              Text(
                text = artist,
                style = MaterialTheme.typography.bodySmall,
                color = textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            if (timestampLabel != null) {
              Spacer(Modifier.height(4.dp))
              Surface(
                color = accentColor.copy(alpha = 0.16f),
                shape = CircleShape,
              ) {
                Text(
                  text = "♪ $timestampLabel",
                  fontFamily = NothingFonts.Mono,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                  color = accentColor,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
              }
            }
          }
          if (videoId.isNotBlank()) {
            IconButton(
              onClick = { onPlayAt(videoId, message.positionMs) },
              modifier = Modifier.size(34.dp),
            ) {
              Icon(
                painter = painterResource(R.drawable.play),
                contentDescription = "Play track",
                tint = accentColor,
                modifier = Modifier.size(20.dp),
              )
            }
          }
        }

        if (noteText != null) {
          Text(
            text = noteText,
            style = MaterialTheme.typography.bodyMedium,
            color = textPrimary,
          )
        }
      }
    }
  }
}
