package de.komet.chat.llm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * Camera/gallery images become upright, downscaled PNG bytes before they reach the
 * model. LiteRT-LM expects an image the runtime can patchify; JPEG proved unreliable
 * with the Gemma 4 vision encoder, PNG is what Google AI Edge Gallery uses too.
 *
 * PDF pages take the same route: each page is rendered to a bitmap, so a 3-page
 * document becomes three images the vision model can read without any OCR pipeline.
 */
object ImagePreprocessor {

    class Prepared(
        val pngBytes: ByteArray,
        val file: File,
        val width: Int,
        val height: Int,
    )

    private const val MAX_DIM = 896

    /** Temp file + content URI for ActivityResultContracts.TakePicture. */
    fun cameraTarget(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "shot_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    suspend fun prepare(context: Context, uri: Uri): Prepared = withContext(Dispatchers.IO) {
        val orientation = readOrientation(context, uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val sample = maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / MAX_DIM)

        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: error("Bild konnte nicht gelesen werden")

        val upright = applyOrientation(decoded, orientation)
        val scaled = scaleDown(upright, MAX_DIM)
        if (scaled !== upright) upright.recycle()
        save(context, scaled)
    }

    /** How many pages the document has, without rendering anything. */
    suspend fun pageCount(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        runCatching {
            openDescriptor(context, uri)?.use { descriptor ->
                PdfRenderer(descriptor).use { it.pageCount }
            } ?: 0
        }.getOrDefault(0)
    }

    /** Renders up to [maxPages] PDF pages as separate images. */
    suspend fun preparePdf(context: Context, uri: Uri, maxPages: Int = 3): List<Prepared> =
        withContext(Dispatchers.IO) {
            val result = mutableListOf<Prepared>()
            val descriptor = openDescriptor(context, uri) ?: error("PDF konnte nicht geöffnet werden")
            PdfRenderer(descriptor).use { renderer ->
                val pages = minOf(maxPages, renderer.pageCount)
                for (index in 0 until pages) {
                    renderer.openPage(index).use { page ->
                        val factor = minOf(MAX_DIM.toFloat() / page.width, MAX_DIM.toFloat() / page.height)
                        val width = (page.width * factor).toInt().coerceAtLeast(1)
                        val height = (page.height * factor).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        result.add(save(context, bitmap))
                    }
                }
            }
            descriptor.close()
            if (result.isEmpty()) error("PDF enthält keine Seiten")
            result
        }

    private fun openDescriptor(context: Context, uri: Uri): ParcelFileDescriptor? =
        context.contentResolver.openFileDescriptor(uri, "r")

    private fun save(context: Context, bitmap: Bitmap): Prepared {
        val bytes = ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        val dir = File(context.filesDir, "images").apply { mkdirs() }
        val file = File(dir, "${UUID.randomUUID()}.png")
        file.writeBytes(bytes)
        val prepared = Prepared(bytes, file, bitmap.width, bitmap.height)
        bitmap.recycle()
        return prepared
    }

    private fun readOrientation(context: Context, uri: Uri): Int = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            when (
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            ) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    }.getOrDefault(0)

    private fun applyOrientation(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val factor = maxDim.toFloat() / longest
        val width = (bitmap.width * factor).toInt().coerceAtLeast(1)
        val height = (bitmap.height * factor).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }
}
