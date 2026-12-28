package echo.music.iad1tya.ui.screens.weekly

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import echo.music.iad1tya.R
import echo.music.iad1tya.ui.screens.story.StoryCardTheme
import echo.music.iad1tya.ui.screens.story.StoryExportHelper
import echo.music.iad1tya.ui.screens.story.StoryScaledFrame
import echo.music.iad1tya.ui.theme.NothingDarkTokens
import echo.music.iad1tya.ui.theme.NothingFonts
import echo.music.iad1tya.ui.theme.NothingRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen Weekly Vibe Receipt screen with empty-history fallback, theme switcher,
 * and PNG save/share via [StoryExportHelper] (`Pictures/Dande Music`).
 */
@Composable
fun WeeklyVibeScreen(
  navController: NavController,
  viewModel: WeeklyVibeViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val uiState by viewModel.uiState.collectAsState()
  var activeTheme by remember { mutableStateOf(StoryCardTheme.NOTHING_DARK) }
  var isBusy by remember { mutableStateOf(false) }
  var accentArtwork by remember { mutableStateOf<Bitmap?>(null) }
  val cardLayer = rememberGraphicsLayer()

  val readyData = (uiState as? WeeklyVibeUiState.Ready)?.data
  val artworkUrl =
    readyData?.mostReplayedTrack?.thumbnailUrl ?: readyData?.topSongs?.firstOrNull()?.thumbnailUrl

  LaunchedEffect(artworkUrl) {
    if (artworkUrl.isNullOrBlank()) {
      accentArtwork = null
      return@LaunchedEffect
    }
    withContext(Dispatchers.IO) {
      runCatching {
          val req =
            ImageRequest.Builder(context)
              .data(artworkUrl)
              .size(256)
              .allowHardware(false)
              .build()
          context.imageLoader.execute(req).image?.toBitmap()
        }
        .onSuccess { accentArtwork = it }
    }
  }

  Column(
    modifier =
      Modifier.fillMaxSize()
        .background(Color(0xFF060608))
        .systemBarsPadding()
        .padding(horizontal = 16.dp, vertical = 10.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column {
        Text(
          text = "WEEKLY VIBE",
          fontFamily = NothingFonts.DotMatrix,
          fontSize = 19.sp,
          letterSpacing = 1.5.sp,
          color = Color.White,
        )
        Text(
          text = readyData?.bounds?.dateRangeLabel ?: "Previous 7 days",
          fontFamily = NothingFonts.Mono,
          fontSize = 11.sp,
          color = NothingDarkTokens.textSecondary,
        )
      }
      IconButton(onClick = { navController.navigateUp() }) {
        Icon(
          painter = painterResource(R.drawable.close),
          contentDescription = "Close",
          tint = Color.White,
        )
      }
    }

    when (val state = uiState) {
      WeeklyVibeUiState.Loading -> {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
          CircularProgressIndicator(color = NothingRed)
        }
      }
      is WeeklyVibeUiState.Ready -> {
        val data = state.data
        if (data.isEmpty) {
          Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Surface(
              color = NothingDarkTokens.surface1,
              border = BorderStroke(1.dp, NothingDarkTokens.border),
              shape = RoundedCornerShape(22.dp),
              modifier = Modifier.fillMaxWidth(0.92f),
            ) {
              Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Text(
                  text = "NO LISTENING DATA YET",
                  fontFamily = NothingFonts.DotMatrix,
                  fontSize = 15.sp,
                  color = Color.White,
                )
                Text(
                  text =
                    "Listen to a few tracks this week and your personal 7-day Vibe Receipt for ${data.bounds.dateRangeLabel} will show up here.",
                  fontSize = 14.sp,
                  color = NothingDarkTokens.textSecondary,
                  textAlign = TextAlign.Center,
                )
              }
            }
          }
        } else {
          Box(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
          ) {
            StoryScaledFrame(
              modifier = Modifier.fillMaxHeight().aspectRatio(9f / 16f),
              cornerRadius = 18.dp,
              layer = cardLayer,
            ) {
              WeeklyVibeReceiptCard(
                data = data,
                theme = activeTheme,
                accentArtwork = accentArtwork,
              )
            }
          }

          Row(
            modifier =
              Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            StoryCardTheme.entries.forEach { themeOption ->
              FilterChip(
                selected = activeTheme == themeOption,
                onClick = { activeTheme = themeOption },
                label = { Text(themeOption.displayName, fontSize = 12.sp) },
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color.White,
                    selectedLabelColor = Color.Black,
                    containerColor = NothingDarkTokens.surface1,
                    labelColor = Color.White,
                  ),
                border =
                  BorderStroke(
                    1.dp,
                    if (activeTheme == themeOption) Color.White else NothingDarkTokens.border,
                  ),
              )
            }
          }

          Spacer(modifier = Modifier.height(6.dp))

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            OutlinedButton(
              enabled = !isBusy,
              onClick = {
                isBusy = true
                scope.launch {
                  try {
                    val bmp = StoryExportHelper.exportLayerBitmap(cardLayer)
                    val saved =
                      StoryExportHelper.saveToGallery(
                        context = context,
                        bitmap = bmp,
                        fileName = "Dande_Weekly_Vibe_${System.currentTimeMillis()}",
                      )
                    Toast.makeText(
                        context,
                        if (saved) "Saved to Pictures/Dande Music" else "Couldn't save image",
                        Toast.LENGTH_SHORT,
                      )
                      .show()
                  } catch (_: Exception) {
                    Toast.makeText(context, "Couldn't export receipt", Toast.LENGTH_SHORT).show()
                  } finally {
                    isBusy = false
                  }
                }
              },
              shape = RoundedCornerShape(999.dp),
              border = BorderStroke(1.dp, NothingDarkTokens.border),
              colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
              modifier = Modifier.weight(1f).height(48.dp),
            ) {
              Text("Save", fontWeight = FontWeight.SemiBold)
            }
            Button(
              enabled = !isBusy,
              onClick = {
                isBusy = true
                scope.launch {
                  try {
                    val bmp = StoryExportHelper.exportLayerBitmap(cardLayer)
                    StoryExportHelper.shareImage(
                      context = context,
                      bitmap = bmp,
                      fileName = "dande_weekly_vibe",
                      caption = "My Weekly Vibe Receipt on Dande Music (${data.bounds.dateRangeLabel})",
                    )
                  } catch (_: Exception) {
                    Toast.makeText(context, "Couldn't share receipt", Toast.LENGTH_SHORT).show()
                  } finally {
                    isBusy = false
                  }
                }
              },
              shape = RoundedCornerShape(999.dp),
              colors = ButtonDefaults.buttonColors(containerColor = NothingRed, contentColor = Color.White),
              modifier = Modifier.weight(1f).height(48.dp),
            ) {
              if (isBusy) {
                CircularProgressIndicator(
                  modifier = Modifier.size(18.dp),
                  color = Color.White,
                  strokeWidth = 2.dp,
                )
              } else {
                Text("Share", fontWeight = FontWeight.Bold)
              }
            }
          }
        }
      }
    }
  }
}
