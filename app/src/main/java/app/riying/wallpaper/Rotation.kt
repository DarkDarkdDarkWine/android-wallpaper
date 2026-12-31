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

    // Before the first confirmation, changing the recommendation must never write a wallpaper.
    fun next(context: Context, recommendation: Photo? = null, stopped: () -> Boolean = { false }): Photo {
        val initial = prepare(context)
        val previewOnly = initial.history.isEmpty()
        if (recommendation != null && !previewOnly) throw IOException("壁纸已更新，请重新选择")
        val exclude = if (previewOnly) recommendation ?: cover else null
        if (exclude != null && initial.queue.any { RotationPolicy.same(it, exclude) }) {
            Store.edit(context) { s -> s.copy(queue = s.queue.filterNot { RotationPolicy.same(it, exclude) }) }
        }
        var failure: IOException? = null
        if (!initial.localOnly && Store.read(context).queue.isEmpty()) {
            try {
                RotationQueue(context, manual = true, exclude = exclude, stopped = stopped).fill()
            } catch (e: IOException) {
                failure = e
            }
        }
        return synchronized(applyLock) {
            if (stopped()) throw CancellationException()
            val state = prepare(context)
            if (state.lastAt != initial.lastAt || state.target != initial.target ||
                state.selected != initial.selected || state.localOnly != initial.localOnly) {
                throw IOException("壁纸或设置已更新，请重新选择")
            }
            val photo = choose(context, state, exclude) ?: run {
                if (state.localOnly) throw IOException("没有其他可用图片，请再导入或收藏几张")
                val current = exclude ?: state.history.firstOrNull()
                offlineChoice(context, state, current) ?: throw IOException(
                    failure?.message?.takeIf { it.any { c -> c in '一'..'龥' } }
                        ?: "暂时无法下载新壁纸，请检查网络后重试", failure)
            }
            if (stopped()) throw CancellationException()
            if (previewOnly) return@synchronized photo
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
            photo
        }
    }

    private fun offlineChoice(context: Context, state: State, current: Photo?): Photo? {
        // Never insert personal photos or a subject the user didn't choose into online rotation.
        val subjects = mapOf("dawn" to "portrait", "lake" to "nature")
        return bundled.asSequence()
            .filter { subjects[it.id] in state.selected && it.id != current?.id && !state.isBlocked(it) }
            .map { Gallery.download(context, it) }
            .firstOrNull { !state.isBlocked(it) && (current == null || !RotationPolicy.same(it, current)) }
    }

    private fun choose(context: Context, state: State, exclude: Photo? = null): Photo? {
        fun different(photo: Photo) = exclude == null || !RotationPolicy.same(exclude, photo)
        if (!state.localOnly) return state.queue.firstOrNull(::different)
        val personal = RotationPolicy.personal(state) { Gallery.file(context, it).isFile }
        val choice = personal.firstOrNull(::different) ?: return null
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
