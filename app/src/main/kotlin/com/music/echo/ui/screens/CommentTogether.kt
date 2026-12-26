package echo.music.iad1tya.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import echo.music.iad1tya.ui.theme.isNothingTheme
import echo.music.iad1tya.ui.theme.nothing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import com.google.firebase.auth.FirebaseAuth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import echo.music.iad1tya.LocalListenTogetherManager
import echo.music.iad1tya.LocalPlayerAwareWindowInsets
import echo.music.iad1tya.LocalPlayerConnection
import echo.music.iad1tya.R
import echo.music.iad1tya.constants.MiniPlayerHeight
import echo.music.iad1tya.listentogether.ChatMessagePayload
import echo.music.iad1tya.listentogether.RepliedMessage
import echo.music.iad1tya.ui.utils.safeOpenUri
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentTogetherScreen(navController: NavController) {
  val manager = LocalListenTogetherManager.current ?: return
  val messages by manager.chatMessages.collectAsState()
  val userId by manager.userId.collectAsState()
  val roomState by manager.roomState.collectAsState()
  val windowInsets = LocalPlayerAwareWindowInsets.current

  var textInput by remember { mutableStateOf("") }
  var replyingTo by remember { mutableStateOf<ChatMessagePayload?>(null) }
  val lazyListState = rememberLazyListState()
  val focusManager = LocalFocusManager.current
  val coroutineScope = rememberCoroutineScope()

  DisposableEffect(manager) {
    manager.setChatOpen(true)
    onDispose { manager.setChatOpen(false) }
  }

  LaunchedEffect(messages.size) {
    manager.markChatRead()
    if (messages.isNotEmpty()) {
      lazyListState.animateScrollToItem(messages.size - 1)
    }
  }

  val playerConnection = LocalPlayerConnection.current
  val currentMedia by
    playerConnection?.mediaMetadata?.collectAsState() ?: remember { mutableStateOf(null) }
  val isNothing = MaterialTheme.isNothingTheme
  val nothingTokens = MaterialTheme.nothing
  val bgColor = if (isNothing) nothingTokens.canvas else MaterialTheme.colorScheme.surface
  val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
  val bottomClearance =
    navBottomInset + if (currentMedia != null) MiniPlayerHeight + 12.dp else 12.dp

  Scaffold(
    containerColor = bgColor,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = "Room Chat",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
            )
            roomState?.roomCode?.let { code ->
              Text(
                text = "Room: $code",
                style = MaterialTheme.typography.labelMedium,
                color = if (isNothing) nothingTokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        },
        navigationIcon = {
          IconButton(onClick = { navController.navigateUp() }) {
            Icon(painterResource(R.drawable.arrow_back), contentDescription = null)
          }
        },
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = bgColor,
            titleContentColor = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface,
          ),
      )
    },
    bottomBar = {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .imePadding()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomClearance),
      ) {
        AnimatedVisibility(
          visible = replyingTo != null,
          enter = expandVertically() + fadeIn(),
          exit = shrinkVertically() + fadeOut(),
        ) {
          replyingTo?.let { replyMsg ->
            Surface(
              modifier = Modifier.padding(bottom = 8.dp).fillMaxWidth(),
              color = MaterialTheme.colorScheme.surfaceVariant,
              shape = RoundedCornerShape(12.dp),
            ) {
              Row(
                modifier = Modifier.padding(8.dp).height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Box(
                  modifier =
                    Modifier.fillMaxHeight()
                      .width(4.dp)
                      .clip(RoundedCornerShape(2.dp))
                      .background(MaterialTheme.colorScheme.primary),
                )
                Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                  Text(
                    text = replyMsg.username,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    text = replyMsg.message,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                IconButton(onClick = { replyingTo = null }) {
                  Icon(
                    painter = painterResource(R.drawable.close),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                }
              }
            }
          }
        }

        ChatInputArea(
          text = textInput,
          onTextChange = { textInput = it },
          onSend = {
            if (textInput.isNotBlank()) {
              val replyData = replyingTo?.let { RepliedMessage(it.username, it.message) }
              manager.sendChatMessage(textInput, replyData)
              textInput = ""
              replyingTo = null
              focusManager.clearFocus()
            }
          },
        )
      }
    },
    contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
  ) { padding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(padding).background(bgColor),
    ) {
      if (messages.isEmpty()) {
        EmptyChatPlaceholder()
      } else {
        LazyColumn(
          state = lazyListState,
          modifier = Modifier.fillMaxSize(),
          contentPadding =
            PaddingValues(
              start = 16.dp,
              end = 16.dp,
              top = 16.dp,
              bottom = bottomClearance,
            ),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          itemsIndexed(
            items = messages,
            key = { index, msg -> "${msg.userId}_${msg.timestamp}_$index" },
          ) { _, message ->
            val firebaseUid = FirebaseAuth.getInstance().currentUser?.uid
            val isMine =
              message.userId == userId ||
                (firebaseUid != null && message.userId == firebaseUid) ||
                message.userId == "local"
            MessageItem(
              message = message,
              isMe = isMine,
              onReply = { replyingTo = it },
            )
          }
        }
      }
    }
  }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MessageItem(
  message: ChatMessagePayload,
  isMe: Boolean,
  onReply: (ChatMessagePayload) -> Unit,
) {
  val isNothing = MaterialTheme.isNothingTheme
  val nothingTokens = MaterialTheme.nothing
  val alignment = if (isMe) Alignment.End else Alignment.Start
  val bubbleColor =
    if (isNothing) {
      if (isMe) nothingTokens.surface2 else nothingTokens.surface1
    } else {
      if (isMe) MaterialTheme.colorScheme.primaryContainer
      else MaterialTheme.colorScheme.surfaceVariant
    }
  val textColor =
    if (isNothing) {
      nothingTokens.textPrimary
    } else {
      if (isMe) MaterialTheme.colorScheme.onPrimaryContainer
      else MaterialTheme.colorScheme.onSurfaceVariant
    }
  val replyBgColor =
    if (isNothing) {
      nothingTokens.canvas.copy(alpha = 0.55f)
    } else {
      if (isMe) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
      else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
    }
  val accentColor = if (isNothing) nothingTokens.accentRed else MaterialTheme.colorScheme.primary

  Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
    if (!isMe) {
      Text(
        text = message.username,
        style = MaterialTheme.typography.labelSmall,
        color = accentColor,
        modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
      )
    }

    Surface(
      color = bubbleColor,
      border = if (isNothing) BorderStroke(nothingTokens.borderWidth, nothingTokens.border) else null,
      shape =
        RoundedCornerShape(
          topStart = 16.dp,
          topEnd = 16.dp,
          bottomStart = if (isMe) 16.dp else 4.dp,
          bottomEnd = if (isMe) 4.dp else 16.dp,
        ),
      tonalElevation = if (isNothing) 0.dp else 2.dp,
      modifier =
        Modifier.widthIn(max = 280.dp)
          .combinedClickable(onClick = {}, onLongClick = { onReply(message) }),
    ) {
      Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        message.replyTo?.let { reply ->
          Surface(
            color = replyBgColor,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.padding(bottom = 6.dp).fillMaxWidth(),
          ) {
            Row(modifier = Modifier.padding(8.dp).height(IntrinsicSize.Min)) {
              Box(
                modifier =
                  Modifier.fillMaxHeight()
                    .width(3.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(MaterialTheme.colorScheme.primary),
              )
              Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(
                  text = reply.username,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                )
                Text(
                  text = formatMessageWithLinks(reply.message),
                  style = MaterialTheme.typography.bodySmall,
                  maxLines = 2,
                  color = textColor.copy(alpha = 0.8f),
                  fontSize = 12.sp,
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(2.dp))

        Text(
          text = formatMessageWithLinks(message.message),
          style = MaterialTheme.typography.bodyMedium,
          color = textColor,
        )

        Text(
          text = formatTime(message.timestamp),
          style = MaterialTheme.typography.labelSmall,
          color = textColor.copy(alpha = 0.6f),
          textAlign = TextAlign.End,
          modifier = Modifier.align(Alignment.End).padding(top = 2.dp),
        )
      }
    }
  }
}

@Composable
private fun ChatInputArea(
  text: String,
  onTextChange: (String) -> Unit,
  onSend: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isNothing = MaterialTheme.isNothingTheme
  val nothingTokens = MaterialTheme.nothing
  Surface(
    color = if (isNothing) nothingTokens.surface1 else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
    border = if (isNothing) BorderStroke(nothingTokens.borderWidth, nothingTokens.border) else null,
    shape = RoundedCornerShape(if (isNothing) nothingTokens.pillRadius else 28.dp),
    modifier = modifier.fillMaxWidth(),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
      OutlinedTextField(
        value = text,
        onValueChange = onTextChange,
        placeholder = {
          Text(
            stringResource(R.string.type_message),
            color = if (isNothing) nothingTokens.textSecondary else Color.Unspecified,
          )
        },
        modifier = Modifier.weight(1f).padding(end = 8.dp),
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent,
            focusedTextColor = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface,
            cursorColor = if (isNothing) nothingTokens.accentRed else MaterialTheme.colorScheme.primary,
          ),
        maxLines = 4,
        keyboardOptions =
          KeyboardOptions(imeAction = ImeAction.Send, keyboardType = KeyboardType.Text),
        keyboardActions = KeyboardActions(onSend = { onSend() }),
      )

      FloatingActionButton(
        onClick = onSend,
        shape = CircleShape,
        containerColor = if (isNothing) nothingTokens.accentRed else MaterialTheme.colorScheme.primary,
        contentColor = if (isNothing) Color.White else MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.size(48.dp),
        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp),
      ) {
        Icon(
          painter = painterResource(R.drawable.send_chat),
          contentDescription = stringResource(R.string.send),
          modifier = Modifier.size(24.dp),
        )
      }
    }
  }
}

