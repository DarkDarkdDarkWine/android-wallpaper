package app.riying.wallpaper

import android.os.Build
import android.util.Size
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun requireDisposableEmulator() {
        assumeTrue(Build.HARDWARE.startsWith("ranchu") || Build.HARDWARE=="goldfish")
        assumeTrue(InstrumentationRegistry.getArguments().getString("temporaryDevice")=="yes")
    }

    @Test fun portraitWithoutUsableFaceCropKeepsTheOriginalOnManualRequests() {
        val landscape = Gallery.download(context, bundled.last())
        val people = topics.single { it.id == "portrait" }
        val manual = RotationQueue(context, manual = true)
        val automatic = RotationQueue(context, manual = false)
        assertNull(automatic.cropFor(people, landscape, Target.BOTH))
        assertEquals(Crop(fit = true), manual.cropFor(people, landscape, Target.BOTH))
    }

    @Test fun manualNextWithoutWifiCanChangeThreeTimesWhileAutoIsOff() {
        requireDisposableEmulator()
        assumeTrue(!Gallery.wifi(context))
        Store.edit(context) { State() }
        val first = Gallery.download(context, cover)
        Rotation.apply(context, first)
        for (expected in listOf("lake", "dawn", "lake")) {
            val before = Pictures.ids(context, Target.HOME)
            Rotation.next(context)
            assertNotEquals(before, Pictures.ids(context, Target.HOME))
            val state = Store.read(context)
            assertEquals(expected, state.history.first().id)
            assertFalse(state.enabled)
            assertTrue(state.wifiOnly)
        }
    }

    @Test fun onlyPersonalDoesNotFallBackToBundledImages() {
        requireDisposableEmulator()
        val first = Gallery.download(context, cover)
        Store.edit(context) { State(localOnly = true, history = listOf(first), favorites = listOf(first)) }
        val before = Pictures.ids(context, Target.HOME)
        assertThrows(IOException::class.java) { Rotation.next(context) }
        assertEquals(before, Pictures.ids(context, Target.HOME))
        assertEquals(listOf(first), Store.read(context).history)
    }

    @Test fun recommendationsCanChangeWithoutWritingTheWallpaper() {
        requireDisposableEmulator()
        assumeTrue(!Gallery.wifi(context))
        Store.edit(context) { State() }
        val before = Pictures.ids(context, Target.BOTH)
        val first = Rotation.next(context, cover)
        assertEquals("lake", first.id)
        assertEquals("dawn", Rotation.next(context, first).id)
        assertEquals(before, Pictures.ids(context, Target.BOTH))
        assertTrue(Store.read(context).history.isEmpty())
    }

    @Test fun offlineNextRespectsTopicsAndBlocks() {
        requireDisposableEmulator()
        assumeTrue(!Gallery.wifi(context))
        val before = Pictures.ids(context, Target.BOTH)
        for (state in listOf(State(selected = setOf("portrait")), State(blocked = listOf(bundled.last())))) {
            Store.edit(context) { state.copy(history = listOf(cover)) }
            assertThrows(IOException::class.java) { Rotation.next(context) }
            assertEquals(before, Pictures.ids(context, Target.BOTH))
        }
    }

    @Test fun manualSearchRecoversFromOneTransientFailure() {
        requireDisposableEmulator()
        Store.edit(context) { State(selected = setOf("nature"), wifiOnly = false) }
        val cached = Gallery.download(context, bundled.last()).copy(topic = "nature")
        var requests = 0
        RotationQueue(context, manual = true).fill { _, _, _ ->
            if (++requests == 1) throw IOException("connection reset")
            listOf(cached)
        }
        val queued = Store.read(context).queue.single()
        assertEquals(cached.id, queued.id)
        assertEquals(cached.hash, queued.hash)
        assertTrue(Store.read(context).history.isEmpty())
    }

    @Test fun manualSearchHonorsRateLimit() {
        requireDisposableEmulator()
        Store.edit(context) { State(wifiOnly = false) }
        var requests = 0
        assertThrows(Gallery.RateLimited::class.java) {
            RotationQueue(context, manual = true).fill { _, _, _ ->
                requests++
                throw Gallery.RateLimited()
            }
        }
        assertEquals(1, requests)
        assertTrue(Store.read(context).queue.isEmpty())
    }

    /** Explicit opt-in: downloads real original images and changes both emulator screens. */
    @Test fun livePortraitNextOnBothScreens() {
        requireDisposableEmulator()
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveGallery") == "yes")
        val people = topics.filter { it.category == "001" }.map { it.id }.toSet()
        Store.edit(context) { State(target = Target.BOTH, selected = people, wifiOnly = false) }
        Rotation.apply(context, Gallery.download(context, cover))
        repeat(2) {
            val home = Pictures.ids(context, Target.HOME)
            val lock = Pictures.ids(context, Target.LOCK)
            Rotation.next(context)
            val after = Store.read(context)
            assertTrue(after.history.first().topic in people)
            assertEquals(it + 2, after.history.size)
            assertNotEquals(home, Pictures.ids(context, Target.HOME))
            assertNotEquals(lock, Pictures.ids(context, Target.LOCK))
            assertFalse(after.enabled)
        }
    }

    @Test fun localFaceAndBothRenderingModes() {
        val image = Gallery.download(context,cover)
        val file = Gallery.file(context,image)
        val size = Size(450,1000)
        assertNotNull("内置人像应能在本机检测", Pictures.suggest(file,size,Target.HOME))
        for (crop in listOf(Crop(),Crop(fit=true))) {
            val bitmap = Pictures.render(file,size,crop)
            assertEquals(450,bitmap.width)
            assertEquals(1000,bitmap.height)
            assertNotEquals(bitmap.getPixel(200,120),bitmap.getPixel(200,780))
            bitmap.recycle()
        }
    }

    @Test fun offlineRotationOnDisposableEmulator() {
        requireDisposableEmulator()
        val photos = bundled.map { Gallery.download(context,it).copy(crop=Crop()) }
        Store.edit(context) { State(enabled=true,localOnly=true,hours=6,favorites=photos) }
        Rotation.configure(context)
        Rotation.apply(context,photos.first())
        val initial = Pictures.ids(context, Target.HOME)
        assertTrue(initial.isNotEmpty())
        val work = WorkManager.getInstance(context).getWorkInfosForUniqueWork("riying.rotate")
            .get(10,TimeUnit.SECONDS)
        assertTrue(work.any { !it.state.isFinished })
        Store.edit(context) { it.copy(nextAt=System.currentTimeMillis()-5000L) }
        Rotation.runDue(context) { false }
        assertNotEquals(initial,Pictures.ids(context,Target.HOME))
        val after = Store.read(context)
        assertEquals("lake",after.history.first().id)
        assertTrue(after.nextAt>System.currentTimeMillis())
        Rotation.runDue(context) { false }
        assertEquals(after.lastAt, Store.read(context).lastAt)
        Pictures.apply(context, Gallery.file(context,photos.first()),Target.HOME,Crop())
        Store.edit(context) { it.copy(nextAt=System.currentTimeMillis()-1) }
        Rotation.runDue(context) { false }
        assertFalse(Store.read(context).enabled)
    }
}
