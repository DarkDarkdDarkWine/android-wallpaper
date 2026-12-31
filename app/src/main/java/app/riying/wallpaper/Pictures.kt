package app.riying.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import androidx.exifinterface.media.ExifInterface
import android.util.Size
import android.view.Display
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** File operations, detection, rendering and wallpaper writes must run off the main thread. */
object Pictures {
    @Suppress("DEPRECATION")
    fun screen(context: Context): Size {
        // Also works from WorkManager without an Activity or a window to measure.
        val point = Point()
        context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.getRealSize(point)
        if (point.x <= 0 || point.y <= 0) {
            val metrics = context.resources.displayMetrics
            point.set(metrics.widthPixels, metrics.heightPixels)
        }
        return Size(min(point.x, point.y), max(point.x, point.y))
    }

    fun dimensions(file: File): Size = Source(file).size

    /** Returns null if this image should be skipped in automatic portrait rotation. */
    fun suggest(file: File, size: Size, target: Target): Crop? {
        return try {
            val source = Source(file)
            val factor = min(1f, 1440f / max(source.size.width, source.size.height))
            val width = (source.size.width * factor).roundToInt()
            val height = (source.size.height * factor).roundToInt()
            if (min(width, height) < 100) return null
            val thumbnail = source.render(Size(width, height), Crop())
            val options = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setMinFaceSize(.08f)
                .build()
            val faces = FaceDetection.getClient(options).use { detector ->
                val task = detector.process(InputImage.fromBitmap(thumbnail, 0))
                Tasks.await(task, 20, TimeUnit.SECONDS).map {
                    val b = it.boundingBox
                    PictureRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
                }
            }
            thumbnail.recycle()
            PictureFrame(width, height, size.width, size.height).around(faces, target != Target.HOME)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (_: Exception) {
            // A corrupt file or unavailable detector must not trigger an unsafe center crop.
            null
        } catch (_: LinkageError) {
            null
        }
    }

    fun render(file: File, size: Size, crop: Crop): Bitmap = Source(file).render(size, crop)

    fun apply(context: Context, file: File, target: Target, crop: Crop, stopped: () -> Boolean = { false }) {
        val manager = WallpaperManager.getInstance(context)
        val flags = when (target) {
            Target.HOME -> WallpaperManager.FLAG_SYSTEM
            Target.LOCK -> WallpaperManager.FLAG_LOCK
            Target.BOTH -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
        }
        try {
            check(manager.isWallpaperSupported) { "此设备不支持设置壁纸" }
            check(manager.isSetWallpaperAllowed) { "设备管理策略禁止更换壁纸" }
            val bitmap = render(file, screen(context), crop)
            try {
                if (stopped()) throw java.util.concurrent.CancellationException()
                val result = manager.setBitmap(bitmap, null, false, flags)
                if (result <= 0) throw IOException("系统未能设置壁纸，请检查设备的壁纸设置")
            } finally {
                bitmap.recycle()
            }
        } catch (e: SecurityException) {
            throw IOException("系统拒绝更换壁纸，请检查应用权限", e)
        } catch (e: UnsupportedOperationException) {
            throw IOException("此设备不支持所选的壁纸位置", e)
        }
    }

    /** Public system IDs only. When no dedicated lock wallpaper exists it mirrors home. */
    fun ids(context: Context, target: Target): String = try {
        val manager = WallpaperManager.getInstance(context)
        fun home() = "H" + manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        fun lock() = manager.getWallpaperId(WallpaperManager.FLAG_LOCK)
        when (target) {
            Target.HOME -> home()
            Target.LOCK -> lock().let { if (it > 0) "L$it" else "L/${home()}" }
            Target.BOTH -> home() + "/L" + lock()
        }
    } catch (_: RuntimeException) {
        ""
    }
}

private class Source(private val file: File) {
    private val raw: Rect
    private val orientation = Matrix()
    val size: Size

    init {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("无法读取图片尺寸")
        raw = Rect(0, 0, bounds.outWidth, bounds.outHeight)
        val exif = try {
            ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }
        when (exif) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> orientation.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> orientation.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> orientation.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                orientation.setRotate(90f)
                orientation.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> orientation.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                orientation.setRotate(-90f)
                orientation.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> orientation.setRotate(-90f)
        }
        val upright = RectF(raw)
        orientation.mapRect(upright)
        orientation.postTranslate(-upright.left, -upright.top)
        size = Size(upright.width().roundToInt(), upright.height().roundToInt())
    }