@Composable
private fun EmptyChatPlaceholder() {
  val isNothing = MaterialTheme.isNothingTheme
  val nothingTokens = MaterialTheme.nothing
  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Surface(
      modifier = Modifier.size(112.dp),
      shape = CircleShape,
      color = if (isNothing) nothingTokens.surface1 else Color.Transparent,
      border = if (isNothing) BorderStroke(nothingTokens.borderWidth, nothingTokens.border) else null,
    ) {
      Box(
        modifier =
          Modifier.fillMaxSize()
            .then(
              if (isNothing) {
                Modifier
              } else {
                Modifier.background(
                  Brush.verticalGradient(
                    listOf(
                      MaterialTheme.colorScheme.primaryContainer,
                      MaterialTheme.colorScheme.secondaryContainer,
                    ),
                  ),
                )
              },
            ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          painter = painterResource(R.drawable.chat_msg),
          contentDescription = null,
          tint = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.size(52.dp),
        )
      }
    }
    Spacer(modifier = Modifier.height(24.dp))
    Text(
      text = "No messages yet",
      style = MaterialTheme.typography.titleMedium,
      fontWeight = FontWeight.Bold,
      color = if (isNothing) nothingTokens.textPrimary else MaterialTheme.colorScheme.onSurface,
    )
    Text(
      text = "Start the conversation!",
      style = MaterialTheme.typography.bodyMedium,
      color = if (isNothing) nothingTokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun formatMessageWithLinks(text: String): AnnotatedString {
  val context = LocalContext.current
  val ytMusicRegex = Regex("(https?://music\\.youtube\\.com/[\\w\\-\\.\\?&=\\%/]*)")
  val matches = ytMusicRegex.findAll(text)

  if (matches.none()) return AnnotatedString(text)

  return buildAnnotatedString {
    var lastIdx = 0
    for (match in matches) {

      append(text.substring(lastIdx, match.range.first))

      val url = match.value
      val linkAnnotation =
        LinkAnnotation.Url(
          url = url,
          styles =
            TextLinkStyles(
              style =
                SpanStyle(
                  color = MaterialTheme.colorScheme.primary,
                  textDecoration = TextDecoration.Underline,
                  fontWeight = FontWeight.Bold,
                ),
            ),
          linkInteractionListener = {
            try {
              val intent =
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { `package` = context.packageName }
              context.startActivity(intent)
              Toast.makeText(context, "Playing now", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
              context.safeOpenUri(url)
            }
          },
        )

      withLink(linkAnnotation) { append(url) }

      lastIdx = match.range.last + 1
    }
    if (lastIdx < text.length) {
      append(text.substring(lastIdx))
    }
  }
}

private fun formatTime(timestamp: Long): String {
  val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
  return sdf.format(Date(timestamp))
}
