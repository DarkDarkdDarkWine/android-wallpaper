package app.riying.wallpaper

import android.app.Application
import android.net.Uri
import android.util.Size
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import java.io.IOException

data class Preview(val photo: Photo, val size: Size, val crop: Crop, val enable: Boolean)

internal fun Throwable.userMessage(): String =
    message?.takeIf { it.any { c -> c in '一'..'龥' } } ?: "暂时无法加载，请检查网络后重试"

class WallpaperModel(app: Application) : AndroidViewModel(app) {
    private val context: Application get() = getApplication()
    val library = Store.flow(app)
    val screen = Pictures.screen(app)
    private val messages = Channel<String>(Channel.BUFFERED)
    val notices = messages.receiveAsFlow()
    fun toast(message: String) { messages.trySend(message) }

    var page by mutableIntStateOf(0)
    var collection by mutableIntStateOf(if (library.value.localOnly) 1 else 0)
    var topic by mutableStateOf(topics.first())
    var latest by mutableStateOf(false)
    var online by mutableStateOf(emptyList<Photo>())
    var searchMessage by mutableStateOf("")
    var loading by mutableStateOf(false)
    var more by mutableStateOf(false)
    private var number = 0
    private var searchJob: Job? = null

    var preview by mutableStateOf<Preview?>(null)
    var recommendation by mutableStateOf(cover)
        private set
    var busy by mutableStateOf<String?>(null)
    var canCancel by mutableStateOf(false)
    private var pending: Job? = null

    init { viewModelScope.launch(Dispatchers.IO) { Store.clean(app) } }

    fun search(reset: Boolean = true) {
        searchJob?.cancel()
        if (library.value.localOnly) { loading = false; return }
        if (reset) { online = emptyList(); number = 0 }
        val requested = number + 1
        val subject = topic
        val sort = latest
        loading = true
        more = false
        searchMessage = ""
        searchJob = viewModelScope.launch {
            try {
                val batch = withContext(Dispatchers.IO) { Gallery.search(subject, sort, requested) }
                number = requested
                online = (online + batch).distinctBy { it.id }
                more = batch.isNotEmpty()
                if (online.isEmpty()) searchMessage = "这个主题暂时没有合适的竖图"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                searchMessage = e.userMessage()
            } finally {
                if (isActive) loading = false
            }
        }
    }

