package app.riying.wallpaper

import kotlin.math.max
import kotlin.math.min

/** All positions here are in upright source pixels, before applying the user crop. */
internal data class PictureRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

internal class PictureFrame(
    private val width: Int,
    private val height: Int,
    screenWidth: Int,
    screenHeight: Int,
) {
    init {
        require(width > 0 && height > 0 && screenWidth > 0 && screenHeight > 0)
    }

    private val aspect = screenWidth.toFloat() / screenHeight
    private val frameWidth = min(width.toFloat(), height * aspect)
    private val frameHeight = min(height.toFloat(), width / aspect)
    private val panX = width - frameWidth
    private val panY = height - frameHeight

    fun bounds(crop: Crop): PictureRect {
        if (crop.fit) return PictureRect(0f, 0f, width.toFloat(), height.toFloat())
        val x = panX * crop.x.coerceIn(0f, 1f)
        val y = panY * crop.y.coerceIn(0f, 1f)
        return PictureRect(x, y, x + frameWidth, y + frameHeight)
    }

    /**
     * Intersect all allowed frame origins. A face near the left limits rightward panning
     * and vice versa. Reserve extra space around hair and under the lock-screen clock.
     * No feasible origin means this image should not be auto-applied.
     */
    fun around(faces: List<PictureRect>, lock: Boolean): Crop? {
        if (faces.isEmpty()) return null
        var minX = 0f
        var maxX = panX
        var minY = 0f
        var maxY = panY
        for (face in faces) {
            if (face.width <= 0 || face.height <= 0) return null
            val side = max(frameWidth * .045f, face.width * .1f)
            val above = max(frameHeight * (if (lock) .30f else .06f), face.height * .35f)
            val below = max(frameHeight * .06f, face.height * .1f)
            minX = max(minX, face.right + side - frameWidth)
            maxX = min(maxX, face.left - side)
            minY = max(minY, face.bottom + below - frameHeight)
            maxY = min(maxY, face.top - above)
        }
        if (minX > maxX || minY > maxY) return null

        val centerX = (faces.minOf { it.left } + faces.maxOf { it.right }) / 2f
        val centerY = (faces.minOf { it.top } + faces.maxOf { it.bottom }) / 2f
        val left = (centerX - frameWidth * .5f).coerceIn(minX, maxX)
        val top = (centerY - frameHeight * (if (lock) .51f else .38f)).coerceIn(minY, maxY)
        return Crop(
            x = if (panX >= 1f) left / panX else .5f,
            y = if (panY >= 1f) top / panY else .5f,
        )
    }
}
