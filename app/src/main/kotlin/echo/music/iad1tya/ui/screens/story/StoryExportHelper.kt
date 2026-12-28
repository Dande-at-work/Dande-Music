package echo.music.iad1tya.ui.screens.story

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Export and share helper for Dande Music Story Cards and Weekly Vibe Receipts.
 *
 * Saves gallery images to `Pictures/Dande Music` (leaving legacy Wrapped exports in
 * `Pictures/Echo Music` completely untouched) and shares temporary PNGs via the app's
 * existing [FileProvider] (`${applicationId}.FileProvider`, `cache/images/`).
 */
object StoryExportHelper {

  const val STORY_WIDTH_PX = 1080f
  const val STORY_HEIGHT_PX = 1920f
  const val GALLERY_RELATIVE_PATH = "Dande Music"
  private const val INSTAGRAM_PACKAGE = "com.instagram.android"

  suspend fun exportLayerBitmap(layer: GraphicsLayer): Bitmap =
    layer.toImageBitmap().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)

  suspend fun saveToGallery(context: Context, bitmap: Bitmap, fileName: String): Boolean =
    withContext(Dispatchers.IO) {
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext false
      runCatching {
          val resolver = context.contentResolver
          val values =
            ContentValues().apply {
              put(MediaStore.MediaColumns.DISPLAY_NAME, "$fileName.png")
              put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
              put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/$GALLERY_RELATIVE_PATH",
              )
              put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
          val uri =
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
              ?: error("MediaStore refused the image")
          resolver.openOutputStream(uri)?.use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
          } ?: error("No output stream")
          values.clear()
          values.put(MediaStore.MediaColumns.IS_PENDING, 0)
          resolver.update(uri, values, null, null)
          true
        }
        .getOrDefault(false)
    }

  suspend fun shareImage(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
    caption: String,
  ) {
    val uri = withContext(Dispatchers.IO) { writeCacheUri(context, bitmap, fileName) }
    val intent =
      Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        if (caption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, caption)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
    context.startActivity(Intent.createChooser(intent, "Share"))
  }

  suspend fun shareToInstagramStory(
    context: Context,
    card: Bitmap,
    topColor: Color,
    bottomColor: Color,
  ): Boolean {
    val uri =
      withContext(Dispatchers.IO) {
        writeCacheUri(context, roundCorners(card, card.width * 0.04f), "dande_story_sticker")
      }
    val intent =
      Intent("com.instagram.share.ADD_TO_STORY").apply {
        setPackage(INSTAGRAM_PACKAGE)
        type = "image/png"
        putExtra("interactive_asset_uri", uri)
        putExtra("top_background_color", topColor.hex())
        putExtra("bottom_background_color", bottomColor.hex())
        putExtra("source_application", context.packageName)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    return try {
      context.grantUriPermission(INSTAGRAM_PACKAGE, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
      context.startActivity(intent)
      true
    } catch (_: ActivityNotFoundException) {
      false
    } catch (_: SecurityException) {
      false
    }
  }

  private fun writeCacheUri(context: Context, bitmap: Bitmap, prefix: String): Uri {
    val dir = File(context.cacheDir, "images").apply { mkdirs() }
    val file = File(dir, "${prefix}_${UUID.randomUUID()}.png")
    FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
  }

  private fun Color.hex(): String = String.format("#%06X", 0xFFFFFF and toArgb())

  private fun roundCorners(source: Bitmap, radius: Float): Bitmap {
    val out = createBitmap(source.width, source.height)
    val canvas = Canvas(out)
    val paint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
      }
    canvas.drawRoundRect(
      RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()),
      radius,
      radius,
      paint,
    )
    return out
  }
}
