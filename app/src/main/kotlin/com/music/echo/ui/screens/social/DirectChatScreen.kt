package echo.music.iad1tya.ui.screens.social

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import echo.music.iad1tya.LocalListenTogetherManager
import echo.music.iad1tya.LocalPlayerAwareWindowInsets
import echo.music.iad1tya.LocalPlayerConnection
import echo.music.iad1tya.R
import echo.music.iad1tya.social.ChatMessage
import echo.music.iad1tya.social.SocialTrack
import echo.music.iad1tya.social.SocialViewModel
import echo.music.iad1tya.ui.theme.isNothingTheme
import echo.music.iad1tya.ui.theme.nothing
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectChatScreen(
  navController: NavController,
  friendUid: String,
  friendName: String,
  viewModel: SocialViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val listenTogetherManager = LocalListenTogetherManager.current
  val playerConnection = LocalPlayerConnection.current
  val mediaMetadata by (playerConnection?.mediaMetadata?.collectAsState() ?: remember { mutableStateOf(null) })

  val uid by viewModel.uid.collectAsState()
  val currentUser by viewModel.currentUser.collectAsState()
  val messages by viewModel.messages.collectAsState()
  val roomState by (listenTogetherManager?.roomState?.collectAsState() ?: remember { mutableStateOf(null) })
  val localDatabase = echo.music.iad1tya.LocalDatabase.current
  val soulmatesOptedIn by viewModel.soulmatesOptedIn.collectAsState()
  val soulmatesPendingDeletion by viewModel.soulmatesPendingDeletion.collectAsState()
  val soulmatesResult by viewModel.soulmatesResult.collectAsState()
  val soulmatesStatus by viewModel.soulmatesStatus.collectAsState()
  val soulmatesLoading by viewModel.soulmatesLoading.collectAsState()
  val myTasteSnapshot by viewModel.myTasteSnapshot.collectAsState()
  val friendTasteSnapshot by viewModel.friendTasteSnapshot.collectAsState()
  val togetherTotals by viewModel.togetherTotals.collectAsState()
  val friendTogether = togetherTotals[friendUid]

  LaunchedEffect(listenTogetherManager, viewModel) {
    listenTogetherManager?.onFriendshipSegmentCommitted = { segId, fUid, room, endedAt, durationMs ->
      viewModel.enqueueTogetherSegment(
        segmentId = segId,
        friendUid = fUid,
        roomCode = room,
        endedAtEpochMs = endedAt,
        durationMs = durationMs,
      )
    }
  }

  LaunchedEffect(friendUid, uid) {
    if (uid != null) {
      viewModel.refreshSoulmates(friendUid, mySnapshot = myTasteSnapshot)
    }
  }

  val isNothing = MaterialTheme.isNothingTheme
  val nothingTokens = MaterialTheme.nothing
  val bgColor = if (isNothing) nothingTokens.canvas else MaterialTheme.colorScheme.surface
  val surface1 = if (isNothing) nothingTokens.surface1 else MaterialTheme.colorScheme.surfaceVariant
  val surface2 = if (isNothing) nothingTokens.surface2 else MaterialTheme.colorScheme.primaryContainer
  val border = if (isNothing) BorderStroke(nothingTokens.borderWidth, nothingTokens.border) else null
  val accentColor = if (isNothing) nothingTokens.accentRed else MaterialTheme.colorScheme.primary
  val textPrimary = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface
  val textSecondary = if (isNothing) nothingTokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant

  var inputText by remember { mutableStateOf("") }
  var showShareTrackDialog by remember { mutableStateOf(false) }
  val listState = rememberLazyListState()
  val playbackScope = androidx.compose.runtime.rememberCoroutineScope()
  val trackNoteCoordinator =
    remember(playerConnection, playbackScope) {
      playerConnection?.let { pc ->
        echo.music.iad1tya.social.TrackNotePlaybackCoordinator(
          scope = playbackScope,
          bridge =
            object : echo.music.iad1tya.social.TrackPlaybackBridge {
              override val currentTrackId: String?
                get() = pc.mediaMetadata.value?.id

              override val stateFlow =
                kotlinx.coroutines.flow.combine(pc.mediaMetadata, pc.playbackState) { meta, state ->
                  echo.music.iad1tya.social.PlaybackReadyState(
                    trackId = meta?.id,
                    isReady = state == androidx.media3.common.Player.STATE_READY,
                  )
                }

              override fun playTrackById(videoId: String) {
                pc.playQueue(
                  echo.music.iad1tya.playback.queues.YouTubeQueue(
                    endpoint = com.music.innertube.models.WatchEndpoint(videoId = videoId),
                  ),
                )
              }

              override fun seekTo(positionMs: Long) {
                pc.seekTo(positionMs)
              }

              override fun play() {
                pc.play()
              }
            },
        )
      }
    }

  androidx.compose.runtime.DisposableEffect(trackNoteCoordinator) {
    onDispose { trackNoteCoordinator?.cancel() }
  }

  LaunchedEffect(friendUid) {
    viewModel.observeChatWith(friendUid)
  }

  LaunchedEffect(messages.size) {
    if (messages.isNotEmpty()) {
      listState.animateScrollToItem(messages.size - 1)
    }
  }

  Scaffold(
    containerColor = bgColor,
    contentWindowInsets = LocalPlayerAwareWindowInsets.current,
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = friendName,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        },
        navigationIcon = {
          IconButton(onClick = { navController.navigateUp() }) {
            Icon(
              painter = painterResource(R.drawable.arrow_back),
              contentDescription = "Back",
              tint = textPrimary,
            )
          }
        },
        actions = {
          // Open ShareTrackNoteDialog (1-tap share OR optional note + timestamp)
          if (mediaMetadata != null) {
            IconButton(
              onClick = { showShareTrackDialog = true },
            ) {
              Icon(
                painter = painterResource(R.drawable.music_note),
                contentDescription = "Share current song",
                tint = textPrimary,
              )
            }
          }
          // Quick send active Listen Together room invite
          roomState?.roomCode?.let { activeCode ->
            IconButton(
              onClick = {
                listenTogetherManager?.bindFriendToRoom(activeCode, friendUid)
                viewModel.sendRoomInvite(friendUid, activeCode)
              },
            ) {
              Icon(
                painter = painterResource(R.drawable.group),
                contentDescription = "Send room invite",
                tint = accentColor,
              )
            }
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = bgColor),
      )
    },
    bottomBar = {
      Surface(
        color = surface1,
        border = border,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.fillMaxWidth().imePadding().padding(14.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
          OutlinedTextField(
            value = inputText,
            onValueChange = { inputText = it },
            placeholder = { Text("Message…", color = textSecondary) },
            singleLine = false,
            maxLines = 4,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                focusedTextColor = textPrimary,
                unfocusedTextColor = textPrimary,
                cursorColor = accentColor,
              ),
            modifier = Modifier.weight(1f),
          )
          FloatingActionButton(
            onClick = {
              if (inputText.isNotBlank()) {
                viewModel.sendText(friendUid, inputText)
                inputText = ""
              }
            },
            shape = CircleShape,
            containerColor = accentColor,
            contentColor = Color.White,
            elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp),
            modifier = Modifier.size(46.dp),
          ) {
            Icon(
              painter = painterResource(R.drawable.send_chat),
              contentDescription = "Send",
              modifier = Modifier.size(22.dp),
            )
          }
        }
      }
    },
  ) { padding ->
    Column(
      modifier = Modifier.fillMaxSize().padding(padding).background(bgColor),
    ) {
      Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(if (isNothing) nothingTokens.cardRadius else 12.dp),
        color = surface1,
        border = border,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text =
                when {
                  friendTogether != null && friendTogether.pendingLocalMs > 0L ->
                    "Together Hours (sync pending)"
                  else -> "Together Hours"
                },
              style = MaterialTheme.typography.labelMedium,
              color = textSecondary,
            )
            if (friendTogether == null || friendTogether.displayTotalMs <= 0L) {
              Text(
                text = "Listen in a room together to track shared hours",
                style = MaterialTheme.typography.labelSmall,
                color = textSecondary.copy(alpha = 0.78f),
              )
            }
          }
          Text(
            text =
              if (friendTogether != null && friendTogether.displayTotalMs > 0L) {
                echo.music.iad1tya.listentogether.TogetherSessionAccumulator.formatDuration(
                  friendTogether.displayTotalMs,
                )
              } else {
                "0m"
              },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color =
              if (friendTogether != null && friendTogether.displayTotalMs > 0L) {
                accentColor
              } else {
                textSecondary
              },
          )
        }
      }
      MusicSoulmatesCard(
        friendName = friendName,
        optedIn = soulmatesOptedIn,
        pendingRemoteDeletion = soulmatesPendingDeletion,
        statusMessage = soulmatesStatus,
        result = soulmatesResult,
        isLoading = soulmatesLoading,
        onToggleOptIn = { enabled ->
          viewModel.setSoulmatesOptIn(enabled, friendUid, mySnapshot = myTasteSnapshot)
        },
        onRetryDeletion = { viewModel.retrySoulmatesDeletion() },
        onCreateSharedBlend = {
          playbackScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val generator =
              echo.music.iad1tya.social.SharedBlendGenerator(
                store = echo.music.iad1tya.social.RoomLocalBlendPlaylistStore(localDatabase),
              )
            val outcome =
              runCatching {
                generator.generateAndSaveLocally(
                  friendUid = friendUid,
                  friendName = friendName,
                  userATracks = myTasteSnapshot?.topTracks.orEmpty(),
                  userBTracks = friendTasteSnapshot?.topTracks.orEmpty(),
                )
              }.getOrElse {
                echo.music.iad1tya.social.SharedBlendResult.NoEligibleTracks(
                  it.message ?: "Could not create Shared Blend right now.",
                )
              }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
              val msg =
                when (outcome) {
                  is echo.music.iad1tya.social.SharedBlendResult.Created -> outcome.message
                  is echo.music.iad1tya.social.SharedBlendResult.NoEligibleTracks -> outcome.message
                }
              Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
          }
        },
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      )
      Box(
        modifier = Modifier.weight(1f).fillMaxWidth(),
      ) {
      if (messages.isEmpty()) {
        Box(
          modifier = Modifier.fillMaxSize().padding(24.dp),
          contentAlignment = Alignment.Center,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
              text = "Say hi or share a song",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold,
              color = textPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
              text = "Tap the note icon in the top bar while a track is playing to drop a timestamped Song Note.",
              style = MaterialTheme.typography.bodySmall,
              color = textSecondary,
              textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
          }
        }
      } else {
        LazyColumn(
          state = listState,
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          items(messages, key = { it.messageId }) { msg ->
            val isMe = msg.senderId == uid
            when (msg.type) {
              ChatMessage.TYPE_ROOM_INVITE -> {
                RoomInviteCard(
                  message = msg,
                  isMe = isMe,
                  cardColor = if (isMe) surface2 else surface1,
                  border = border,
                  accentColor = accentColor,
                  textPrimary = textPrimary,
                  textSecondary = textSecondary,
                  onJoinRoom = { code ->
                    if (listenTogetherManager != null) {
                      val joinName = currentUser?.displayName?.ifBlank { "Dande Listener" } ?: "Dande Listener"
                      listenTogetherManager.connect()
                      listenTogetherManager.bindFriendToRoom(code, friendUid)
                      listenTogetherManager.joinRoom(code, joinName)
                      navController.navigate("listen_together_from_topbar")
                    } else {
                      Toast.makeText(context, "Listen Together not available", Toast.LENGTH_SHORT).show()
                    }
                  },
                )
              }
              ChatMessage.TYPE_TRACK_NOTE, ChatMessage.TYPE_TRACK_SHARE -> {
                TrackNoteMessageCard(
                  message = msg,
                  isMe = isMe,
                  cardColor = if (isMe) surface2 else surface1,
                  border = border,
                  accentColor = accentColor,
                  textPrimary = textPrimary,
                  textSecondary = textSecondary,
                  onPlayAt = { videoId, posMs ->
                    trackNoteCoordinator?.playAndSeek(videoId, posMs)
                  },
                )
              }
              else -> {
                Column(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
                ) {
                  Surface(
                    color = if (isMe) surface2 else surface1,
                    border = border,
                    shape =
                      RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = 18.dp,
                        bottomStart = if (isMe) 18.dp else 4.dp,
                        bottomEnd = if (isMe) 4.dp else 18.dp,
                      ),
                    modifier = Modifier.widthIn(max = 280.dp),
                  ) {
                    Text(
                      text = msg.text,
                      color = textPrimary,
                      style = MaterialTheme.typography.bodyMedium,
                      modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }
      }
    }
  }

  if (showShareTrackDialog && mediaMetadata != null) {
    val meta = mediaMetadata!!
    val track =
      SocialTrack(
        title = meta.title,
        artist = meta.artists.joinToString(", ") { it.name },
        thumbnailUrl = meta.thumbnailUrl ?: "",
        videoId = meta.id,
        updatedAt = System.currentTimeMillis(),
      )
    ShareTrackNoteDialog(
      track = track,
      initialPositionMs = playerConnection?.displayPosition ?: 0L,
      onSend = { note, positionMs ->
        if (note.isNullOrBlank() && positionMs == null) {
          viewModel.sendTrackShare(friendUid = friendUid, track = track)
        } else {
          viewModel.sendTrackNote(
            friendUid = friendUid,
            track = track,
            note = note,
            positionMs = positionMs,
          )
        }
      },
      onDismiss = { showShareTrackDialog = false },
    )
  }
}

@Composable
private fun RoomInviteCard(
  message: ChatMessage,
  isMe: Boolean,
  cardColor: Color,
  border: BorderStroke?,
  accentColor: Color,
  textPrimary: Color,
  textSecondary: Color,
  onJoinRoom: (String) -> Unit,
) {
  val code = message.roomCode ?: ""
  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
  ) {
    Surface(
      color = cardColor,
      border = border ?: BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
      shape = RoundedCornerShape(20.dp),
      modifier = Modifier.widthIn(max = 290.dp),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "LISTEN TOGETHER INVITE",
          style = MaterialTheme.typography.labelSmall,
          fontWeight = FontWeight.Bold,
          color = accentColor,
        )
        Text(
          text = "${message.roomHostName ?: "A friend"} invited you to Room $code",
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.SemiBold,
          color = textPrimary,
        )
        if (!isMe && code.isNotBlank()) {
          Button(
            onClick = { onJoinRoom(code) },
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text("Join Room", fontWeight = FontWeight.Bold)
          }
        }
      }
    }
  }
}

@Composable
private fun TrackShareCard(
  message: ChatMessage,
  isMe: Boolean,
  cardColor: Color,
  border: BorderStroke?,
  accentColor: Color,
  textPrimary: Color,
  textSecondary: Color,
) {
  val track = message.trackData
  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
  ) {
    Surface(
      color = cardColor,
      border = border,
      shape = RoundedCornerShape(18.dp),
      modifier = Modifier.widthIn(max = 290.dp),
    ) {
      Row(
        modifier = Modifier.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          painter = painterResource(R.drawable.music_note),
          contentDescription = null,
          tint = accentColor,
          modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column {
          Text(
            text = track?.title ?: message.text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          track?.artist?.takeIf { it.isNotBlank() }?.let {
            Text(
              text = it,
              style = MaterialTheme.typography.bodySmall,
              color = textSecondary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}
