package echo.music.iad1tya.social

import java.io.IOException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicStatusModelsTest {

  @Test
  fun validateAndNormalizeStatus_handlesSpacesTabsNewlinesAndControlWhitespace() {
    assertEquals("vibing to anirudh", validateAndNormalizeStatus("  vibing to anirudh  ").getOrNull())
    assertEquals("late night", validateAndNormalizeStatus("late   night").getOrNull())
    assertEquals(
      "late night headphone session",
      validateAndNormalizeStatus("\tlate\nnight\r\nheadphone\u000Bsession\u000C").getOrNull(),
    )

    assertTrue(validateAndNormalizeStatus("").isFailure)
    assertTrue(validateAndNormalizeStatus("   ").isFailure)
    assertTrue(validateAndNormalizeStatus("\t\n\r").isFailure)
    assertTrue(validateAndNormalizeStatus("\u000B\u000C").isFailure)
  }

  @Test
  fun validateAndNormalizeStatus_countsUnicodeCodePointsNotUtf16Units() {
    // 60 ASCII chars pass, 61 fail
    assertTrue(validateAndNormalizeStatus("a".repeat(60)).isSuccess)
    assertTrue(validateAndNormalizeStatus("a".repeat(61)).isFailure)

    // Surrogate-pair emoji: each 🎧 is 2 UTF-16 code units but 1 Unicode code point
    val sixtyEmojis = "🎧".repeat(60)
    assertEquals(120, sixtyEmojis.length)
    assertEquals(60, countStatusCodePoints(sixtyEmojis))
    assertTrue(validateAndNormalizeStatus(sixtyEmojis).isSuccess)
    assertTrue(validateAndNormalizeStatus("🎧".repeat(61)).isFailure)

    // Telugu / Indic script
    val telugu = "అనిరుధ్ పాటలు"
    assertTrue(validateAndNormalizeStatus(telugu).isSuccess)
  }

  @Test
  fun catalogSearch_coversRegionalGlobalGenresAndMoods() {
    assertTrue(MusicStatusCatalog.search("telugu").any { it.id == "tollywood" })
    assertTrue(MusicStatusCatalog.search("k-pop", MusicStatusCategory.GLOBAL_SCENES).any { it.id == "kpop" })
    assertTrue(MusicStatusCatalog.search("metal", MusicStatusCategory.GENRES).any { it.id == "metal" })
    assertTrue(MusicStatusCatalog.search("2am", MusicStatusCategory.MOODS).any { it.id == "late_night" })
    assertTrue(MusicStatusCatalog.search("tamil", MusicStatusCategory.MOODS).isEmpty())
  }

  @Test
  fun expiryAndVisibilityFiltering_handlesReplacementUnfriendAndLocalExpiry() {
    val now = 1_000_000_000L
    val active = MusicStatus("friend1", "Active vibe", expiresAtMs = now + 60_000L)
    val exactBoundary = MusicStatus("friend2", "Boundary", expiresAtMs = now)
    val expired = MusicStatus("friend3", "Old vibe", expiresAtMs = now - 1L)
    val unfriended = MusicStatus("former", "Former friend", expiresAtMs = now + 60_000L)
    val ownerExpired = MusicStatus("me", "My old status", expiresAtMs = now - 5_000L)

    assertFalse(active.isExpired(now))
    assertTrue(exactBoundary.isExpired(now))
    assertTrue(expired.isExpired(now))
    assertNull(parseIsoEpochMs(null))
    assertNull(parseIsoEpochMs("not-a-timestamp"))

    val raw =
      mapOf(
        "me" to ownerExpired,
        "friend1" to active,
        "friend2" to exactBoundary,
        "friend3" to expired,
        "former" to unfriended,
      )
    val visible =
      filterVisibleStatuses(
        raw = raw,
        ownerUid = "me",
        acceptedFriendIds = setOf("friend1", "friend2", "friend3"),
        nowMs = now,
      )

    // Owner retains expired row for edit/clear; only active accepted friend remains
    assertEquals(setOf("me", "friend1"), visible.keys)

    // Replacing an expired owner status creates a fresh 24h active status
    val replaced = createLocalMusicStatus("me", "Fresh status", nowMs = now).getOrThrow()
    assertFalse(replaced.isExpired(now))
    assertEquals(now + DEFAULT_MUSIC_STATUS_TTL_MS, replaced.expiresAtMs)
  }

  @Test
  fun errorClassification_distinguishesMissingTableAuthNetworkAndValidation() {
    assertTrue(classifyMusicStatusHttpError(404, "Not Found") is MusicStatusError.MissingTable)
    assertTrue(classifyMusicStatusHttpError(400, """{"code":"PGRST205"}""") is MusicStatusError.MissingTable)
    assertTrue(classifyMusicStatusHttpError(500, """{"code":"42P01"}""") is MusicStatusError.MissingTable)
    assertTrue(classifyMusicStatusHttpError(401, "Unauthorized") is MusicStatusError.Unauthorized)
    assertTrue(classifyMusicStatusHttpError(403, "Forbidden") is MusicStatusError.Unauthorized)

    val expErr = classifyMusicStatusHttpError(400, """{"code":"22023","message":"expires_at cannot exceed 24 hours from now"}""")
    assertTrue(expErr is MusicStatusError.Validation)
    assertTrue(expErr.message.contains("24 hours"))

    assertTrue(classifyMusicStatusThrowable(UnknownHostException("offline")) is MusicStatusError.Network)
    assertTrue(classifyMusicStatusThrowable(IOException("reset")) is MusicStatusError.Network)
  }
}
