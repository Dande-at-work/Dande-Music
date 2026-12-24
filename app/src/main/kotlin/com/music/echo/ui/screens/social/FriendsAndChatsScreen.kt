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
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import echo.music.iad1tya.LocalPlayerAwareWindowInsets
import echo.music.iad1tya.R
import echo.music.iad1tya.social.FriendEntry
import echo.music.iad1tya.social.FriendRequest
import echo.music.iad1tya.social.SocialUser
import echo.music.iad1tya.social.SocialViewModel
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
  val currentUser by viewModel.currentUser.collectAsState()
  val needsOnboarding by viewModel.needsOnboarding.collectAsState()
  val isLoading by viewModel.isLoading.collectAsState()
  val friends by viewModel.friends.collectAsState()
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
              Text(
                text = "@${u.handle}",
                style = MaterialTheme.typography.labelMedium,
                color = textSecondary,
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
                text = "Connect with Friends",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = textPrimary,
              )
              Text(
                text = "See what your friends are listening to, chat 1-on-1, and send Listen Together room invites.",
                style = MaterialTheme.typography.bodyMedium,
                color = textSecondary,
              )
              Spacer(Modifier.height(4.dp))
              Button(
                onClick = { viewModel.signInAnonymously() },
                enabled = !isLoading,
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
            LazyColumn(
              modifier = Modifier.fillMaxSize(),
              contentPadding = PaddingValues(16.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              item {
                OutlinedTextField(
                  value = searchQuery,
                  onValueChange = {
                    searchQuery = it
                    viewModel.searchUsers(it)
                  },
                  placeholder = { Text("Search by @handle…") },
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

              item {
                Text(
                  text = "Friends (${friends.size})",
                  style = MaterialTheme.typography.labelLarge,
                  color = textSecondary,
                )
              }

              if (friends.isEmpty()) {
                item {
                  Text(
                    text = "No friends yet. Search by @handle above to add someone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = textSecondary,
                  )
                }
              } else {
                items(friends, key = { it.friendUid }) { friend ->
                  FriendRow(
                    friend = friend,
                    cardColor = cardColor,
                    cardBorder = cardBorder,
                    accentColor = accentColor,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    onClick = {
                      val encodedName = URLEncoder.encode(friend.displayName.ifBlank { friend.handle }, "UTF-8")
                      navController.navigate("social/chat/${friend.friendUid}/$encodedName")
                    },
                  )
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
) {
  var handle by remember { mutableStateOf(currentHandle) }
  var displayName by remember { mutableStateOf(currentDisplayName) }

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
  cardColor: Color,
  cardBorder: BorderStroke?,
  accentColor: Color,
  textPrimary: Color,
  textSecondary: Color,
  onClick: () -> Unit,
) {
  Surface(
    color = cardColor,
    border = cardBorder,
    shape = RoundedCornerShape(18.dp),
    modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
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
        Box(
          modifier =
            Modifier.size(12.dp)
              .align(Alignment.BottomEnd)
              .clip(CircleShape)
              .background(if (friend.isOnline) Color(0xFF22C55E) else Color(0xFF6B7280)),
        )
      }
      Spacer(Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = friend.displayName.ifBlank { friend.handle },
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          color = textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val subtitle =
          friend.currentTrack?.let { "Listening to ${it.title}" }
            ?: "@${friend.handle}"
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = if (friend.currentTrack != null) accentColor else textSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Icon(
        painter = painterResource(R.drawable.chat_msg),
        contentDescription = "Chat",
        tint = textSecondary,
        modifier = Modifier.size(20.dp),
      )
    }
  }
}