    private fun runTask(message: String, cancellable: Boolean = false, action: suspend () -> Unit) {
        if (busy != null) return
        busy = message
        canCancel = cancellable
        pending = viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.userMessage())
            } finally {
                if (isActive) { busy = null; canCancel = false }
            }
        }
    }

    fun cancel() {
        if (!canCancel) return
        pending?.cancel()
        busy = null
        canCancel = false
    }

    fun configure(change: (State) -> State) {
        runTask("保存设置") {
            val updated = withContext(Dispatchers.IO) { Rotation.locked {
                val new = Store.edit(context) { old ->
                    val s = change(old)
                    val reset = old.target != s.target || old.localOnly != s.localOnly ||
                        old.selected != s.selected || old.balanced != s.balanced || old.custom != s.custom
                    s.copy(queue = if (reset) emptyList() else s.queue,
                        enabled = s.enabled && (!s.localOnly || s.personal().size >= 2))
                }
                Rotation.configure(context)
                new
            } }
            if (updated.localOnly) {
                searchJob?.cancel()
                online = emptyList()
                collection = 1
            }
        }
    }

    private fun obtain(photo: Photo): Photo {
        val state = library.value
        if (photo.page.isNotEmpty() && !Gallery.file(context, photo).isFile) {
            if (state.localOnly) throw IOException("仅自选模式下不能下载新图")
            if (state.wifiOnly && !Gallery.wifi(context)) throw IOException("请连接 Wi-Fi，或在自动更换中允许移动网络下载")
        }
        return Gallery.download(context, photo)
    }

    fun toggleFavorite(p: Photo) {
        runTask(if (library.value.isFavorite(p)) "移出收藏" else "正在收藏原图") {
            val s = withContext(Dispatchers.IO) {
                val image = if (library.value.isFavorite(p)) p else obtain(p)
                val updated = Store.edit(context) {
                    val list = if (it.isFavorite(image)) it.favorites.filterNot { item -> RotationPolicy.same(item,image) }
                        else listOf(image) + it.favorites
                    it.copy(favorites = list)
                }
                pauseIfInsufficient(updated)
                updated
            }
            toast(if (s.isFavorite(p)) "已收藏，可离线使用" else "已移出收藏")
        }
    }

    private fun pauseIfInsufficient(s: State) {
        if (s.enabled && s.localOnly && s.personal().size < 2) {
            Store.edit(context) { it.copy(enabled = false, status = "自选图片不足两张，已暂停") }
            Rotation.configure(context)
        }
    }

    fun block(photo: Photo) {
        runTask("正在更新") {
            withContext(Dispatchers.IO) {
                val state = Store.edit(context) { s ->
                    if (s.isBlocked(photo)) s.copy(blocked = s.blocked.filterNot { RotationPolicy.same(it,photo) })
                    else s.copy(blocked = listOf(photo) + s.blocked,
                        queue = s.queue.filterNot { RotationPolicy.same(it,photo) })
                }
                pauseIfInsufficient(state)
                Rotation.refill(context)
            }
            preview = null
            toast(if (library.value.isBlocked(photo)) "不再自动显示这张图" else "已取消屏蔽")
        }
    }

    fun removeLocal(photo: Photo) {
        runTask("移出自选") {
            withContext(Dispatchers.IO) {
                val updated = Store.edit(context) { s ->
                    s.copy(local = s.local.filterNot { it.id == photo.id },
                        favorites = s.favorites.filterNot { RotationPolicy.same(it,photo) })
                }
                pauseIfInsufficient(updated)
                if (photo.id !in updated.keptIds()) Gallery.file(context,photo).delete()
            }
            preview = null
            toast("已移出自选，系统相册中的原图不受影响")
        }
    }

    fun importImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        runTask("正在导入照片") {
            var added = 0
            var failed = 0
            withContext(Dispatchers.IO) {
                for (uri in uris) {
                    val p = try { Gallery.importPhoto(context,uri) } catch (_: Exception) { failed++; continue }
                    Store.edit(context) { s ->
                        if (s.local.any { it.id == p.id }) s
                        else { added++; s.copy(local = listOf(p) + s.local) }
                    }
                }
            }
            collection = 1
            page = 1
            toast("新导入 " + added + " 张" + if (failed == 0) "，已跳过重复项" else "，有 " + failed + " 张不可读取或超过 40 MB")
        }
    }

    private fun candidate(stopped: () -> Boolean): Photo {
        val current = library.value
        if (current.localOnly) {
            return RotationPolicy.personal(current) { Gallery.file(context,it).isFile }.firstOrNull()
                ?: throw IOException("请先在选图中导入照片或收藏壁纸")
        }
        if (current.queue.isEmpty()) RotationQueue(context, manual = true, stopped = stopped).fill()
        return library.value.queue.firstOrNull() ?: throw IOException("暂时没有可用图片")
    }

    fun open(p: Photo? = null, enable: Boolean = false) {
        if (enable && library.value.localOnly && library.value.personal().size < 2) {
            toast("自动更换至少需要两张自选图片")
            collection = 1; page = 1
            return
        }
        runTask(if (p == null) "挑选下一张壁纸" else "准备高清预览", true) {
            preview = withContext(Dispatchers.IO) {
                val photo = obtain(p ?: candidate { !isActive })
                val file = Gallery.file(context, photo)
                val size = Pictures.dimensions(file)
                val people = topics.any { it.id == photo.topic && it.category == "001" }
                val crop = photo.crop ?: when {
                    people || photo.topic == "local" -> Pictures.suggest(file, screen, library.value.target) ?: Crop(fit = true)
                    else -> Crop()
                }
                Preview(photo.copy(width=size.width, height=size.height), size, crop, enable)
            }
        }
    }

    fun apply(photo: Photo, target: Target, enable: Boolean) {
        runTask("正在设置壁纸") {
            withContext(Dispatchers.IO) { Rotation.locked {
                val old = library.value
                if (old.target != target) Store.edit(context) { it.copy(target = target, queue = emptyList()) }
                try { Rotation.apply(context, photo) }
                catch (e: Exception) {
                    if (old.target != target) Store.edit(context) { it.copy(target = old.target, queue = old.queue) }
                    throw e
                }
                if (enable) {
                    Store.edit(context) { it.copy(enabled = true) }
                    Rotation.configure(context)
                }
            } }
            preview = null
            page = 0
            toast(if (enable) "已设置，自动更换已开启" else "壁纸已应用到" + target.label)
        }
    }

    fun next() {
        val state = library.value
        val first = state.history.isEmpty()
        runTask(if (first) "挑选下一张壁纸" else "正在更换壁纸", true) {
            val photo = withContext(Dispatchers.IO) {
                Rotation.next(context, if (first) recommendation else null) { !isActive }
            }
            if (first) recommendation = photo
            if (photo.topic == "builtin" && !state.localOnly) {
                toast(if (state.wifiOnly && !Gallery.wifi(context)) "未连接 Wi-Fi，已换用内置壁纸" else "在线图片暂不可用，已换用内置壁纸")
            } else if (!first) {
                toast("已换一张")
            }
        }
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun clearCache() {
        runTask("清理缓存") {
            withContext(Dispatchers.IO) {
                val s = Store.edit(context) { it.copy(queue = emptyList()) }
                Gallery.prune(context, s.keptIds(), 0L)
                context.imageLoader.diskCache?.clear()
                context.imageLoader.memoryCache?.clear()
                Rotation.refill(context)
            }
            toast("缓存已清理，收藏、本地和历史已保留")
        }
    }
}
