package echo.music.iad1tya.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DiagnosticInfoTest {
  @Before
  fun setUp() {
    DiagnosticInfo.clearForTest()
  }

  @Test
  fun sanitizeRedactsCredentialsTokensEmailsPathsAndHandles() {
    val raw =
      "Auth failed for @dande_user user@example.com " +
        "Bearer abc.def.ghi token=supersecret123 " +
        "sbp_1234567890abcdef12345 " +
        "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signature12345 " +
        "https://jrshskcdfajokdhhubap.supabase.co/rest/v1/profiles?select=*&id=eq.123 " +
        "192.168.1.42 /data/user/0/com.music.dande/files/secret.db " +
        "550e8400-e29b-41d4-a716-446655440000 " +
        "\"This is a very long private song title or chat message\""

    val sanitized = DiagnosticInfo.sanitize(raw)

    assertFalse(sanitized.contains("dande_user"))
    assertFalse(sanitized.contains("user@example.com"))
    assertFalse(sanitized.contains("abc.def.ghi"))
    assertFalse(sanitized.contains("supersecret123"))
    assertFalse(sanitized.contains("sbp_1234567890"))
    assertFalse(sanitized.contains("signature12345"))
    assertFalse(sanitized.contains("select=*"))
    assertFalse(sanitized.contains("192.168.1.42"))
    assertFalse(sanitized.contains("secret.db"))
    assertFalse(sanitized.contains("550e8400"))
    assertFalse(sanitized.contains("private song title"))
    assertTrue(sanitized.contains("[redacted]"))
  }

  @Test
  fun breadcrumbBufferIsBoundedToMaxSize() {
    repeat(DiagnosticInfo.MAX_BREADCRUMBS + 7) { i ->
      DiagnosticInfo.recordBreadcrumb(
        level = "WARN",
        tag = "Sync",
        message = "retry #$i",
        timestampIso = "2027-01-01T00:00:00Z",
      )
    }
    val snap = DiagnosticInfo.snapshotBreadcrumbs()
    assertEquals(DiagnosticInfo.MAX_BREADCRUMBS, snap.size)
    assertTrue(snap.first().contains("retry #7"))
    assertTrue(snap.last().contains("retry #26"))
  }

  @Test
  fun formatDebugReportIncludesMetadataAndSanitizedBreadcrumbs() {
    DiagnosticInfo.recordBreadcrumb(
      level = "ERROR",
      tag = "Network",
      message = "HTTP 502 token=topsecret",
      throwable = IllegalStateException("boom"),
      timestampIso = "2027-01-01T00:00:00Z",
    )
    val report =
      DiagnosticInfo.formatDebugReport(
        appVersionName = "1.4.12.19",
        appVersionCode = 177,
        buildType = "release",
        androidRelease = "16",
        androidSdk = 36,
        manufacturer = "Nothing",
        model = "A015",
        supportedAbis = listOf("arm64-v8a"),
      )

    assertTrue(report.contains("1.4.12.19 (177) [release]"))
    assertTrue(report.contains("Android: 16 (API 36)"))
    assertTrue(report.contains("Nothing A015"))
    assertTrue(report.contains("arm64-v8a"))
    assertTrue(report.contains("IllegalStateException"))
    assertFalse(report.contains("topsecret"))
  }
}
