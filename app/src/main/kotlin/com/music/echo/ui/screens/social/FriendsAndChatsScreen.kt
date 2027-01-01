package echo.music.iad1tya.ui.screens.social

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.layout.ContentScale
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.music.innertube.models.WatchEndpoint
import echo.music.iad1tya.LocalListenTogetherManager
import echo.music.iad1tya.LocalPlayerAwareWindowInsets
import echo.music.iad1tya.LocalPlayerConnection
import echo.music.iad1tya.R
import echo.music.iad1tya.playback.queues.YouTubeQueue
import echo.music.iad1tya.social.FriendEntry
import echo.music.iad1tya.social.FriendRequest
import echo.music.iad1tya.social.SocialUser
import echo.music.iad1tya.social.SocialViewModel
import echo.music.iad1tya.social.formatLastActive
import echo.music.iad1tya.social.generateFriendCode
import echo.music.iad1tya.ui.theme.isNothingTheme
import echo.music.iad1tya.ui.theme.nothing
import java.net.URLEncoder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendsAndChatsScreen(
  navController: NavController,
  viewModel: SocialViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val uid by viewModel.uid.collectAsState()
  val firebaseUser by viewModel.firebaseUser.collectAsState()
  val backendAuthStatus by viewModel.backendAuthStatus.collectAsState()
  val currentUser by viewModel.currentUser.collectAsState()
  val needsOnboarding by viewModel.needsOnboarding.collectAsState()
  val isLoading by viewModel.isLoading.collectAsState()
  val friends by viewModel.friends.collectAsState()
  val musicStatuses by viewModel.musicStatuses.collectAsState()
  val togetherTotals by viewModel.togetherTotals.collectAsState()
  val musicStatusesUnavailable by viewModel.musicStatusesUnavailable.collectAsState()
  val listenTogetherManager = LocalListenTogetherManager.current

  LaunchedEffect(firebaseUser?.uid, backendAuthStatus) {
    if (firebaseUser != null &&
      backendAuthStatus != echo.music.iad1tya.social.SocialBackendAuthStatus.ConnectedFirebaseJwt
    ) {
      viewModel.retryBackendSync()
    }
  }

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
  val incomingRequests by viewModel.incomingRequests.collectAsState()
  val chats by viewModel.chats.collectAsState()
  val searchResults by viewModel.searchResults.collectAsState()
  val errorMessage by viewModel.errorMessage.collectAsState()
  val statusMessage by viewModel.statusMessage.collectAsState()

  val isNothing = MaterialTheme.isNothingTheme
  val nothingTokens = MaterialTheme.nothing
  val bgColor = if (isNothing) nothingTokens.canvas else MaterialTheme.colorScheme.surface
  val cardColor = if (isNothing) nothingTokens.surface1 else MaterialTheme.colorScheme.surfaceContainerLow
  val cardBorder = if (isNothing) BorderStroke(nothingTokens.borderWidth, nothingTokens.border) else null
  val accentColor = if (isNothing) nothingTokens.accentRed else MaterialTheme.colorScheme.primary
  val textPrimary = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface
  val textSecondary = if (isNothing) nothingTokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant

  var selectedTab by remember { mutableIntStateOf(0) }
  var searchQuery by remember { mutableStateOf("") }
  var showEditProfileDialog by remember { mutableStateOf(false) }
  var showStatusPicker by remember { mutableStateOf(false) }

  LaunchedEffect(errorMessage) {
    errorMessage?.let {
      Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
      viewModel.clearError()
    }
  }
  LaunchedEffect(statusMessage) {
    statusMessage?.let {
      Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
      viewModel.clearStatus()
    }
  }

  if (showEditProfileDialog && currentUser != null) {
    EditProfileDialog(
      currentHandle = currentUser?.handle ?: "",
      currentDisplayName = currentUser?.displayName ?: "",
      isLoading = isLoading,
      onDismiss = { showEditProfileDialog = false },
      onSave = { newHandle, newName ->
        viewModel.updateProfile(newHandle, newName) {
          showEditProfileDialog = false
        }
      },
      onDeleteSocialData = {
        viewModel.deleteSocialData {
          showEditProfileDialog = false
        }
      },
    )
  }

  Scaffold(
    containerColor = bgColor,
    contentWindowInsets = LocalPlayerAwareWindowInsets.current,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = "Friends & Chats",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              color = textPrimary,
            )
            currentUser?.let { u ->
              val code = u.friendCode.ifBlank { generateFriendCode(u.uid) }
              Text(
                text = "@${u.handle} · Code: $code",
                style = MaterialTheme.typography.labelMedium,
                color = textSecondary,
                modifier =
                  Modifier.clickable {
                    val clipboard =
                      context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Friend Code", code))
                    Toast.makeText(context, "Copied Friend Code: $code", Toast.LENGTH_SHORT).show()
                  },
              )
            }
          }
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
          if (currentUser != null && !needsOnboarding) {
            TextButton(onClick = { showEditProfileDialog = true }) {
              Text(
                text = "Edit Profile",
                color = accentColor,
                fontWeight = FontWeight.SemiBold,
              )
            }
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = bgColor),
      )
    },
  ) { padding ->
    when {
      uid == null -> {
        Box(
          modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
          contentAlignment = Alignment.Center,
        ) {
          Surface(
            color = cardColor,
            border = cardBorder,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(24.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                painter = painterResource(R.drawable.group),
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(48.dp),
              )
              Text(
                text =
                  when (backendAuthStatus) {
                    echo.music.iad1tya.social.SocialBackendAuthStatus.FirebaseJwtMissingRoleClaim,
                    echo.music.iad1tya.social.SocialBackendAuthStatus.FirebaseJwtPendingThirdPartyConfig ->
                      "Social sync pending setup"
                    else -> "Sign in required"
                  },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = textPrimary,
              )
              Text(
                text =
                  when (backendAuthStatus) {
                    echo.music.iad1tya.social.SocialBackendAuthStatus.FirebaseJwtMissingRoleClaim ->
                      "Signed in as ${firebaseUser?.email ?: "Firebase user"}. Supabase requires the custom claim role=\"authenticated\" on your Firebase token before social features can sync."
                    echo.music.iad1tya.social.SocialBackendAuthStatus.FirebaseJwtPendingThirdPartyConfig ->
                      "Signed in as ${firebaseUser?.email ?: "Firebase user"}. Enable Firebase Third-Party Auth on Supabase and apply the staged identity mapping migration to unlock Friends & Chats."
                    else ->
                      "Sign in with your Dande Music account to see live listening status, chat 1-on-1, and send Listen Together room invites."
                  },
                style = MaterialTheme.typography.bodyMedium,
                color = textSecondary,
              )
              Spacer(Modifier.height(4.dp))
              Button(
                onClick = { navController.navigateUp() },
                shape = RoundedCornerShape(999.dp),
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = Color.White,
                  ),
                modifier = Modifier.fillMaxWidth(),
              ) {
                if (isLoading) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                  )
                } else {
                  Text("Continue", fontWeight = FontWeight.SemiBold)
                }
              }
            }
          }
        }
      }

      needsOnboarding -> {
        OnboardingCard(
          modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
          isLoading = isLoading,
          cardColor = cardColor,
          cardBorder = cardBorder,
          accentColor = accentColor,
          textPrimary = textPrimary,
          textSecondary = textSecondary,
          onCreate = { handle, name -> viewModel.completeOnboarding(handle, name) },
        )
      }

      else -> {
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
          TabRow(
            selectedTabIndex = selectedTab,
            containerColor = bgColor,
            contentColor = accentColor,
          ) {
            Tab(
              selected = selectedTab == 0,
              onClick = { selectedTab = 0 },
              text = {
                val label =
                  if (incomingRequests.isNotEmpty()) "Friends (${incomingRequests.size})"
                  else "Friends"
                Text(label, fontWeight = FontWeight.SemiBold)
              },
            )
            Tab(
              selected = selectedTab == 1,
              onClick = { selectedTab = 1 },
              text = { Text("Chats", fontWeight = FontWeight.SemiBold) },
            )
          }

          if (selectedTab == 0) {
            val playerConnection = LocalPlayerConnection.current
            val listenTogetherManager = LocalListenTogetherManager.current
            LazyColumn(
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(16.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              item(key = "my_music_status") {
                val myStatus = uid?.let { musicStatuses[it] }
                Surface(
                  color = cardColor,
                  border = cardBorder,
                  shape = RoundedCornerShape(18.dp),
                  modifier = Modifier.fillMaxWidth().clickable { showStatusPicker = true },
                ) {
                  Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                      if (myStatus != null) {
                        MusicStatusChip(
                          status = myStatus,
                          showExpiry = true,
                          onClick = { showStatusPicker = true },
                          modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                          text = if (myStatus.isExpired()) "Expired" else "Edit",
                          style = MaterialTheme.typography.labelMedium,
                          color = accentColor,
                          fontWeight = FontWeight.SemiBold,
                        )
                      } else {
                        Column(modifier = Modifier.weight(1f)) {
                          Text(
                            text = "Music Status",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = textPrimary,
                          )
                          Text(
                            text = "Share a 24-hour note — visible only to accepted friends",
                            style = MaterialTheme.typography.bodySmall,
                            color = textSecondary,
                          )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                          text = "Add",
                          style = MaterialTheme.typography.labelMedium,
                          color = accentColor,
                          fontWeight = FontWeight.SemiBold,
                        )
                      }
                    }
                    if (!musicStatusesUnavailable.isNullOrBlank()) {
                      Spacer(Modifier.height(6.dp))
                      Text(
                        text = musicStatusesUnavailable!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                      )
                    }
                  }
                }
              }

              item {
                OutlinedTextField(
                  value = searchQuery,
                  onValueChange = {
                    searchQuery = it
                    viewModel.searchUsers(it)
                  },
                  placeholder = { Text("Search by @handle or Friend Code…") },
                  singleLine = true,
                  shape = RoundedCornerShape(16.dp),
                  modifier = Modifier.fillMaxWidth(),
                )
              }

              if (searchQuery.isNotBlank()) {
                item {
                  Text(
                    text = "Search Results",
                    style = MaterialTheme.typography.labelLarge,
                    color = textSecondary,
                  )
                }
                items(searchResults, key = { "search_${it.uid}" }) { user ->
                  UserSearchRow(
                    user = user,
                    cardColor = cardColor,
                    cardBorder = cardBorder,
                    accentColor = accentColor,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    onAdd = { viewModel.sendFriendRequest(user) },
                  )
                }
              }

              if (incomingRequests.isNotEmpty()) {
                item {
                  Text(
                    text = "Pending Requests",
                    style = MaterialTheme.typography.labelLarge,
                    color = accentColor,
                  )
                }
                items(incomingRequests, key = { it.requestId }) { req ->
                  FriendRequestRow(
                    request = req,
                    cardColor = cardColor,
                    cardBorder = cardBorder,
                    accentColor = accentColor,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    onAccept = { viewModel.acceptRequest(req) },
                    onDecline = { viewModel.declineRequest(req) },
                  )
                }
              }

              val activeFriends =
                friends.filter { it.isActivelyListening || it.isActuallyOnline || !it.roomCode.isNullOrBlank() }
              val offlineFriends =
                friends.filterNot { it.isActivelyListening || it.isActuallyOnline || !it.roomCode.isNullOrBlank() }

              item(key = "soulmates_blend_entry") {
                Surface(
                  color = cardColor,
                  border = cardBorder,
                  shape = RoundedCornerShape(18.dp),
                  modifier =
                    Modifier.fillMaxWidth().clickable {
                      val firstFriend = activeFriends.firstOrNull() ?: friends.firstOrNull()
                      if (firstFriend != null) {
                        val encodedName =
                          URLEncoder.encode(firstFriend.displayName.ifBlank { firstFriend.handle }, "UTF-8")
                        navController.navigate("social/chat/${firstFriend.friendUid}/$encodedName")
                      }
                    },
                ) {
                  Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    Text(
                      text = "Music Soulmates & Shared Blend",
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.SemiBold,
                      color = accentColor,
                    )
                    Text(
                      text =
                        if (friends.isEmpty()) {
                          "Add a friend above to compare taste privately and create a local Shared Blend playlist."
                        } else {
                          "Tap here (or open any friend chat) to opt in to Music Soulmates and generate a local Shared Blend."
                        },
                      style = MaterialTheme.typography.bodySmall,
                      color = textSecondary,
                    )
                  }
                }
              }

              if (friends.isEmpty()) {
                item(key = "friends_empty_guide") {
                  Surface(
                    color = cardColor,
                    border = cardBorder,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                  ) {
                    Column(
                      modifier = Modifier.padding(18.dp),
                      verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                      Text(
                        text = "No friends added yet",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = textPrimary,
                      )
                      Text(
                        text = "Search by @handle or Friend Code above, or tap your handle in the top bar to copy and share your code.",
                        style = MaterialTheme.typography.bodySmall,
                        color = textSecondary,
                      )
                      Spacer(Modifier.height(2.dp))
                      Text(
                        text = "With friends you unlock:\n• Live listening status & 24h Music Statuses\n• Timestamped Song Notes & 1-on-1 chat\n• Music Soulmates & local Shared Blends\n• Together Hours synced across Listen Together rooms",
                        style = MaterialTheme.typography.bodySmall,
                        color = textSecondary,
                      )
                    }
                  }
                }
              } else {
                if (activeFriends.isNotEmpty()) {
                  item {
                    Text(
                      text = "Active Now · ${activeFriends.size}",
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.Bold,
                      color = Color(0xFF22C55E),
                    )
                  }
                  items(activeFriends, key = { "active_${it.friendUid}" }) { friend ->
                    FriendRow(
                      friend = friend,
                      musicStatus = musicStatuses[friend.friendUid],
                      togetherTotal = togetherTotals[friend.friendUid],
                      cardColor = cardColor,
                      cardBorder = cardBorder,
                      accentColor = accentColor,
                      textPrimary = textPrimary,
                      textSecondary = textSecondary,
                      onClick = {
                        val encodedName = URLEncoder.encode(friend.displayName.ifBlank { friend.handle }, "UTF-8")
                        navController.navigate("social/chat/${friend.friendUid}/$encodedName")
                      },
                      onPlayTrack = { videoId ->
                        if (videoId.isNotBlank()) {
                          playerConnection?.playQueue(
                            YouTubeQueue(endpoint = WatchEndpoint(videoId = videoId)),
                          )
                        }
                      },
                      onJoinRoom = { roomCode ->
                        val myName = currentUser?.displayName?.ifBlank { currentUser?.handle } ?: "Listener"
                        listenTogetherManager?.connect()
                        listenTogetherManager?.bindFriendToRoom(roomCode, friend.friendUid)
                        listenTogetherManager?.joinRoom(roomCode, myName)
                        navController.navigate("listen_together_from_topbar")
                      },
                    )
                  }
                }

                if (offlineFriends.isNotEmpty()) {
                  item {
                    Text(
                      text = "Offline · ${offlineFriends.size}",
                      style = MaterialTheme.typography.labelLarge,
                      color = textSecondary,
                    )
                  }
                  items(offlineFriends, key = { "offline_${it.friendUid}" }) { friend ->
                    FriendRow(
                      friend = friend,
                      musicStatus = musicStatuses[friend.friendUid],
                      togetherTotal = togetherTotals[friend.friendUid],
                      cardColor = cardColor,
                      cardBorder = cardBorder,
                      accentColor = accentColor,
                      textPrimary = textPrimary,
                      textSecondary = textSecondary,
                      onClick = {
                        val encodedName = URLEncoder.encode(friend.displayName.ifBlank { friend.handle }, "UTF-8")
                        navController.navigate("social/chat/${friend.friendUid}/$encodedName")
                      },
                      onPlayTrack = { videoId ->
                        if (videoId.isNotBlank()) {
                          playerConnection?.playQueue(
                            YouTubeQueue(endpoint = WatchEndpoint(videoId = videoId)),
                          )
                        }
                      },
                      onJoinRoom = { roomCode ->
                        val myName = currentUser?.displayName?.ifBlank { currentUser?.handle } ?: "Listener"
                        listenTogetherManager?.connect()
                        listenTogetherManager?.bindFriendToRoom(roomCode, friend.friendUid)
                        listenTogetherManager?.joinRoom(roomCode, myName)
                        navController.navigate("listen_together_from_topbar")
                      },
                    )
                  }
                }
              }
            }
          } else {
            LazyColumn(
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(16.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              if (chats.isEmpty()) {
                item {
                  Text(
                    text = "No conversations yet. Tap any friend to start chatting!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = textSecondary,
                  )
                }
              } else {
                items(chats, key = { it.chatId }) { chat ->
                  val otherUid = chat.participants.firstOrNull { it != uid } ?: return@items
                  val friend = friends.firstOrNull { it.friendUid == otherUid }
                  val title = friend?.displayName?.ifBlank { friend.handle } ?: "Friend"
                  val unread = uid?.let { chat.unreadCount[it] ?: 0 } ?: 0

                  Surface(
                    onClick = {
                      val encodedName = URLEncoder.encode(title, "UTF-8")
                      navController.navigate("social/chat/$otherUid/$encodedName")
                    },
                    color = cardColor,
                    border = cardBorder,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                  ) {
                    Row(
                      modifier = Modifier.padding(14.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Box(
                        modifier =
                          Modifier.size(44.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                      ) {
                        Text(
                          text = title.take(1).uppercase(),
                          fontWeight = FontWeight.Bold,
                          color = accentColor,
                        )
                      }
                      Spacer(Modifier.width(12.dp))
                      Column(modifier = Modifier.weight(1f)) {
                        Text(
                          text = title,
                          style = MaterialTheme.typography.titleMedium,
                          fontWeight = FontWeight.SemiBold,
                          color = textPrimary,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                          text = chat.lastMessage.ifBlank { "Tap to chat" },
                          style = MaterialTheme.typography.bodySmall,
                          color = textSecondary,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                        )
                      }
                      if (unread > 0) {
                        Surface(
                          shape = CircleShape,
                          color = accentColor,
                        ) {
                          Text(
                            text = unread.toString(),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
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
    }
  }

  if (showStatusPicker) {
    MusicStatusPickerSheet(
      currentStatus = uid?.let { musicStatuses[it] },
      unavailableMessage = musicStatusesUnavailable,
      onSetStatus = { text, category, emoji -> viewModel.setMusicStatus(text, category, emoji) },
      onClearStatus = { viewModel.clearMusicStatus() },
      onDismiss = { showStatusPicker = false },
    )
  }
}

@Composable
private fun OnboardingCard(
  modifier: Modifier,
  isLoading: Boolean,
  cardColor: Color,
  cardBorder: BorderStroke?,
  accentColor: Color,
  textPrimary: Color,
  textSecondary: Color,
  onCreate: (String, String) -> Unit,
) {
  var handle by remember { mutableStateOf("") }
  var displayName by remember { mutableStateOf("") }

  Box(modifier = modifier, contentAlignment = Alignment.Center) {
    Surface(
      color = cardColor,
      border = cardBorder,
      shape = RoundedCornerShape(22.dp),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = "Pick your @handle",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = textPrimary,
        )
        Text(
          text = "Friends can find you using your unique lowercase handle.",
          style = MaterialTheme.typography.bodySmall,
          color = textSecondary,
        )
        OutlinedTextField(
          value = displayName,
          onValueChange = { displayName = it },
          label = { Text("Display Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = handle,
          onValueChange = { handle = it.lowercase() },
          label = { Text("@handle") },
          placeholder = { Text("e.g. dande_music") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Button(
          onClick = { onCreate(handle, displayName) },
          enabled = !isLoading && handle.trim().length >= 3 && displayName.isNotBlank(),
          shape = RoundedCornerShape(999.dp),
          colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = Color.White),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(if (isLoading) "Saving…" else "Save Profile", fontWeight = FontWeight.SemiBold)
        }
      }
    }
  }
}

@Composable
private fun EditProfileDialog(
  currentHandle: String,
  currentDisplayName: String,
  isLoading: Boolean,
  onDismiss: () -> Unit,
  onSave: (String, String) -> Unit,
  onDeleteSocialData: () -> Unit,
) {
  var handle by remember { mutableStateOf(currentHandle) }
  var displayName by remember { mutableStateOf(currentDisplayName) }
  var confirmDelete by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Edit Profile", fontWeight = FontWeight.Bold) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = displayName,
          onValueChange = { displayName = it },
          label = { Text("Display Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = handle,
          onValueChange = { handle = it.lowercase() },
          label = { Text("@handle") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        if (!confirmDelete) {
          TextButton(
            onClick = { confirmDelete = true },
            enabled = !isLoading,
          ) {
            Text(
              "Delete Social Data",
              color = MaterialTheme.colorScheme.error,
            )
          }
        } else {
          Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                "Removes your profile, friends, direct messages, music status, and taste snapshot from Dande Music servers. Local downloads and playlists are kept.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { confirmDelete = false }) {
                  Text("Keep")
                }
                Button(
                  onClick = onDeleteSocialData,
                  enabled = !isLoading,
                  colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                  Text("Confirm Delete")
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(handle, displayName) },
        enabled = !isLoading && handle.trim().length >= 3 && displayName.isNotBlank(),
      ) {
        Text(if (isLoading) "Saving…" else "Save")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun UserSearchRow(
  user: SocialUser,
  cardColor: Color,
  cardBorder: BorderStroke?,
  accentColor: Color,
  textPrimary: Color,
  textSecondary: Color,
  onAdd: () -> Unit,
) {
  Surface(
    color = cardColor,
    border = cardBorder,
    shape = RoundedCornerShape(16.dp),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(user.displayName, fontWeight = FontWeight.SemiBold, color = textPrimary)
        Text("@${user.handle}", style = MaterialTheme.typography.bodySmall, color = textSecondary)
      }
      OutlinedButton(onClick = onAdd, shape = RoundedCornerShape(999.dp)) {
        Text("Add", color = accentColor)
      }
    }
  }
}

@Composable
private fun FriendRequestRow(
  request: FriendRequest,
  cardColor: Color,
  cardBorder: BorderStroke?,
  accentColor: Color,
  textPrimary: Color,
  textSecondary: Color,
  onAccept: () -> Unit,
  onDecline: () -> Unit,
) {
  Surface(
    color = cardColor,
    border = cardBorder,
    shape = RoundedCornerShape(16.dp),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(request.fromName.ifBlank { request.fromHandle }, fontWeight = FontWeight.SemiBold, color = textPrimary)
        Text("@${request.fromHandle}", style = MaterialTheme.typography.bodySmall, color = textSecondary)
      }
      TextButton(onClick = onDecline) { Text("Decline", color = textSecondary) }
      Button(
        onClick = onAccept,
        colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = Color.White),
        shape = RoundedCornerShape(999.dp),
      ) {
        Text("Accept")
      }
    }
  }
}

@Composable
private fun FriendRow(
  friend: FriendEntry,
  musicStatus: echo.music.iad1tya.social.MusicStatus? = null,
  togetherTotal: echo.music.iad1tya.social.FriendshipTogetherTotal? = null,
  cardColor: Color,
  cardBorder: BorderStroke?,
  accentColor: Color,
  textPrimary: Color,
  textSecondary: Color,
  onClick: () -> Unit,
  onPlayTrack: (String) -> Unit,
  onJoinRoom: (String) -> Unit,
) {
  val isListening = friend.isActivelyListening
  val isOnline = friend.isActuallyOnline
  val roomCode = friend.roomCode?.takeIf { it.isNotBlank() }
  val title = friend.effectiveTitle
  val artist = friend.effectiveArtist
  val thumb = friend.effectiveThumbnail
  val videoId = friend.currentTrack?.videoId.orEmpty()

  Surface(
    color = cardColor,
    border = cardBorder,
    shape = RoundedCornerShape(18.dp),
    modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(44.dp)) {
          Box(
            modifier =
              Modifier.fillMaxSize()
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = friend.displayName.ifBlank { friend.handle }.take(1).uppercase(),
              fontWeight = FontWeight.Bold,
              color = accentColor,
            )
          }
          if (isListening || isOnline) {
            Box(
              modifier =
                Modifier.size(12.dp)
                  .align(Alignment.BottomEnd)
                  .clip(CircleShape)
                  .background(if (isListening) Color(0xFF22C55E) else Color(0xFFF59E0B)),
            )
          }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = friend.displayName.ifBlank { friend.handle },
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
              color = textPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f, fill = false),
            )
            if (roomCode != null) {
              Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xFF22C55E).copy(alpha = 0.18f),
              ) {
                Text(
                  text = "In a Room",
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.Bold,
                  color = Color(0xFF22C55E),
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
              }
            }
          }
          Text(
            text =
              when {
                isListening -> "Listening to Dande Music"
                isOnline -> "Idle · @${friend.handle}"
                else -> formatLastActive(friend.effectiveUpdatedAt)
              },
            style = MaterialTheme.typography.bodySmall,
            color =
              when {
                isListening -> Color(0xFF22C55E)
                isOnline -> Color(0xFFF59E0B)
                else -> textSecondary
              },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (musicStatus != null && !musicStatus.isExpired()) {
            Spacer(Modifier.height(4.dp))
            MusicStatusChip(status = musicStatus)
          }
          if (togetherTotal != null && togetherTotal.displayTotalMs > 0L) {
            Spacer(Modifier.height(2.dp))
            val suffix = if (togetherTotal.pendingLocalMs > 0L) " (sync pending)" else ""
            Text(
              text =
                "Together: ${
                  echo.music.iad1tya.listentogether.TogetherSessionAccumulator.formatDuration(
                    togetherTotal.displayTotalMs,
                  )
                }$suffix",
              style = MaterialTheme.typography.labelSmall,
              color = accentColor,
              maxLines = 1,
            )
          }
        }
        if (isListening) {
          AnimatedEqualizerBars(color = accentColor)
          Spacer(Modifier.width(10.dp))
        }
        Icon(
          painter = painterResource(R.drawable.chat_msg),
          contentDescription = "Chat",
          tint = textSecondary,
          modifier = Modifier.size(20.dp),
        )
      }

      if (isListening && title.isNotBlank()) {
        Surface(
          color = accentColor.copy(alpha = 0.10f),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            if (thumb.isNotBlank()) {
              AsyncImage(
                model = thumb,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)),
              )
            } else {
              Box(
                modifier =
                  Modifier.size(46.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accentColor.copy(alpha = 0.2f)),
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
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (artist.isNotBlank()) {
                Text(
                  text = artist,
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

      if (roomCode != null) {
        Button(
          onClick = { onJoinRoom(roomCode) },
          shape = RoundedCornerShape(999.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = accentColor,
              contentColor = Color.White,
            ),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "Join",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
          )
        }
      } else if (isListening && videoId.isNotBlank()) {
        OutlinedButton(
          onClick = { onPlayTrack(videoId) },
          shape = RoundedCornerShape(999.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "Play Track",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = accentColor,
          )
        }
      }
    }
  }
}

@Composable
private fun AnimatedEqualizerBars(color: Color) {
  val transition = rememberInfiniteTransition(label = "eqBars")
  val h1 by transition.animateFloat(
    initialValue = 0.35f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
    label = "bar1",
  )
  val h2 by transition.animateFloat(
    initialValue = 1f,
    targetValue = 0.3f,
    animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
    label = "bar2",
  )
  val h3 by transition.animateFloat(
    initialValue = 0.45f,
    targetValue = 0.95f,
    animationSpec = infiniteRepeatable(tween(380, easing = LinearEasing), RepeatMode.Reverse),
    label = "bar3",
  )
  Row(
    modifier = Modifier.height(16.dp),
    horizontalArrangement = Arrangement.spacedBy(2.dp),
    verticalAlignment = Alignment.Bottom,
  ) {
    listOf(h1, h2, h3).forEach { frac ->
      Box(
        modifier =
          Modifier.width(3.dp)
            .height((16 * frac).dp)
            .clip(RoundedCornerShape(2.dp))
            .background(color),
      )
    }
  }
}
