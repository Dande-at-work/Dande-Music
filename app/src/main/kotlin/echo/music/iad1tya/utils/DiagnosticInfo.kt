package echo.music.iad1tya.utils

import android.os.Build
import android.util.Log
import echo.music.iad1tya.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import timber.log.Timber

/**
 * Privacy-conscious diagnostic report builder and bounded WARN/ERROR breadcrumb buffer.
 *
 * Intentionally excludes account credentials, OAuth/JWT tokens, emails, usernames/handles,
 * user IDs, file paths, song titles, playlists, messages, and private listening history.
 */
object DiagnosticInfo {
  const val MAX_BREADCRUMBS = 20
  private const val MAX_LINE_CHARS = 180

  private val lock = Any()
  private val breadcrumbs = ArrayDeque<String>()

  private val jwtRegex = Regex("""eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}""")
  private val bearerRegex = Regex("""(?i)\bbearer\s+\S+""")
  private val secretTokenRegex = Regex("""\b(?:sbp_|ghp_|gho_|ghu_|AIza)[A-Za-z0-9_-]{8,}""")
  private val kvSecretRegex =
    Regex("""(?i)\b(authorization|cookie|set-cookie|token|access_token|refresh_token|id_token|apikey|api_key|password|passwd|secret|private_key)\s*[:=]\s*[^\s,;}\]]+""")
  private val emailRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
  private val uuidRegex = Regex("""(?i)\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b""")
  private val urlQueryRegex = Regex("""(https?://[^\s?#]+)\?[^\s#]+""")
  private val ipv4Regex = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
  private val pathRegex = Regex("""/(?:data|storage|sdcard|mnt|home|Users)/[^\s,;:)]+""")
  private val longHandleRegex = Regex("""@[A-Za-z0-9_.-]{3,}""")
  private val longQuotedRegex = Regex(""""[^"\n]{24,}"""")
  private val whitespaceRegex = Regex("""\s+""")

  /** Strips credentials, tokens, personal identifiers, paths, and query params from log text. */
  fun sanitize(raw: String): String {
    var out = raw
    out = bearerRegex.replace(out, "Bearer [redacted]")
    out = jwtRegex.replace(out, "[redacted-jwt]")
    out = secretTokenRegex.replace(out, "[redacted-token]")
    out = kvSecretRegex.replace(out) { m -> "${m.groupValues[1]}=[redacted]" }
    out = emailRegex.replace(out, "[redacted-email]")
    out = urlQueryRegex.replace(out) { m -> "${m.groupValues[1]}?[redacted]" }
    out = uuidRegex.replace(out, "[uuid]")
    out = ipv4Regex.replace(out, "[ip]")
    out = pathRegex.replace(out, "[path]")
    out = longHandleRegex.replace(out, "[handle]")
    out = longQuotedRegex.replace(out, "\"[redacted]\"")
    out = whitespaceRegex.replace(out, " ").trim()
    return if (out.length > MAX_LINE_CHARS) out.take(MAX_LINE_CHARS - 1) + "…" else out
  }

  private fun nowUtcIso(): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
      timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date())

  fun recordBreadcrumb(
    level: String,
    tag: String?,
    message: String?,
    throwable: Throwable? = null,
    timestampIso: String = nowUtcIso(),
  ) {
    val safeTag = sanitize(tag.orEmpty()).ifBlank { "app" }.take(32)
    val safeLevel = level.uppercase(Locale.US).take(5)
    val safeMsg = sanitize(message.orEmpty())
    val safeErr = throwable?.javaClass?.simpleName?.takeIf { it.isNotBlank() }
    val summary =
      buildString {
        append(timestampIso)
        append(" [")
        append(safeLevel)
        append("] ")
        append(safeTag)
        if (safeErr != null) {
          append(" (")
          append(safeErr)
          append(")")
        }
        if (safeMsg.isNotBlank()) {
          append(": ")
          append(safeMsg)
        }
      }
    synchronized(lock) {
      breadcrumbs.addLast(summary)
      while (breadcrumbs.size > MAX_BREADCRUMBS) {
        breadcrumbs.removeFirst()
      }
    }
  }

  fun snapshotBreadcrumbs(): List<String> = synchronized(lock) { breadcrumbs.toList() }

  fun clearForTest() {
    synchronized(lock) { breadcrumbs.clear() }
  }

  /** Builds a privacy-safe plain-text debug summary suitable for pasting into issue reports. */
  fun formatDebugReport(
    appVersionName: String = BuildConfig.VERSION_NAME,
    appVersionCode: Int = BuildConfig.VERSION_CODE,
    buildType: String = BuildConfig.BUILD_TYPE,
    androidRelease: String = Build.VERSION.RELEASE ?: "unknown",
    androidSdk: Int = Build.VERSION.SDK_INT,
    manufacturer: String = Build.MANUFACTURER ?: "unknown",
    model: String = Build.MODEL ?: "unknown",
    supportedAbis: List<String> = Build.SUPPORTED_ABIS?.toList().orEmpty(),
    breadcrumbsList: List<String> = snapshotBreadcrumbs(),
  ): String = buildString {
    appendLine("Dande Music Debug Info (Sanitized)")
    appendLine("=".repeat(36))
    appendLine("App version: $appVersionName ($appVersionCode) [$buildType]")
    appendLine("Android: $androidRelease (API $androidSdk)")
    appendLine("Device: $manufacturer $model")
    if (supportedAbis.isNotEmpty()) {
      appendLine("ABIs: ${supportedAbis.joinToString(", ")}")
    }
    appendLine()
    appendLine("Recent error breadcrumbs (${breadcrumbsList.size}):")
    if (breadcrumbsList.isEmpty()) {
      appendLine("- (none recorded in this session)")
    } else {
      breadcrumbsList.forEach { appendLine("- $it") }
    }
    appendLine()
    appendLine("Privacy note: excludes credentials, tokens, emails, handles, paths, and listening history.")
  }.trimEnd()

  /** Lightweight Timber tree capturing only WARN/ERROR events as sanitized breadcrumbs. */
  class BreadcrumbTree : Timber.Tree() {
    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
      if (priority < Log.WARN) return
      val level = if (priority >= Log.ERROR) "ERROR" else "WARN"
      recordBreadcrumb(level = level, tag = tag, message = message, throwable = t)
    }
  }
}
