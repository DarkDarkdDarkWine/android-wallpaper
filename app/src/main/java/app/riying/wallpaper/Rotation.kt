package app.riying.wallpaper

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

object Rotation {
    private const val ROTATE = "riying.rotate"
    private const val REFILL = "riying.refill"

    // Serialize the system wallpaper write and its history entry. Network work never holds this lock.
    private val applyLock = Any()

    internal fun <T> locked(action: () -> T): T = synchronized(applyLock, action)

    fun configure(context: Context) = synchronized(applyLock) {
        val now = System.currentTimeMillis()
        val state = Store.edit(context) { s ->
            s.copy(
                nextAt = RotationPolicy.nextAt(s, now),
                ids = if (s.enabled) Pictures.ids(context, s.target) else "",
                queue = availableQueue(context, s)
            )
        }
        schedule(context, state)
        enqueueRefill(context, state, replace = true)
    }

    private fun schedule(context: Context, state: State) {
        val manager = WorkManager.getInstance(context)
        if (!state.enabled) {
            manager.cancelUniqueWork(ROTATE)
            return
        }
        // UPDATE preserves a running worker; the override is consumed by the next execution.
        // There is deliberately no connectivity constraint on applying a cached image.
        val request = PeriodicWorkRequestBuilder<RotationWorker>(state.hours.toLong(), TimeUnit.HOURS)
            .setNextScheduleTimeOverride(state.nextAt)
            .build()
        manager.enqueueUniquePeriodicWork(ROTATE, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    private fun enqueueRefill(context: Context, state: State, replace: Boolean = false) {
        val manager = WorkManager.getInstance(context)
        if (!state.enabled || state.localOnly || state.selected.isEmpty()) {
            manager.cancelUniqueWork(REFILL)
            return
        }
        if (state.queue.size >= RotationPolicy.CAPACITY) return
        val network = if (state.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<RotationRefillWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        manager.enqueueUniqueWork(REFILL, policy, request)
    }

    fun refill(context: Context) {
        enqueueRefill(context, Store.read(context))
    }

    private fun availableQueue(context: Context, s: State) =
        RotationPolicy.queue(s) { Gallery.file(context, it).isFile }

    private fun prepare(context: Context): State {
        val current = Store.read(context)
        val valid = availableQueue(context, current)
        if (valid == current.queue) return current
        return Store.edit(context) { it.copy(queue = availableQueue(context, it)) }
    }

    /** Direct user choice from preview, including history and device imports. */
    fun apply(context: Context, photo: Photo) = synchronized(applyLock) {
        val state = Store.read(context)
        if (state.isBlocked(photo)) throw IOException("请先取消屏蔽这张图片")
        commit(context, state, photo, automatic = false)
    }

    fun next(context: Context, stopped: () -> Boolean = { false }) {
        val initial = prepare(context)
        if (!initial.localOnly && initial.queue.isEmpty()) {
            try {
                RotationQueue(context, manual = true, stopped = stopped).fill()
            } catch (e: IOException) {
                if (Store.read(context).queue.isEmpty()) {
                    val reason = e.message?.takeIf { message -> message.any { it in '一'..'龥' } }
                    throw IOException(reason ?: "获取壁纸失败，请检查网络后重试", e)
                }
            }
        }
        synchronized(applyLock) {
            if (stopped()) return
            val state = prepare(context)
            if (state.lastAt != initial.lastAt || state.target != initial.target || state.localOnly != initial.localOnly) {
                throw IOException("壁纸或设置已更新，请重新选择")
            }
            val photo = choose(context, state) ?: throw IOException(
                if (state.localOnly) "没有其他可用图片，请再导入或收藏几张" else "没有可用壁纸，请稍后重试"
            )
            if (stopped()) return
            try {
                commit(context, state, photo, automatic = false, stopped = stopped)
            } catch (e: IOException) {
                // A corrupt cached file should not obstruct every subsequent manual change.
                if (!state.localOnly) {
                    val updated = Store.edit(context) { s -> s.copy(queue = s.queue.filterNot { it.id == photo.id }) }
                    enqueueRefill(context, updated)
                }
                throw e
            }
        }
    }

    private fun choose(context: Context, state: State): Photo? {
        if (!state.localOnly) return state.queue.firstOrNull()
        val personal = RotationPolicy.personal(state) { Gallery.file(context, it).isFile }
        val choice = personal.firstOrNull() ?: return null
        if (choice.crop != null) return choice
        if (choice.topic != "local" && topics.none { it.id == choice.topic && it.category == "001" }) {
            return choice.copy(crop = Crop())
        }
        val file = Gallery.file(context, choice)
        val crop = Pictures.suggest(file, Pictures.screen(context), state.target) ?: Crop(fit = true)
        return choice.copy(crop = crop)
    }

    private fun commit(
        context: Context,
        state: State,
        photo: Photo,
        automatic: Boolean,
        stopped: () -> Boolean = { false }
    ) {
        val file = Gallery.file(context, photo)
        if (!file.isFile) throw IOException("图片文件不可用，请重新选择")
        Pictures.apply(context, file, state.target, photo.crop ?: Crop(), stopped)
        val ids = Pictures.ids(context, state.target)
        val now = System.currentTimeMillis()
        val updated = Store.edit(context) { RotationPolicy.record(it, photo, now, ids, automatic) }
        schedule(context, updated)
        enqueueRefill(context, updated)
    }

    /** Only consume a single due slot, even if a device has been off for several days. */
    internal fun runDue(context: Context, stopped: () -> Boolean) = synchronized(applyLock) {
        if (stopped()) return@synchronized
        val state = prepare(context)
        if (state.enabled && state.nextAt <= 0) {
            configure(context)
            return@synchronized
        }
        if (!RotationPolicy.due(state, System.currentTimeMillis())) {
            schedule(context, state)
            return@synchronized
        }
        val photo = choose(context, state)
        val current = Store.read(context)
        if (stopped() || !current.enabled || state.target != current.target ||
            state.localOnly != current.localOnly || state.nextAt != current.nextAt
        ) return@synchronized
        if (RotationPolicy.externalChange(current, Pictures.ids(context, current.target))) {
            val paused = Store.edit(context) {
                it.copy(enabled = false, nextAt = 0L, status = "系统壁纸已更改，自动更换已暂停")
            }
            schedule(context, paused)
            enqueueRefill(context, paused)
            return@synchronized
        }
        val stillAllowed = photo != null && if (current.localOnly) {
            current.personal().any { it.id == photo.id }
        } else current.queue.any { it.id == photo.id } && RotationPolicy.eligible(current, photo)

        if (stillAllowed) {
            try {
                commit(context, current, photo, automatic = true, stopped = stopped)
                return@synchronized
            } catch (_: CancellationException) {
                return@synchronized
            } catch (e: Exception) {
                defer(context, e.message ?: "更换失败，请检查系统壁纸设置", photo)
            }
        } else {
            val message = if (current.localOnly) "没有其他自选图片，保留当前壁纸" else "暂无缓存，保留当前壁纸，稍后重试"
            defer(context, message)
        }
    }

    private fun defer(context: Context, reason: String, unusable: Photo? = null) {
        val now = System.currentTimeMillis()
        val state = Store.edit(context) { s ->
            val next = RotationPolicy.nextAt(s, now)
            val retry = if (s.localOnly) next else minOf(next, now + TimeUnit.MINUTES.toMillis(30))
            s.copy(
                status = reason,
                nextAt = retry,
                queue = s.queue.filterNot { it.id == unusable?.id }
            )
        }
        schedule(context, state)
        enqueueRefill(context, state)
    }
}

class RotationWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result = try {
        Rotation.runDue(applicationContext) { isStopped }
        Result.success()
    } catch (_: Exception) {
        Result.retry()
    }
}

class RotationRefillWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result = try {
        val filled = RotationQueue(applicationContext, manual = false) { isStopped }.fill()
        if (filled) Result.success() else Result.retry()
    } catch (_: Exception) {
        Result.retry()
    } finally {
        Store.clean(applicationContext)
    }
}
