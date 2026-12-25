package echo.music.iad1tya.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Storage-smart offline artwork cache.
 * Saves downloaded cover art as compressed WebP (max 512px, ~80% quality) keyed by
 * `albumId` (or SHA-256 of the normalized URL) so tracks from the same album share a single file.
 */
object OfflineArtworkCache {
  private const val DIR_NAME = "offline_art"
  private const val MAX_DIM_PX = 512
  private const val COMPRESS_QUALITY = 80

  private fun cacheDir(context: Context): File {
    return File(context.filesDir, DIR_NAME).apply {
      if (!exists()) mkdirs()
    }
  }

  private fun keyFor(albumId: String?, artworkUrl: String): String {
    val rawKey = if (!albumId.isNullOrBlank()) "album_$albumId" else "url_${artworkUrl.substringBefore('?')}"
    val digest = MessageDigest.getInstance("SHA-256").digest(rawKey.toByteArray())
    return digest.joinToString("") { "%02x".format(it) }.take(32)
  }

  fun fileFor(context: Context, albumId: String?, artworkUrl: String): File {
    return File(cacheDir(context), "${keyFor(albumId, artworkUrl)}.webp")
  }

  fun getExistingFile(context: Context, albumId: String?, artworkUrl: String?): File? {
    if (artworkUrl.isNullOrBlank()) return null
    val file = fileFor(context, albumId, artworkUrl)
    return if (file.exists() && file.length() > 0L) file else null
  }

  /** Total bytes occupied by deduplicated offline artwork files. */
  fun totalSizeBytes(context: Context): Long {
    val dir = File(context.filesDir, DIR_NAME)
    if (!dir.exists()) return 0L
    return dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
  }

  /** Prefetch and persist cover art if not already cached for this album/URL. */
  suspend fun prefetch(context: Context, albumId: String?, artworkUrl: String?): File? =
    withContext(Dispatchers.IO) {
      if (artworkUrl.isNullOrBlank()) return@withContext null
      val target = fileFor(context, albumId, artworkUrl)
      if (target.exists() && target.length() > 0L) return@withContext target

      try {
        val conn = (URL(artworkUrl).openConnection() as HttpURLConnection).apply {
          connectTimeout = 8000
          readTimeout = 8000
          instanceFollowRedirects = true
        }
        val bytes = conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
        val scaled = scaleDownIfNeeded(decoded, MAX_DIM_PX)
        val format =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
          else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        FileOutputStream(target).use { out ->
          scaled.compress(format, COMPRESS_QUALITY, out)
        }
        if (scaled !== decoded) decoded.recycle()
        scaled.recycle()
        target
      } catch (e: Exception) {
        Timber.w(e, "Failed to prefetch offline artwork for $artworkUrl")
        target.delete()
        null
      }
    }

  private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= maxDim && h <= maxDim) return bitmap
    val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
    val nw = (w * ratio).toInt().coerceAtLeast(1)
    val nh = (h * ratio).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, nw, nh, true)
  }
}
