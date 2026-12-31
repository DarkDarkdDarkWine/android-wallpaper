package app.riying.wallpaper

import android.content.Context
import java.io.IOException
import kotlin.random.Random

/** Bound each run, including cases where every candidate lacks a usable face crop. */
internal class RotationQueue(
    private val context: Context,
    private val manual: Boolean,
    private val stopped: () -> Boolean = { false }
) {
    private val goal = if (manual) 1 else RotationPolicy.CAPACITY
    private val size = Pictures.screen(context)
    private val skipped = mutableSetOf<String>()
    private val tried = mutableSetOf<String>()
    private var lastFailure: IOException? = null

    private fun permitted(s: State): Boolean {
        if (stopped() || s.localOnly || (!manual && !s.enabled)) return false
        if (s.wifiOnly && !Gallery.wifi(context)) throw IOException("请连接 Wi-Fi 后再下载壁纸")
        return true
    }

    private fun unique(s: State, photo: Photo) = RotationPolicy.eligible(s, photo) &&
        s.queue.none { RotationPolicy.same(it, photo) }

    fun fill(): Boolean {
        var latest = Random.nextBoolean()
        val maxAttempts = if (manual) 3 else 12
        for (attempt in 0 until maxAttempts) {
            val state = Store.read(context)
            if (state.queue.size >= goal || !permitted(state)) return true
            val topic = RotationPolicy.pickTopic(state, skipped) ?: break
            // Go beyond the first page so that a single topic can outlast its top 24 results.
            val page = if (attempt == 0) 1 else Random.nextInt(1, 4)
            val results = Gallery.search(topic, latest, page)
            latest = !latest
            val candidate = results.asSequence()
                .filter { it.id !in tried && unique(state, it) }
                .shuffled()
                .minByOrNull {
                    // Prefer files that fill the display without enlargement.
                    if (it.width >= size.width && it.height >= size.height) 0 else 1
                }
            if (candidate == null) {
                if (state.selected.size > 1) skipped += topic.id
                continue
            }
            tried += candidate.id
            val beforeDownload = Store.read(context)
            if (!permitted(beforeDownload)) return true
            if (!unique(beforeDownload, candidate) || beforeDownload.queue.size >= goal) continue
            val image = try {
                Gallery.download(context, candidate)
            } catch (e: Gallery.RateLimited) {
                throw e
            } catch (e: IOException) {
                lastFailure = e
                continue
            }
            if (stopped()) return true
            val crop = if (topic.category == "001") {
                Pictures.suggest(Gallery.file(context, image), size, state.target) ?: continue
            } else Crop()
            // The user may have paused, changed the screen, blocked the photo or switched
            // to local-only while the network request or face detection was in flight.
            val after = Store.edit(context) { current ->
                if (stopped() || (!manual && !current.enabled) || current.target != state.target ||
                    current.queue.size >= goal || !unique(current, image)
                ) current
                else current.copy(queue = current.queue + image.copy(crop = crop))
            }
            if (after.queue.size >= goal) return true
        }
        if (manual) {
            if (lastFailure != null) throw IOException("下载失败，请检查网络后重试", lastFailure)
            throw IOException("没有找到合适的新图，请稍后重试或多选几个主题")
        }
        return false
    }
}