    // Decode only the area needed by the upright crop. Fall back on a sampled full
    // decode for formats whose platform codec does not support region decoding.
    @Suppress("DEPRECATION")
    private fun decode(region: Rect, scale: Float): Bitmap {
        fun options(): BitmapFactory.Options = BitmapFactory.Options().apply {
            inSampleSize = 1
            val pixels = region.width().toLong() * region.height()
            while (scale * inSampleSize <= .5f || pixels / inSampleSize / inSampleSize > 9_000_000L) {
                inSampleSize *= 2
            }
        }
        if (region != raw) {
            try {
                val decoder = BitmapRegionDecoder.newInstance(file.path, false)
                try {
                    decoder.decodeRegion(region, options())?.let { return it }
                } finally {
                    decoder.recycle()
                }
            } catch (_: IOException) {
                // Unsupported region codec.
            }
            region.set(raw)
        }
        return BitmapFactory.decodeFile(file.path, options()) ?: throw IOException("图片损坏或格式不受支持")
    }

    fun render(target: Size, crop: Crop): Bitmap {
        val width = target.width
        val height = target.height
        val frame = PictureFrame(size.width, size.height, width, height)
        val box = frame.bounds(crop)
        val scale = min(width / box.width, height / box.height)
        val rawBox = RectF(box.left, box.top, box.right, box.bottom)
        val inverse = Matrix()
        orientation.invert(inverse)
        inverse.mapRect(rawBox)
        val region = Rect()
        rawBox.roundOut(region)
        require(region.intersect(raw)) { "图片裁切范围不可用" }
        val decoded = decode(region, scale)
        try {
            // Map sampled pixels back to the original coordinate space first. The same
            // transform handles preview, final size and rotated/mirrored EXIF images.
            val pixels = Matrix().apply {
                setScale(region.width().toFloat() / decoded.width, region.height().toFloat() / decoded.height)
                postTranslate(region.left.toFloat(), region.top.toFloat())
                postConcat(orientation)
            }
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            fun draw(canvas: Canvas, visible: PictureRect) {
                val s = min(canvas.width / visible.width, canvas.height / visible.height)
                val transform = Matrix(pixels).apply {
                    postTranslate(-visible.left, -visible.top)
                    postScale(s, s)
                    postTranslate((canvas.width - visible.width * s) / 2, (canvas.height - visible.height * s) / 2)
                }
                canvas.drawBitmap(decoded, transform, paint)
            }
            val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            canvas.drawColor(Color.BLACK)
            if (crop.fit) {
                val bgWidth = 48
                val bgHeight = (height.toFloat() / width * bgWidth).roundToInt().coerceIn(1, 256)
                val bg = Bitmap.createBitmap(bgWidth, bgHeight, Bitmap.Config.ARGB_8888)
                draw(Canvas(bg), frame.bounds(Crop()))
                soften(bg)
                canvas.drawBitmap(bg, null, Rect(0, 0, width, height), paint)
                canvas.drawColor(0x33000000)
                bg.recycle()
            }
            draw(canvas, box)
            return result
        } finally {
            decoded.recycle()
        }
    }

    /** Small background only. Three box passes approximate a Gaussian on all API levels. */
    private fun soften(bitmap: Bitmap) {
        val width = bitmap.width
        val height = bitmap.height
        val input = IntArray(width * height)
        val temp = IntArray(input.size)
        bitmap.getPixels(input, 0, width, 0, 0, width, height)
        fun pass(src: IntArray, dst: IntArray, rows: Int, cols: Int) {
            for (y in 0 until rows) for (x in 0 until cols) {
                var red = 0
                var green = 0
                var blue = 0
                for (delta in -3..3) {
                    val pixel = src[y * cols + (x + delta).coerceIn(0, cols - 1)]
                    red += Color.red(pixel)
                    green += Color.green(pixel)
                    blue += Color.blue(pixel)
                }
                // Transpose on output, so the next horizontal pass covers the other axis.
                dst[x * rows + y] = Color.rgb(red / 7, green / 7, blue / 7)
            }
        }
        repeat(3) {
            pass(input, temp, height, width)
            pass(temp, input, width, height)
        }
        bitmap.setPixels(input, 0, width, 0, 0, width, height)
    }
}
