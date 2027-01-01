package echo.music.iad1tya.ui.screens.ambient

import android.app.Activity
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import echo.music.iad1tya.LocalPlayerConnection
import echo.music.iad1tya.constants.*
import echo.music.iad1tya.extensions.togglePlayPause
import echo.music.iad1tya.ui.player.InlineLyricsView
import echo.music.iad1tya.ui.theme.LocalIsNothingTheme
import echo.music.iad1tya.ui.theme.NothingTextStyles
import echo.music.iad1tya.ui.theme.isNothingTheme
import echo.music.iad1tya.ui.theme.nothing
import echo.music.iad1tya.utils.rememberPreference
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
@androidx.compose.material3.ExperimentalMaterial3Api
fun AmbientModeScreen(navController: NavController) {
  val context = LocalContext.current
  val playerConnection = LocalPlayerConnection.current ?: return
  val mediaMetadata by playerConnection.mediaMetadata.collectAsState()

  val artScale by rememberPreference(AmbientArtScaleKey, 0.85f)
  val showArt by rememberPreference(AmbientShowArtKey, true)
  val fullScreenArt by rememberPreference(AmbientFullScreenArtKey, false)

  val showTitle by rememberPreference(AmbientShowTitleKey, false)
  val showArtist by rememberPreference(AmbientShowArtistKey, false)
  val showLyrics by rememberPreference(AmbientShowLyricsKey, true)
  val spacing by rememberPreference(AmbientSpacingKey, 32f)

  DisposableEffect(Unit) {
    val activity = context as? Activity
    val originalOrientation =
      activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

    val window = activity?.window
    var windowInsetsController: WindowInsetsControllerCompat? = null
    if (window != null) {
      window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      windowInsetsController = WindowInsetsControllerCompat(window, window.decorView)
      windowInsetsController.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
    }

    onDispose {
      activity?.requestedOrientation = originalOrientation
      if (window != null) {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        windowInsetsController?.show(WindowInsetsCompat.Type.systemBars())
      }
    }
  }

  BackHandler { navController.popBackStack() }

  var showSettingsSheet by remember { mutableStateOf(false) }

  var swipeThresholdX by remember { mutableStateOf(0f) }
  var swipeThresholdY by remember { mutableStateOf(0f) }
  val audioManager = context.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager

  Box(
    modifier =
      Modifier.fillMaxSize().pointerInput(Unit) {
        detectDragGestures(
          onDragEnd = {
            // Horizontal swipe logic (Skip Next/Prev)
            if (abs(swipeThresholdX) > 150f && abs(swipeThresholdX) > abs(swipeThresholdY)) {
              if (swipeThresholdX > 0) {
                playerConnection.player.seekToPreviousMediaItem()
              } else {
                playerConnection.player.seekToNext()
              }
            }
            swipeThresholdX = 0f
            swipeThresholdY = 0f
          },
          onDrag = { change, dragAmount ->
            change.consume()
            swipeThresholdX += dragAmount.x
            swipeThresholdY += dragAmount.y

            // Vertical swipe logic (Volume Control)
            if (abs(dragAmount.y) > 10f && abs(dragAmount.y) > abs(dragAmount.x)) {
              val currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
              val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
              if (dragAmount.y < 0 && currentVolume < maxVolume) {
                audioManager.adjustStreamVolume(
                  AudioManager.STREAM_MUSIC,
                  AudioManager.ADJUST_RAISE,
                  AudioManager.FLAG_SHOW_UI,
                )
              } else if (dragAmount.y > 0 && currentVolume > 0) {
                audioManager.adjustStreamVolume(
                  AudioManager.STREAM_MUSIC,
                  AudioManager.ADJUST_LOWER,
                  AudioManager.FLAG_SHOW_UI,
                )
              }
              swipeThresholdY = 0f // Reset to require another swipe chunk to keep raising
            }
          },
        )
      },
  ) {
  CompositionLocalProvider(LocalIsNothingTheme provides false) {
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val phaseSeconds = remember { mutableDoubleStateOf(0.0) }
    val pulse = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying, mediaMetadata?.id) {
      if (isPlaying) {
        var lastNanos = 0L
        while (true) {
          val frameNanos = withFrameNanos { it }
          val dt =
            if (lastNanos == 0L) 0.016
            else ((frameNanos - lastNanos) / 1_000_000_000.0).coerceIn(0.0, 0.05)
          lastNanos = frameNanos
          val nextPhase = phaseSeconds.doubleValue + dt
          phaseSeconds.doubleValue = nextPhase
          // Gentle ~116 BPM-feel rhythmic envelope that smoothly breathes while playing.
          val rawBeat = ((sin(nextPhase * 6.07) + 1.0) * 0.5).toFloat()
          val shaped = rawBeat * rawBeat * rawBeat
          val rate = if (shaped > pulse.floatValue) 18f else 8f
          pulse.floatValue += (shaped - pulse.floatValue) * (1f - exp(-dt.toFloat() * rate))
        }
      } else {
        animate(pulse.floatValue, 0f, animationSpec = tween(500)) { v, _ ->
          pulse.floatValue = v
        }
      }
    }

    val quadrantColors by
      produceState(initialValue = List(4) { Color.White }, mediaMetadata?.id, mediaMetadata?.thumbnailUrl) {
        val url = mediaMetadata?.thumbnailUrl
        if (url.isNullOrBlank()) {
          value = List(4) { Color.White }
          return@produceState
        }
        value =
          withContext(Dispatchers.IO) {
            val req =
              ImageRequest.Builder(context)
                .data(url)
                .size(64, 64)
                .allowHardware(false)
                .build()
            val bitmap = runCatching { context.imageLoader.execute(req).image?.toBitmap() }.getOrNull()
            if (bitmap != null) extractQuadrantColors(bitmap) else List(4) { Color.White }
          }
      }
    val tints =
      List(4) { i ->
        animateColorAsState(
          targetValue = quadrantColors.getOrElse(i) { Color.White },
          animationSpec = tween(1200),
          label = "ambientTint$i",
        )
      }
    val ringAwake =
      animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(900),
        label = "ambientRingAwake",
      )
    val drift by
      rememberInfiniteTransition(label = "ambientDrift").animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(90_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
          ),
        label = "ambientDriftOffset",
      )

    AmbientGlowBackground(mediaMetadata = mediaMetadata, modifier = Modifier.fillMaxSize())
    // Soft OLED scrim so the colored ring, wall clock, and lyrics stay crisp without hiding the glow.
    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))

    Row(
      modifier =
        Modifier.fillMaxSize()
          .safeDrawingPadding()
          .graphicsLayer {
            translationX = drift * 10.dp.toPx()
            translationY = -drift * 12.dp.toPx()
          },
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (showArt) {
        // Left Side: Album Art, Ring & Optional Info
        Box(
          modifier =
            Modifier.weight(1f)
              .fillMaxHeight()
              .padding(
                start = if (showLyrics) spacing.dp else 0.dp,
                end = if (showLyrics) (spacing / 2).dp else 0.dp,
                top = 28.dp,
                bottom = 28.dp,
              ),
          contentAlignment = if (showLyrics) Alignment.Center else Alignment.Center,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val artCorner = 18.dp
            val artShape = RoundedCornerShape(artCorner)
            Box(
              modifier =
                Modifier.padding(16.dp)
                  .fillMaxHeight((artScale * 0.88f).coerceIn(0.45f, 0.88f))
                  .aspectRatio(1f)
                  .ambientSoundRing(
                    tints = tints,
                    cornerRadiusDp = artCorner,
                    phaseSeconds = phaseSeconds,
                    pulse = pulse,
                    awake = ringAwake,
                  ),
              contentAlignment = Alignment.Center,
            ) {
              Box(
                modifier =
                  Modifier.fillMaxSize()
                    .graphicsLayer {
                      val s = 1f + 0.032f * pulse.floatValue
                      scaleX = s
                      scaleY = s
                    }
                    .clip(artShape)
                    .pointerInput(Unit) {
                      detectTapGestures(onDoubleTap = { playerConnection.togglePlayPause() })
                    },
              ) {
                AsyncImage(
                  model = mediaMetadata?.thumbnailUrl,
                  contentDescription = "Album Art",
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.fillMaxSize(),
                )
                AmbientCanvasBackground(modifier = Modifier.fillMaxSize())
              }
            }

            if (showTitle || showArtist) {
              Spacer(modifier = Modifier.height(6.dp))
              if (showTitle) {
                Text(
                  text = mediaMetadata?.title ?: "",
                  style = MaterialTheme.typography.titleLarge,
                  fontWeight = FontWeight.Bold,
                  color = Color.White.copy(alpha = 0.92f),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              if (showArtist) {
                Text(
                  text = mediaMetadata?.artists?.joinToString { it.name } ?: "",
                  style = MaterialTheme.typography.bodyLarge,
                  color = Color.White.copy(alpha = 0.62f),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
      }

      // Right Side: Wall Clock & Smoothly Scrolling Lyrics
      if (showLyrics) {
        Column(
          modifier =
            Modifier.weight(1f)
              .fillMaxHeight()
              .padding(
                start = if (showArt) (spacing / 2).dp else 32.dp,
                end = if (showArt) spacing.dp else 32.dp,
                top = 24.dp,
                bottom = 24.dp,
              ),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          AmbientWallClock()
          Box(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = if (showArt) Alignment.CenterStart else Alignment.Center,
          ) {
            InlineLyricsView(
              mediaMetadata = mediaMetadata,
              showLyrics = true,
              modifier = if (showArt) Modifier else Modifier.fillMaxWidth(0.65f),
              positionProvider = { null },
            )
          }
        }
      } else {
        // When lyrics are hidden, show the wall clock quietly beside the artwork.
        Box(
          modifier = Modifier.weight(0.65f).fillMaxHeight(),
          contentAlignment = Alignment.Center,
        ) {
          AmbientWallClock()
        }
      }
    }
  }

    // Top Left Controls
    Box(
      modifier = Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(16.dp),
    ) {
      var expandedMenu by remember { mutableStateOf(false) }
      IconButton(onClick = { expandedMenu = true }) {
        Icon(
          imageVector = androidx.compose.material.icons.Icons.Rounded.MoreVert,
          contentDescription = "Menu",
          tint = Color.White.copy(alpha = 0.5f),
        )
      }

      androidx.compose.material3.DropdownMenu(
        expanded = expandedMenu,
        onDismissRequest = { expandedMenu = false },
      ) {
        androidx.compose.material3.DropdownMenuItem(
          text = { Text("Settings") },
          leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
          onClick = {
            expandedMenu = false
            showSettingsSheet = true
          },
        )
        androidx.compose.material3.DropdownMenuItem(
          text = { Text("Back") },
          leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null) },
          onClick = {
            expandedMenu = false
            navController.popBackStack()
          },
        )
      }
    }

    if (showSettingsSheet) {
      androidx.compose.ui.window.Dialog(
        onDismissRequest = { showSettingsSheet = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
      ) {
        Box(
          modifier =
            Modifier.fillMaxSize()
              .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
              ) {
                showSettingsSheet = false
              }
              .padding(16.dp),
          contentAlignment = Alignment.CenterEnd,
        ) {
          androidx.compose.material3.Surface(
            modifier =
              Modifier.fillMaxHeight().fillMaxWidth(0.5f).clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
              ) {}, // consume clicks so they don't dismiss
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 3.dp,
          ) {
            echo.music.iad1tya.ui.screens.settings.AmbientSettingsContent(
              modifier = Modifier.padding(8.dp),
            )
          }
        }
      }
    }
  }
}
