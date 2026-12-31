package app.riying.wallpaper

import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit

/** All network, import and maintenance calls are synchronous and run on the caller's IO dispatcher. */
object Gallery {
    class RateLimited : IOException("图源请求过于频繁，稍后再试")

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(75, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }

    // Leave headroom below Wallhaven's 45 API requests per minute.
    private val queries = ArrayDeque<Long>()
    private var blockedUntil = 0L

    private fun checkQuota() = synchronized(queries) {
        val now = System.nanoTime() / 1_000_000
        while (queries.isNotEmpty() && now - queries.first >= 60_000L) queries.removeFirst()
        if (now < blockedUntil || queries.size >= 40) throw RateLimited()
        queries.addLast(now)
    }

    private fun <T> get(url: HttpUrl, read: (ResponseBody) -> T): T {
        val request = Request.Builder().url(url).header("User-Agent", "Riying/1.0 (Android)").build()
        client.newCall(request).execute().use { response ->
            if (response.code == 429) {
                val seconds = response.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60L
                synchronized(queries) { blockedUntil = System.nanoTime() / 1_000_000 + seconds * 1000 }
                throw RateLimited()
            }
            if (response.code != 200) throw IOException("无法访问壁纸源（${response.code}）")
            return read(response.body ?: throw IOException("图源未返回内容"))
        }
    }

    fun search(topic: Topic, latest: Boolean = false, page: Int = 1): List<Photo> {
        val url = Wallhaven.searchUrl(topic, latest, page)
        checkQuota()
        return get(url) { body ->
            val source = body.source()
            if (source.request(1024 * 1024 + 1L)) throw IOException("图源返回的数据过大")
            Wallhaven.parse(topic, source.readUtf8())
        }
    }

    private fun files(context: Context) = GalleryFiles(File(context.noBackupFilesDir, "riying/gallery"))

    fun file(context: Context, photo: Photo): File = files(context).file(photo.id)

    fun wifi(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val active = manager.activeNetwork ?: return false
        return manager.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    fun download(context: Context, photo: Photo): Photo {
        val files = files(context)
        return files.obtain(photo) {
            when (photo.topic) {
                "local" -> throw IOException("找不到本地图片，请重新导入")
                "builtin" -> {
                    val asset = photo.url.removePrefix("asset:///")
                    require(asset.isNotEmpty() && ".." !in asset) { "内置图片路径无效" }
                    context.assets.open(asset).use { input ->
                        files.store(input) { temp, _ -> inspect(temp, photo) }
                    }
                }
                else -> {
                    if (!Wallhaven.isOriginal(photo.id, photo.url)) throw IOException("无效的原图地址")
                    get(photo.url.toHttpUrl()) { body ->
                        files.store(body.byteStream(), body.contentLength()) { temp, _ ->
                            inspect(temp, photo, online = true)
                        }
                    }
                }
            }
        }
    }

    fun importPhoto(context: Context, uri: Uri): Photo {
        require(uri.scheme == "content") { "请选择相册中的图片" }
        try {
            val source = context.contentResolver.openInputStream(uri) ?: throw IOException("无法读取该图片")
            return source.use { input ->
                files(context).store(input) { temp, hash ->
                    inspect(temp, Photo(id = "local-$hash", topic = "local"))
                }
            }
        } catch (e: SecurityException) {
            throw IOException("无法访问该图片，请重新选择", e)
        }
    }

    private fun inspect(file: File, photo: Photo, online: Boolean = false): Photo {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0 || width.toLong() * height > 128_000_000L) {
            throw IOException("图片损坏或分辨率过高")
        }
        val type = bounds.outMimeType
        val static = type == "image/jpeg" || type == "image/png"
        if (online && (!static || width < 1080 || height < 2400 || width >= height)) {
            throw IOException("该图片不符合竖屏壁纸要求")
        }
        if (!static && type !in setOf("image/webp", "image/heif", "image/heic", "image/avif")) {
            throw IOException("不支持该图片格式，请尝试 JPG 或 PNG")
        }
        // Check a small decode before publishing. The full-resolution renderer samples independently.
        bounds.inJustDecodeBounds = false
        while (maxOf(width, height) / bounds.inSampleSize.coerceAtLeast(1) > 512) {
            bounds.inSampleSize = bounds.inSampleSize.coerceAtLeast(1) * 2
        }
        val preview = BitmapFactory.decodeFile(file.path, bounds) ?: throw IOException("无法解码图片")
        preview.recycle()
        return photo.copy(width = width, height = height)
    }

    /** Protect just-created files until in-flight operations have published their updated keep sets. */
    fun prune(context: Context, keep: Set<String>, graceMs: Long = 600_000L) {
        files(context).prune(keep, graceMs)
    }
}

/** Keep the retrieval policy independent of Android so the exact server response can be tested. */
internal object Wallhaven {
    private val idPattern = Regex("[a-z0-9]{2,12}")
    private val categories = mapOf("001" to "people", "010" to "anime", "100" to "general")

    fun searchUrl(topic: Topic, latest: Boolean, page: Int): HttpUrl {
        require(page > 0 && topic.category in categories) { "无效的壁纸分类或页码" }
        return "https://wallhaven.cc/api/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", topic.query)
            .addQueryParameter("categories", topic.category)
            .addQueryParameter("purity", "100")
            .addQueryParameter("atleast", "1080x2400")
            .addQueryParameter("ratios", "portrait")
            .addQueryParameter("sorting", if (latest) "date_added" else "favorites")
            .addQueryParameter("page", page.toString())
            .build()
    }

    fun isOriginal(id: String, url: String): Boolean {
        if (!idPattern.matches(id)) return false
        val stem = "https://w.wallhaven.cc/full/${id.take(2)}/wallhaven-$id"
        return url == "$stem.jpg" || url == "$stem.png"
    }

    fun parse(topic: Topic, payload: String): List<Photo> {
        val data = try {
            JSONObject(payload).getJSONArray("data")
        } catch (e: JSONException) {
            throw IOException("图源响应异常，请稍后再试", e)
        }
        val seen = mutableSetOf<String>()
        return buildList {
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                if (item.optString("purity") != "sfw" || item.optString("category") != categories[topic.category]) continue
                val width = item.optInt("dimension_x")
                val height = item.optInt("dimension_y")
                if (width < 1080 || height < 2400 || width >= height) continue
                val mime = item.optString("file_type")
                if (mime != "image/jpeg" && mime != "image/png") continue
                val bytes = item.optLong("file_size")
                if (bytes > GalleryFiles.MAX_BYTES) continue
                val id = item.optString("id")
                val path = item.optString("path")
                if (!isOriginal(id, path) || !seen.add(id)) continue
                // The "lg" rendition is center-cropped to landscape and cuts faces off vertical photos.
                val thumb = "https://th.wallhaven.cc/orig/${id.take(2)}/$id.jpg"
                add(Photo(id = id, topic = topic.id, url = path, thumb = thumb,
                    page = "https://wallhaven.cc/w/$id", width = width, height = height, downloadBytes = bytes))
            }
        }
    }
}
