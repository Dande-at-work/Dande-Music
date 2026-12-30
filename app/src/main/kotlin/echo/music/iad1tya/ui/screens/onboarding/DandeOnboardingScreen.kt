package echo.music.iad1tya.ui.screens.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import echo.music.iad1tya.R
import echo.music.iad1tya.ui.theme.NothingFonts
import echo.music.iad1tya.ui.theme.NothingRed
import echo.music.iad1tya.ui.theme.isNothingTheme
import echo.music.iad1tya.ui.theme.nothing
import kotlinx.coroutines.launch

private data class FeatureTip(
  val label: String,
  val location: String,
)

private data class OnboardingPage(
  val stepLabel: String,
  val title: String,
  val body: String,
  val quickPath: String,
  val iconRes: Int,
  val tips: List<FeatureTip>,
)

private val onboardingPages =
  listOf(
    OnboardingPage(
      stepLabel = "01 / 07",
      title = "CORE LISTENING",
      body = "Explore Home, Search, Library, and Charts across languages and genres — from Tollywood, Kollywood, and Bollywood to global pop, rock, hip-hop, and indie.",
      quickPath = "Bottom Bar · MiniPlayer · Full Player",
      iconRes = R.drawable.music_note,
      tips =
        listOf(
          FeatureTip("Queue, Lyrics & Sleep Timer", "Tap the MiniPlayer to expand"),
          FeatureTip("Offline Downloads & Local Songs", "Library → Downloads / Local Songs"),
          FeatureTip("Music Flow & Ambient Mode", "Swipe feed & Ambient screen from menu"),
          FeatureTip("Song Recognition & History", "Top Bar / Search → Recognition"),
        ),
    ),
    OnboardingPage(
      stepLabel = "02 / 07",
      title = "THEMES & STYLE",
      body = "Switch between Nothing OS Dark/Light, Pure Black OLED, Dynamic Material You, and song-reactive Liquid Glass — plus custom fonts and accent colors.",
      quickPath = "Profile Menu → Settings → Appearance",
      iconRes = R.drawable.palette,
      tips =
        listOf(
          FeatureTip("Theme & Dark/Light Mode", "Settings → Appearance → Theme"),
          FeatureTip("Liquid Glass Effects", "Settings → Appearance → Liquid Glass"),
          FeatureTip("Typography & Fonts", "Settings → Appearance → Font"),
          FeatureTip("Player & Lyrics Layout", "Settings → Appearance → Player / Lyrics"),
        ),
    ),
    OnboardingPage(
      stepLabel = "03 / 07",
      title = "APP CUSTOMISATION",
      body = "Make Dande Music yours with alternative launcher icons, customizable Library tabs, gesture controls, home-screen widgets, and Echo Wrapped.",
      quickPath = "Settings → Appearance & Library",
      iconRes = R.drawable.sparks,
      tips =
        listOf(
          FeatureTip("Alternative App Icons", "Settings → Appearance → App Icon"),
          FeatureTip("Library & Gestures", "Settings → Appearance → Library / Gestures"),
          FeatureTip("Echo Wrapped & Stats", "Top Bar → Stats / Echo Wrapped"),
          FeatureTip("Self-Hosted & Integrations", "Settings → Discord, Last.fm, Navidrome, Jellyfin"),
        ),
    ),
    OnboardingPage(
      stepLabel = "04 / 07",
      title = "AUDIO EXPERIENCE",
      body = "Dial in your sound with the built-in Equalizer, Audio Lab DSP effects (Reverb & Spatial 8D), Crossfade/Automix transitions, and extra audio sources.",
      quickPath = "Settings → Audio & Playback",
      iconRes = R.drawable.echoequlizer,
      tips =
        listOf(
          FeatureTip("Equalizer & AutoEQ", "Settings → Equalizer"),
          FeatureTip("Reverb, Spatial 8D & DSP Chain", "Settings → Audio Lab & Signal Path"),
          FeatureTip("Crossfade & Automix", "Settings → Player → Transitions"),
          FeatureTip("Extensions & Extra Sources", "Settings → Extensions & Audio Sources"),
        ),
    ),
    OnboardingPage(
      stepLabel = "05 / 07",
      title = "SPOTIFY IMPORT",
      body = "Link your Spotify account to browse your playlists & recommendations and import playlist metadata. Tracks are matched through YouTube search for playback inside Dande Music.",
      quickPath = "Library → Spotify / Settings → Spotify Import",
      iconRes = R.drawable.link,
      tips =
        listOf(
          FeatureTip("Link Spotify Account", "Library → Spotify → Connect banner"),
          FeatureTip("Import Playlist Metadata", "Settings → Spotify Import"),
          FeatureTip("Important Boundary", "Matches tracks via YouTube — no native Spotify audio streaming or Spotify Connect"),
        ),
    ),
    OnboardingPage(
      stepLabel = "06 / 07",
      title = "FRIENDS & ROOMS",
      body = "Connect with friends using @handles or Friend Codes, chat 1-on-1, share 24-hour friends-only Music Statuses, and listen together in synced rooms.",
      quickPath = "Top Bar → Friends icon · Listen Together",
      iconRes = R.drawable.group,
      tips =
        listOf(
          FeatureTip("Friends, DMs & Music Statuses", "Top Bar → Friends icon"),
          FeatureTip("Synced Rooms & Room Chat", "Top Bar / Menu → Listen Together"),
          FeatureTip("Participant Playback Controls", "Host toggles control inside room settings"),
          FeatureTip("Together Hours", "Device-local in room · per-friend sync in Friends & Chat"),
        ),
    ),
    OnboardingPage(
      stepLabel = "07 / 07",
      title = "SOULMATES & CARDS",
      body = "Compare taste privately with Music Soulmates, build local Shared Blends, drop timestamped Song Notes, and share Lyric Story Cards or Weekly Vibe Receipts.",
      quickPath = "Friend Chat · Lyrics · Stats",
      iconRes = R.drawable.stats,
      tips =
        listOf(
          FeatureTip("Music Soulmates & Shared Blend", "Open any Friend Chat (opt-in required)"),
          FeatureTip("Timestamped Song Notes", "Friend Chat → Top Bar note icon"),
          FeatureTip("Lyric Story Cards (9:16)", "Player → Lyrics → Create Story Card"),
          FeatureTip("Weekly Vibe Receipt", "Top Bar → Stats → Weekly Vibe Receipt"),
        ),
    ),
  )

