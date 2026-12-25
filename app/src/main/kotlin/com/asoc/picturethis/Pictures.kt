package com.asoc.picturethis

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import com.asoc.picturethis.core.Cancel
import com.asoc.picturethis.core.Frame
import com.asoc.picturethis.core.Mask
import com.asoc.picturethis.core.ProtectedDigest
import com.asoc.picturethis.core.Renderer
import com.asoc.picturethis.core.RowSource
import com.asoc.picturethis.core.Scene
import com.asoc.picturethis.core.reduced
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Reading and writing picture files. Everything is worked on as upright, 8 bit sRGB. */
object Pictures {
    /** Photos above this are edited and exported at half their width and height. The original file is kept as it is. */
    const val MAX_PIXELS = 25_000_000L
    const val FOLDER = "Picture This"

    /** Upright size of a picture file. */
    fun measure(source: ImageDecoder.Source): Pair<Int, Int> {
        var w = 0; var h = 0
        try {
            ImageDecoder.decodeDrawable(source) { d, info, _ ->
                w = info.size.width; h = info.size.height
                // Only the header is wanted, so decode as little as possible.
                d.setTargetSize(1, 1)
            }
        } catch (e: ImageDecoder.DecodeException) {
            throw IOException("not a picture this phone can read", e)
        }
        return w to h
    }

    fun workingSize(w: Int, h: Int): Pair<Int, Int> {
        var a = w; var b = h
        while (a.toLong() * b > MAX_PIXELS) { a = maxOf(1, a / 2); b = maxOf(1, b / 2) }
        return a to b
    }

    /** The whole picture, upright, in memory the app may write to. */
    fun decode(source: ImageDecoder.Source, longSide: Int = Int.MAX_VALUE): Bitmap {
        val b = ImageDecoder.decodeBitmap(source) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.isMutableRequired = true
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            var (w, h) = workingSize(info.size.width, info.size.height)
            while (maxOf(w, h) / 2 >= longSide) { w /= 2; h /= 2 }
            if (w != info.size.width || h != info.size.height) d.setTargetSize(maxOf(1, w), maxOf(1, h))
        }
        val plain = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, true).also { b.recycle() }
        if (!plain.hasAlpha()) return plain
        // See-through pictures are laid on black.
        val flat = Bitmap.createBitmap(plain.width, plain.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply { drawColor(Color.BLACK); drawBitmap(plain, 0f, 0f, null) }
        plain.recycle()
        flat.setHasAlpha(false)
        return flat
    }

    class Rows(private val b: Bitmap) : RowSource {
        override val width = b.width
        override val height = b.height
        override fun read(y: Int, rows: Int, out: IntArray) = b.getPixels(out, 0, width, 0, y, width, rows)
    }

    fun bitmap(f: Frame): Bitmap = Bitmap.createBitmap(f.argb, f.width, f.height, Bitmap.Config.ARGB_8888)

    fun jpeg(b: Bitmap, quality: Int): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    /** What came out of an export. [protectedPixels] is null when nothing was protected. */
    class Result(val uri: Uri, val name: String, val width: Int, val height: Int, val protectedPixels: Long?, val equal: Boolean?)

    /**
     * Renders [scene] at full working size and saves it to the phone's pictures.
     *
     * One full-size bitmap is held at a time: rows are rendered into the same bitmap they came from, because the only
     * thing a pixel needs from its surroundings is the blur, which is worked out beforehand on a reduced copy.
     * For PNG the saved file is then read back, and its protected pixels are compared with the original's.
     */
    fun export(context: Context, original: File, scene: Scene, subject: Mask?, protect: Mask?, png: Boolean, cancel: Cancel, progress: (Float) -> Unit): Result {
        var bitmap = decode(ImageDecoder.createSource(original))
        val w = bitmap.width; val h = bitmap.height
        var digest: String? = null
        var count = 0L
        try {
            val proxy = Rows(bitmap).reduced(PROXY)
            progress(0.06f)
            val renderer = Renderer(scene, w, h, proxy, subject, protect, 12f, cancel)
            progress(0.2f)
            val before = protect?.let { ProtectedDigest(it, w, h) }
            val rows = IntArray(w * BAND)
            var y = 0
            while (y < h) {
                cancel.check()
                val n = minOf(BAND, h - y)
                bitmap.getPixels(rows, 0, w, 0, y, w, n)
                before?.add(y, n, rows)
                renderer.render(y, n, rows, rows)
                bitmap.setPixels(rows, 0, w, 0, y, w, n)
                y += n
                progress(0.2f + 0.55f * y / h)
            }
            before?.let { digest = it.finish(); count = it.count }
        } catch (t: Throwable) {
            bitmap.recycle(); throw t
        }

        val time = System.currentTimeMillis()
        val name = "PictureThis_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(time)) + if (png) ".png" else ".jpg"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, if (png) "image/png" else "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + FOLDER)
            put(MediaStore.Images.Media.DATE_TAKEN, time)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: run { bitmap.recycle(); throw IOException("the phone would not make a new picture") }
        try {
            resolver.openOutputStream(uri)?.use {
                if (!bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, if (png) 100 else 95, it)) throw IOException("could not write the picture")
            } ?: throw IOException("could not write the picture")
            bitmap.recycle()
            progress(0.9f)
            cancel.check()
            var equal: Boolean? = null
            if (png && protect != null && count > 0) {
                bitmap = decode(ImageDecoder.createSource(resolver, uri))
                val after = ProtectedDigest(protect, w, h)
                val rows = IntArray(w * BAND)
                var y = 0
                while (y < h && bitmap.width == w && bitmap.height == h) { val n = minOf(BAND, h - y); bitmap.getPixels(rows, 0, w, 0, y, w, n); after.add(y, n, rows); y += n }
                bitmap.recycle()
                equal = after.count == count && after.finish() == digest
                if (!equal) throw IOException("the protected pixels did not match after saving")
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            progress(1f)
            return Result(uri, name, w, h, if (protect != null && count > 0) count else null, equal)
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    fun thumbnail(context: Context, uri: Uri): Bitmap? = try { context.contentResolver.loadThumbnail(uri, Size(256, 256), null) } catch (_: Exception) { null }

    private const val PROXY = 1280
    private const val BAND = 64
}
