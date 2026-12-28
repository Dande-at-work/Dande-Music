package echo.music.iad1tya.ui.screens.story

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import echo.music.iad1tya.R
import echo.music.iad1tya.ui.theme.NothingDarkTokens
import echo.music.iad1tya.ui.theme.NothingFonts
import echo.music.iad1tya.ui.theme.NothingRed
import echo.music.iad1tya.utils.ComposeToImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Fullscreen editor for turning 1–4 selected lyric lines into a 9:16 shareable Story Card.
 *
 * When launched with >4 candidate lines (from legacy 5-line lyric selection), users can toggle
 * lines inside the editor to keep any 1–4 lines without modifying the lyrics screen itself.
 */
@Composable
fun LyricStoryEditorDialog(
  trackId: String,
  title: String,
  artist: String,
  artworkUrl: String?,
  candidateLines: List<LyricStoryLine>,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val validCandidates = remember(candidateLines) { candidateLines.filter { it.original.isNotBlank() } }
  if (validCandidates.isEmpty()) {
    onDismiss()
    return
  }

  var selectedIndices by
    remember(validCandidates) {
      mutableStateOf(
        List(minOf(validCandidates.size, MAX_STORY_LINES)) { it },
      )
    }
  var activeTheme by remember { mutableStateOf(StoryCardTheme.NOTHING_DARK) }
  var showRomanized by remember { mutableStateOf(validCandidates.hasExistingRomanized()) }
  var showTranslated by remember { mutableStateOf(validCandidates.hasExistingTranslation()) }
  var isBusy by remember { mutableStateOf(false) }

  var artworkBitmap by remember(artworkUrl) { mutableStateOf<Bitmap?>(null) }
  var blurredBitmap by remember(artworkUrl) { mutableStateOf<Bitmap?>(null) }

  LaunchedEffect(artworkUrl) {
    if (artworkUrl.isNullOrBlank()) {
      artworkBitmap = null
      blurredBitmap = null
      return@LaunchedEffect
    }
    withContext(Dispatchers.IO) {
      runCatching {
          val req =
            ImageRequest.Builder(context)
              .data(artworkUrl)
              .size(512)
              .allowHardware(false)
              .build()
          val bmp = context.imageLoader.execute(req).image?.toBitmap()
          val soft =
            bmp?.let {
              val scaled =
                Bitmap.createScaledBitmap(
                  it,
                  (it.width / 8).coerceAtLeast(16),
                  (it.height / 8).coerceAtLeast(16),
                  true,
                )
              ComposeToImage.fastBlur(scaled, 1f, 16)
            }
          bmp to soft
        }
        .onSuccess { (bmp, soft) ->
          artworkBitmap = bmp
          blurredBitmap = soft
        }
    }
  }

  val activeLines =
    remember(validCandidates, selectedIndices) {
      trimForStoryCard(selectedIndices.mapNotNull { validCandidates.getOrNull(it) })
    }
  val storyData =
    remember(trackId, title, artist, artworkUrl, activeLines) {
      LyricStoryData(
        trackId = trackId,
        title = title,
        artist = artist,
        artworkUrl = artworkUrl,
        lines = activeLines,
      )
    }

  val cardLayer = rememberGraphicsLayer()
  val hasRomanized = remember(validCandidates) { validCandidates.hasExistingRomanized() }
  val hasTranslation = remember(validCandidates) { validCandidates.hasExistingTranslation() }

  Dialog(
    onDismissRequest = onDismiss,
    properties =
      DialogProperties(
        usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false,
      ),
  ) {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .background(Color(0xFF060608))
          .systemBarsPadding()
          .padding(horizontal = 16.dp, vertical = 10.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      // Header
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column {
          Text(
            text = "LYRIC STORY CARD",
            fontFamily = NothingFonts.DotMatrix,
            fontSize = 18.sp,
            letterSpacing = 1.5.sp,
            color = Color.White,
          )
          Text(
            text = "${activeLines.size}/$MAX_STORY_LINES lines · 9:16",
            fontFamily = NothingFonts.Mono,
            fontSize = 11.sp,
            color = NothingDarkTokens.textSecondary,
          )
        }
        IconButton(onClick = onDismiss) {
          Icon(
            painter = painterResource(R.drawable.close),
            contentDescription = "Close",
            tint = Color.White,
          )
        }
      }

      // 9:16 Preview Card
      Box(
        modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
      ) {
        StoryScaledFrame(
          modifier = Modifier.fillMaxHeight().aspectRatio(9f / 16f),
          cornerRadius = 18.dp,
          layer = cardLayer,
        ) {
          LyricStoryCard(
            data = storyData,
            theme = activeTheme,
            artworkBitmap = artworkBitmap,
            blurredArtworkBitmap = blurredBitmap,
            showRomanized = showRomanized && hasRomanized,
            showTranslated = showTranslated && hasTranslation,
          )
        }
      }

      // Line trim selector (only shown when > 1 candidate line exists)
      if (validCandidates.size > 1) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text =
              if (validCandidates.size > MAX_STORY_LINES) {
                "SELECT 1–$MAX_STORY_LINES LINES"
              } else {
                "LINES"
              },
            fontFamily = NothingFonts.Mono,
            fontSize = 10.sp,
            color = NothingDarkTokens.textSecondary,
          )
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            validCandidates.forEachIndexed { idx, line ->
              val isSelected = idx in selectedIndices
              Surface(
                shape = CircleShape,
                color = if (isSelected) NothingRed else NothingDarkTokens.surface1,
                border =
                  BorderStroke(
                    1.dp,
                    if (isSelected) NothingRed else NothingDarkTokens.border,
                  ),
                modifier =
                  Modifier.clip(CircleShape).clickable {
                    selectedIndices =
                      toggleStoryLineIndex(selectedIndices, idx, validCandidates.size)
                  },
              ) {
                Text(
                  text = line.original,
                  fontSize = 12.sp,
                  color = Color.White,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
              }
            }
          }
        }
      }

      // Theme Picker & optional existing romanized/translated toggles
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
        if (hasRomanized) {
          FilterChip(
            selected = showRomanized,
            onClick = { showRomanized = !showRomanized },
            label = { Text("Romanized", fontSize = 12.sp) },
            colors =
              FilterChipDefaults.filterChipColors(
                selectedContainerColor = NothingRed,
                selectedLabelColor = Color.White,
                containerColor = NothingDarkTokens.surface1,
                labelColor = Color.White,
              ),
          )
        }
        if (hasTranslation) {
          FilterChip(
            selected = showTranslated,
            onClick = { showTranslated = !showTranslated },
            label = { Text("Translation", fontSize = 12.sp) },
            colors =
              FilterChipDefaults.filterChipColors(
                selectedContainerColor = NothingRed,
                selectedLabelColor = Color.White,
                containerColor = NothingDarkTokens.surface1,
                labelColor = Color.White,
              ),
          )
        }
      }

      Spacer(modifier = Modifier.height(6.dp))

      // Export & Share Actions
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
                val name = "Dande_Story_${System.currentTimeMillis()}"
                val saved = StoryExportHelper.saveToGallery(context, bmp, name)
                Toast.makeText(
                    context,
                    if (saved) "Saved to Pictures/Dande Music" else "Couldn't save image",
                    Toast.LENGTH_SHORT,
                  )
                  .show()
              } catch (_: Exception) {
                Toast.makeText(context, "Couldn't export story card", Toast.LENGTH_SHORT).show()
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
                  fileName = "dande_lyric_story",
                  caption = "${storyData.title} — ${storyData.artist}",
                )
              } catch (_: Exception) {
                Toast.makeText(context, "Couldn't share story card", Toast.LENGTH_SHORT).show()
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
        OutlinedButton(
          enabled = !isBusy,
          onClick = {
            isBusy = true
            scope.launch {
              try {
                val bmp = StoryExportHelper.exportLayerBitmap(cardLayer)
                val opened =
                  StoryExportHelper.shareToInstagramStory(
                    context = context,
                    card = bmp,
                    topColor = activeTheme.baseColor,
                    bottomColor = activeTheme.secondaryColor,
                  )
                if (!opened) {
                  Toast.makeText(
                      context,
                      "Instagram isn't installed, opening share sheet",
                      Toast.LENGTH_SHORT,
                    )
                    .show()
                  StoryExportHelper.shareImage(
                    context = context,
                    bitmap = bmp,
                    fileName = "dande_lyric_story",
                    caption = "${storyData.title} — ${storyData.artist}",
                  )
                }
              } catch (_: Exception) {
                Toast.makeText(context, "Couldn't share story", Toast.LENGTH_SHORT).show()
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
          Text("Story", fontWeight = FontWeight.SemiBold)
        }
      }
    }
  }
}