@Composable
fun DandeOnboardingScreen(
  isReplay: Boolean = false,
  onComplete: () -> Unit,
) {
  val isNothing = MaterialTheme.isNothingTheme
  val tokens = MaterialTheme.nothing
  val bgColor = if (isNothing) tokens.canvas else MaterialTheme.colorScheme.background
  val surfaceColor = if (isNothing) tokens.surface1 else MaterialTheme.colorScheme.surfaceContainerLow
  val surface2 = if (isNothing) tokens.surface2 else MaterialTheme.colorScheme.surfaceContainerHigh
  val borderColor = if (isNothing) tokens.border else MaterialTheme.colorScheme.outlineVariant
  val textPrimary = if (isNothing) tokens.textPrimary else MaterialTheme.colorScheme.onBackground
  val textSecondary = if (isNothing) tokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant
  val accentColor = if (isNothing) NothingRed else MaterialTheme.colorScheme.primary

  val pagerState = rememberPagerState(pageCount = { onboardingPages.size })
  val scope = rememberCoroutineScope()
  var tipsExpanded by remember { mutableStateOf(true) }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(bgColor)
        .safeDrawingPadding()
        .padding(horizontal = 24.dp, vertical = 16.dp),
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      // Top brand + Skip
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(accentColor))
          Text(
            text = "DANDE MUSIC GUIDE",
            fontFamily = NothingFonts.DotMatrix,
            fontSize = 14.sp,
            letterSpacing = 1.4.sp,
            color = textPrimary,
          )
        }
        TextButton(onClick = onComplete) {
          Text(
            text = if (isReplay) "CLOSE" else "SKIP",
            fontFamily = NothingFonts.Mono,
            fontSize = 12.sp,
            color = textSecondary,
          )
        }
      }

      Spacer(Modifier.height(12.dp))

      HorizontalPager(
        state = pagerState,
        modifier = Modifier.weight(1f).fillMaxWidth(),
      ) { pageIdx ->
        val page = onboardingPages[pageIdx]
        Column(
          modifier =
            Modifier.fillMaxSize()
              .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.Center,
        ) {
          Surface(
            color = surfaceColor,
            border = BorderStroke(1.dp, borderColor),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(24.dp),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Box(
                  modifier =
                    Modifier.size(48.dp)
                      .clip(CircleShape)
                      .background(accentColor.copy(alpha = 0.14f)),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(
                    painter = painterResource(page.iconRes),
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(24.dp),
                  )
                }
                Text(
                  text = page.stepLabel,
                  fontFamily = NothingFonts.Mono,
                  fontSize = 12.sp,
                  color = textSecondary,
                )
              }

              Text(
                text = page.title,
                fontFamily = NothingFonts.DotMatrix,
                fontSize = 25.sp,
                lineHeight = 30.sp,
                letterSpacing = 1.sp,
                color = textPrimary,
              )

              Text(
                text = page.body,
                style = MaterialTheme.typography.bodyMedium,
                color = textPrimary.copy(alpha = 0.9f),
                lineHeight = 22.sp,
              )

              // Primary route chip
              Surface(
                color = accentColor.copy(alpha = 0.1f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.3f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = "WHERE: ${page.quickPath}",
                  fontFamily = NothingFonts.Mono,
                  fontSize = 11.sp,
                  color = textPrimary,
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
              }

              // Collapsible interactive walkthrough tips
              Row(
                modifier =
                  Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { tipsExpanded = !tipsExpanded }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "FEATURE LOCATIONS (${page.tips.size})",
                  fontFamily = NothingFonts.Mono,
                  fontSize = 11.sp,
                  color = textSecondary,
                )
                Text(
                  text = if (tipsExpanded) "HIDE ▲" else "SHOW ▼",
                  fontFamily = NothingFonts.Mono,
                  fontSize = 11.sp,
                  color = accentColor,
                )
              }

              AnimatedVisibility(visible = tipsExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  page.tips.forEach { tip ->
                    Surface(
                      color = surface2,
                      shape = RoundedCornerShape(12.dp),
                      modifier = Modifier.fillMaxWidth(),
                    ) {
                      Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                          text = tip.label,
                          style = MaterialTheme.typography.labelMedium,
                          fontWeight = FontWeight.SemiBold,
                          color = textPrimary,
                        )
                        Text(
                          text = tip.location,
                          style = MaterialTheme.typography.labelSmall,
                          color = textSecondary,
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

      Spacer(Modifier.height(14.dp))

      // Interactive clickable progress dots
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        repeat(onboardingPages.size) { idx ->
          val active = pagerState.currentPage == idx
          val dotColor by
            animateColorAsState(
              targetValue = if (active) accentColor else borderColor,
              label = "onboardingDot",
            )
          Box(
            modifier =
              Modifier.padding(horizontal = 4.dp)
                .height(6.dp)
                .width(if (active) 22.dp else 6.dp)
                .clip(CircleShape)
                .background(dotColor)
                .clickable { scope.launch { pagerState.animateScrollToPage(idx) } },
          )
        }
      }

      Spacer(Modifier.height(16.dp))

      // Footer hint
      Text(
        text = "Replay this full guide anytime from Settings → Replay Tutorial.",
        style = MaterialTheme.typography.labelSmall,
        color = textSecondary,
        modifier = Modifier.align(Alignment.CenterHorizontally),
      )

      Spacer(Modifier.height(12.dp))

      // Navigation controls
      val isLastPage = pagerState.currentPage == onboardingPages.lastIndex
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (pagerState.currentPage > 0) {
          OutlinedButton(
            onClick = {
              scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
            },
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier.weight(1f).height(52.dp),
          ) {
            Text(
              text = "BACK",
              fontFamily = NothingFonts.Mono,
              color = textPrimary,
              fontWeight = FontWeight.Medium,
            )
          }
        }
        Button(
          onClick = {
            if (isLastPage) {
              onComplete()
            } else {
              scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
            }
          },
          shape = RoundedCornerShape(999.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = accentColor,
              contentColor = Color.White,
            ),
          modifier = Modifier.weight(1f).height(52.dp),
        ) {
          Text(
            text =
              when {
                isLastPage && isReplay -> "DONE"
                isLastPage -> "START LISTENING"
                else -> "NEXT"
              },
            fontFamily = NothingFonts.Mono,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    }
  }
}
