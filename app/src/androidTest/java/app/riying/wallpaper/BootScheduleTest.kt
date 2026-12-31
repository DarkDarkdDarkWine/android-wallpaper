package app.riying.wallpaper

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/** Two-phase smoke test only for an explicitly selected disposable emulator. */
@RunWith(AndroidJUnit4::class)
class BootScheduleTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun requireEmulator() {
        assumeTrue(Build.HARDWARE=="ranchu" || Build.HARDWARE=="goldfish")
        assumeTrue(InstrumentationRegistry.getArguments().getString("temporaryDevice")=="reboot")
    }

    @Test fun arm() {
        requireEmulator()
        val images = bundled.map { Gallery.download(context,it).copy(crop=Crop()) }
        Store.edit(context) { State(enabled=true,localOnly=true,hours=6,favorites=images) }
        Rotation.apply(context, images.first())
        // Keep the production interval and worker, bringing just the first trigger forward.
        val due = System.currentTimeMillis()+55_000
        Store.edit(context) { it.copy(nextAt=due) }
        val request = PeriodicWorkRequestBuilder<RotationWorker>(6, TimeUnit.HOURS)
            .setNextScheduleTimeOverride(due).build()
        val manager = WorkManager.getInstance(context)
        // Start a fresh periodic sequence for each test run. Updating the previous test's
        // work would retain its 15-minute minimum interval and mask the shortened first delay.
        manager.cancelUniqueWork("riying.rotate").result.get(15,TimeUnit.SECONDS)
        manager.enqueueUniquePeriodicWork("riying.rotate", ExistingPeriodicWorkPolicy.UPDATE, request)
            .result.get(15,TimeUnit.SECONDS)
        // Allow WorkManager to register the OS job and activate its asynchronous boot receiver
        // before instrumentation tears down the application's process.
        Thread.sleep(3500)
        assertTrue(Store.read(context).history.first().id == "dawn")
    }

    @Test fun verifyAfterBoot() {
        requireEmulator()
        val state = Store.read(context)
        assertTrue(state.history.map { it.id } == listOf("lake","dawn"))
        assertTrue(state.status == "已自动更换壁纸")
        assertTrue(state.ids == Pictures.ids(context,Target.HOME))
        assertTrue(state.nextAt > System.currentTimeMillis())
        assertTrue(WorkManager.getInstance(context).getWorkInfosForUniqueWork("riying.rotate")
            .get(10,TimeUnit.SECONDS).any { !it.state.isFinished })
    }
}
