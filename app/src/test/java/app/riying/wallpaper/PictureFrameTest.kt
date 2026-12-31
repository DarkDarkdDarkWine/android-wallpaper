package app.riying.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureFrameTest {
    private val frame = PictureFrame(2000, 3000, 1080, 2400)

    @Test fun ordinaryPortraitKeeps675PercentOfWidth() {
        val box = frame.bounds(Crop())
        assertEquals(1350f, box.width, .001f)
        assertEquals(3000f, box.height, .001f)
        assertEquals(325f, box.left, .001f)
        assertEquals(box, PictureFrame(2000, 3000, 324, 720).bounds(Crop()))
    }

    @Test fun manualPanClampsToValidRangeAndFitPreservesFullPhoto() {
        assertEquals(0f, frame.bounds(Crop(x = -1f)).left, .001f)
        assertEquals(2000f, frame.bounds(Crop(x = 2f)).right, .001f)
        assertEquals(PictureRect(0f, 0f, 2000f, 3000f), frame.bounds(Crop(fit = true)))
        val tall = PictureFrame(900, 2600, 1080, 2400)
        assertEquals(600f, tall.bounds(Crop(y = 1f)).top, .001f)
    }

    @Test fun protectsCenteredAndOffCenterFacesAtFourScales() {
        for (x in listOf(320f, 1000f, 1680f)) {
            for (r in listOf(65f, 100f, 185f, 240f)) {
                val face = PictureRect(x - r, 1400f - r, x + r, 1400f + r)
                val crop = requireNotNull(frame.around(listOf(face), lock = true))
                val box = frame.bounds(crop)
                assertTrue(box.left < face.left && box.right > face.right)
                assertTrue(face.top - box.top >= box.height * .3f)
                assertTrue(face.bottom < box.bottom)
                if (x == 1000f) assertEquals(.5f, crop.x, .001f)
            }
        }
    }

    @Test fun multipleFacesMustAllFit() {
        val left = PictureRect(230f, 950f, 560f, 1400f)
        val near = PictureRect(875f, 1050f, 1220f, 1550f)
        val far = PictureRect(1500f, 1100f, 1800f, 1500f)
        val box = frame.bounds(requireNotNull(frame.around(listOf(left, near), lock = true)))
        assertTrue(box.left < left.left && box.right > near.right)
        assertNull(frame.around(listOf(left, far), lock = false))
    }

    @Test fun skipsUnknownFacesOversizedCloseUpsAndClippedHeads() {
        assertNull(frame.around(emptyList(), lock = false))
        for (halfWidth in listOf(620f, 680f, 730f, 800f)) {
            val face = PictureRect(1000f - halfWidth, 800f, 1000f + halfWidth, 2400f)
            assertNull(frame.around(listOf(face), lock = false))
        }
        assertNull(frame.around(listOf(PictureRect(700f, 20f, 1300f, 680f)), lock = false))
    }

    @Test fun onlyLockAndSharedScreensReserveClockSpace() {
        val upper = listOf(PictureRect(790f, 620f, 1210f, 1100f))
        assertNull(frame.around(upper, lock = true))
        assertEquals(.5f, requireNotNull(frame.around(upper, lock = false)).x, .001f)
    }

    @Test fun tallImageCanPanToProtectFaceBelowClock() {
        val tall = PictureFrame(1080, 4200, 1080, 2400)
        val face = PictureRect(320f, 2250f, 760f, 2910f)
        val box = tall.bounds(requireNotNull(tall.around(listOf(face), lock = true)))
        assertTrue(box.top > 0f)
        assertTrue(face.top - box.top >= 720f)
        assertTrue(face.bottom < box.bottom)
    }
}
