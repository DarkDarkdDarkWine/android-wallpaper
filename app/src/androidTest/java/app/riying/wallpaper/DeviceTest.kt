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
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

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
        assumeTrue(Build.HARDWARE.startsWith("ranchu") || Build.HARDWARE=="goldfish")
        assumeTrue(InstrumentationRegistry.getArguments().getString("temporaryDevice")=="yes")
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
