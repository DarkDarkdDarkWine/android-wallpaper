package app.riying.wallpaper

import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.random.Random

internal object RotationPolicy {
    const val CAPACITY = 5

    // Shuffle within each tier so fast downloads don't always mean the same picture.
    fun downloadRank(image: Photo, width: Int, height: Int): Int {
        val upscale = if (image.width >= width && image.height >= height) 0 else 1
        val tier = when (image.downloadBytes) {
            in 1..2_000_000L -> 0
            in 0..5_000_000L -> 1
            else -> 2
        }
        return tier * 2 + upscale
    }

    // Calendar uses local wall time. Adding 24 hours instead would drift on daylight saving dates.
    fun nextAt(state: State, now: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        if (!state.enabled) return 0L
        if (state.hours == 6 || state.hours == 12) {
            return now + TimeUnit.HOURS.toMillis(state.hours.toLong())
        }
        val day = Calendar.getInstance(zone)
        day.timeInMillis = now
        day.set(Calendar.HOUR_OF_DAY, state.morning.coerceIn(0, 23))
        day.set(Calendar.MINUTE, 0)
        day.set(Calendar.SECOND, 0)
        day.set(Calendar.MILLISECOND, 0)
        // A late catch-up or a manual application just before the daily slot consumes that slot.
        val earliest = maxOf(now, state.lastAt.coerceAtMost(now) + TimeUnit.MINUTES.toMillis(30))
        if (day.timeInMillis <= earliest) day.add(Calendar.DAY_OF_MONTH, 1)
        return day.timeInMillis
    }

    fun same(a: Photo, b: Photo) = a.id == b.id || (a.hash.isNotEmpty() && a.hash == b.hash)

    fun due(state: State, now: Long) = state.enabled && state.nextAt in 1..now

    fun externalChange(state: State, ids: String) = state.ids.isNotEmpty() && ids != state.ids

    fun eligible(s: State, photo: Photo) =
        !s.localOnly && photo.topic in s.selected && !s.isBlocked(photo) &&
            s.history.none { same(it, photo) }

    fun queue(s: State, available: (Photo) -> Boolean): List<Photo> = buildList {
        for (photo in s.queue) {
            if (eligible(s, photo) && none { same(it, photo) } && available(photo)) add(photo)
            if (size == CAPACITY) break
        }
    }

    fun personal(s: State, available: (Photo) -> Boolean): List<Photo> {
        val pool = s.personal().filter { photo ->
            s.history.firstOrNull()?.let { same(it, photo) } != true && available(photo)
        }
        // Pick outside the recent 30 first. For a small album reuse the least recent photo.
        return pool.shuffled().sortedBy { photo ->
            val index = s.history.indexOfFirst { same(it, photo) }
            if (index < 0) Int.MIN_VALUE else -index
        }
    }

    fun pickTopic(s: State, excluded: Set<String>, random: Random = Random.Default): Topic? {
        val choices = topics.filter { it.id in s.selected && it.id !in excluded }
        if (choices.isEmpty()) return null
        val previous = s.queue.lastOrNull()?.topic ?: s.history.firstOrNull()?.topic
        val weights = choices.map {
            val base = s.custom[it.id] ?: if (s.balanced) 1 else it.weight.coerceAtLeast(1)
            // Keep the relative popularity of topics, but discourage immediate repeats.
            if (it.id == previous) base else base * 2
        }
        var draw = random.nextInt(weights.sum())
        for (i in choices.indices) {
            draw -= weights[i]
            if (draw < 0) return choices[i]
        }
        return choices.last()
    }

    fun record(state: State, photo: Photo, now: Long, ids: String, automatic: Boolean): State {
        fun update(items: List<Photo>) = items.map {
            if (it.id == photo.id) it.copy(crop = photo.crop) else it
        }
        val updated = state.copy(
            lastAt = now,
            ids = ids,
            queue = state.queue.filterNot { same(it, photo) },
            history = listOf(photo) + state.history.filterNot { same(it, photo) }.take(29),
            local = update(state.local),
            favorites = update(state.favorites),
            status = if (automatic) "已自动更换壁纸" else "已手动更换壁纸"
        )
        return updated.copy(nextAt = nextAt(updated, now))
    }
}
