package echo.music.iad1tya.ui.screens.social

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import echo.music.iad1tya.R
import echo.music.iad1tya.social.MAX_STATUS_CODE_POINTS
import echo.music.iad1tya.social.MusicStatus
import echo.music.iad1tya.social.MusicStatusCatalog
import echo.music.iad1tya.social.MusicStatusCategory
import echo.music.iad1tya.social.countStatusCodePoints
import echo.music.iad1tya.social.validateAndNormalizeStatus
import echo.music.iad1tya.ui.component.LocalGlassEffectConfig
import echo.music.iad1tya.ui.component.liquidGlass
import echo.music.iad1tya.ui.theme.NothingFonts
import echo.music.iad1tya.ui.theme.NothingRed
import echo.music.iad1tya.ui.theme.isNothingTheme
import echo.music.iad1tya.ui.theme.nothing

/**
 * Reusable Music Status chip displaying an active non-expired status on own header or friend cards.
 * Matches Nothing OS tokens and optionally adopts Liquid Glass when enabled.
 */
@Composable
fun MusicStatusChip(
  status: MusicStatus,
  modifier: Modifier = Modifier,
  showExpiry: Boolean = false,
  onClick: (() -> Unit)? = null,
) {
  val isNothing = MaterialTheme.isNothingTheme
  val tokens = MaterialTheme.nothing
  val glassConfig = LocalGlassEffectConfig.current
  val shape = RoundedCornerShape(999.dp)

  val bg =
    if (isNothing) tokens.surface2
    else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
  val border =
    BorderStroke(
      width = 1.dp,
      color = if (isNothing) tokens.border else MaterialTheme.colorScheme.outlineVariant,
    )
  val fg = if (isNothing) tokens.textPrimary else MaterialTheme.colorScheme.onSecondaryContainer
  val accent = if (isNothing) NothingRed else MaterialTheme.colorScheme.primary

  val glassModifier =
    if (glassConfig.globalEnabled && !isNothing) {
      Modifier.liquidGlass(config = glassConfig, shape = shape, applyEdgeEffects = true)
    } else {
      Modifier
    }

  Surface(
    color = if (glassConfig.globalEnabled && !isNothing) Color.Transparent else bg,
    border = border,
    shape = shape,
    modifier =
      modifier
        .then(glassModifier)
        .clip(shape)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
      if (!status.emoji.isNullOrBlank()) {
        Text(text = status.emoji, fontSize = 12.sp)
      } else {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(accent))
      }
      Text(
        text = status.text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Medium,
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f, fill = false),
      )
      if (showExpiry) {
        Text(
          text = status.remainingLabel(),
          fontFamily = NothingFonts.Mono,
          fontSize = 10.sp,
          color = fg.copy(alpha = 0.65f),
        )
      }
    }
  }
}

/**
 * Searchable bottom sheet for browsing open-ended Music Status presets, writing a custom status
 * (1..60 Unicode code points), replacing the active status, or clearing it immediately.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicStatusPickerSheet(
  currentStatus: MusicStatus?,
  unavailableMessage: String? = null,
  onSetStatus: (text: String, category: String?, emoji: String?) -> Unit,
  onClearStatus: () -> Unit,
  onDismiss: () -> Unit,
) {
  val isNothing = MaterialTheme.isNothingTheme
  val tokens = MaterialTheme.nothing
  val bg = if (isNothing) tokens.surface1 else MaterialTheme.colorScheme.surfaceContainerLow
  val textPrimary = if (isNothing) tokens.textPrimary else MaterialTheme.colorScheme.onSurface
  val textSecondary = if (isNothing) tokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant
  val accent = if (isNothing) NothingRed else MaterialTheme.colorScheme.primary
  val border = if (isNothing) BorderStroke(1.dp, tokens.border) else null

  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var customInput by remember(currentStatus?.text) { mutableStateOf(currentStatus?.text.orEmpty()) }
  var searchQuery by remember { mutableStateOf("") }
  var selectedCategory by remember { mutableStateOf(MusicStatusCategory.ALL) }
  var validationError by remember { mutableStateOf<String?>(null) }

  val filteredPresets =
    remember(searchQuery, selectedCategory) {
      MusicStatusCatalog.search(searchQuery, selectedCategory)
    }
  val codePointCount = remember(customInput) { countStatusCodePoints(customInput) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = bg,
    shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column {
          Text(
            text = if (isNothing) "MUSIC STATUS" else "Music Status",
            fontFamily = if (isNothing) NothingFonts.DotMatrix else MaterialTheme.typography.titleLarge.fontFamily,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = textPrimary,
          )
          Text(
            text = "Visible to accepted friends only · expires in 24h",
            style = MaterialTheme.typography.bodySmall,
            color = textSecondary,
          )
        }
        if (currentStatus != null) {
          OutlinedButton(
            onClick = {
              onClearStatus()
              onDismiss()
            },
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
          ) {
            Text("Clear", color = accent, fontWeight = FontWeight.SemiBold)
          }
        }
      }

      if (!unavailableMessage.isNullOrBlank()) {
        Surface(
          color = accent.copy(alpha = 0.12f),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = unavailableMessage,
            style = MaterialTheme.typography.bodySmall,
            color = textPrimary,
            modifier = Modifier.padding(12.dp),
          )
        }
      }

      // Custom status input
      OutlinedTextField(
        value = customInput,
        onValueChange = {
          customInput = it
          validationError = null
        },
        label = { Text("Custom status") },
        placeholder = { Text("e.g. Anirudh + rainy night drive") },
        singleLine = true,
        isError = validationError != null || codePointCount > MAX_STATUS_CODE_POINTS,
        supportingText = {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(validationError ?: "One active status at a time")
            Text(
              text = "$codePointCount/$MAX_STATUS_CODE_POINTS",
              fontFamily = NothingFonts.Mono,
            )
          }
        },
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
      )

      Button(
        onClick = {
          validateAndNormalizeStatus(customInput)
            .onSuccess { normalized ->
              onSetStatus(normalized, "custom", null)
              onDismiss()
            }
            .onFailure { validationError = it.message }
        },
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = if (currentStatus == null) "Set Status" else "Replace Status",
          fontWeight = FontWeight.Bold,
        )
      }

      // Search & category filter across global presets
      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        placeholder = { Text("Search Telugu, K-pop, rock, lo-fi, gym…") },
        leadingIcon = {
          Icon(
            painter = painterResource(R.drawable.search),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
        },
        singleLine = true,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.fillMaxWidth(),
      )

      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        MusicStatusCategory.entries.forEach { cat ->
          FilterChip(
            selected = selectedCategory == cat,
            onClick = { selectedCategory = cat },
            label = { Text(cat.label, fontSize = 12.sp) },
            colors =
              FilterChipDefaults.filterChipColors(
                selectedContainerColor = accent,
                selectedLabelColor = Color.White,
              ),
          )
        }
      }

      LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(filteredPresets, key = { it.id }) { preset ->
          Surface(
            color = if (isNothing) tokens.surface2 else MaterialTheme.colorScheme.surfaceContainerHigh,
            border = border,
            shape = RoundedCornerShape(14.dp),
            modifier =
              Modifier.fillMaxWidth().clickable {
                onSetStatus(preset.text, preset.category.key, preset.emoji)
                onDismiss()
              },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(text = preset.emoji, fontSize = 16.sp)
              Spacer(modifier = Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = preset.text,
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.Medium,
                  color = textPrimary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = preset.category.label,
                  style = MaterialTheme.typography.labelSmall,
                  color = textSecondary,
                )
              }
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(2.dp))
    }
  }
}
