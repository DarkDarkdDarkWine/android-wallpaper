package app.riying.wallpaper

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class Crop(val x: Float = .5f, val y: Float = .5f, val fit: Boolean = false)
enum class Target(val label: String) { HOME("桌面"), LOCK("锁屏"), BOTH("两者") }

data class Photo(
    val id: String, val topic: String, val url: String = "", val thumb: String = "",
    val page: String = "", val width: Int = 0, val height: Int = 0,
    val hash: String = "", val crop: Crop? = null, val downloadBytes: Long = 0
) {
    val title: String get() = when(topic) {
        "local" -> "本地照片"
        "builtin" -> if (id=="lake") "月下轻舟" else "海风与日落"
        else -> topics.find { it.id == topic }?.label ?: "壁纸"
    }
    val author: String get() = when(topic) {
        "local" -> "我的相册"
        "builtin" -> "内置壁纸 · AI 生成"
        else -> "Wallhaven"
    }
}

val cover = Photo("dawn", "builtin", "asset:///dawn.png")
val bundled = listOf(cover, Photo("lake", "builtin", "asset:///lake.png"))
data class Topic(val id: String, val label: String, val query: String, val category: String, val weight: Int)

val topics = listOf(
    Topic("portrait","女性人像","women portrait","001",13),
    Topic("asian","亚洲人像","women Asian","001",10),
    Topic("outdoor","户外写真","women outdoors","001",8),
    Topic("hanfu","汉服古风","women hanfu","001",5),
    Topic("street","街头人像","women street","001",5),
    Topic("fashion","时尚大片","women fashion","001",6),
    Topic("floral","花间人像","women flowers","001",4),
    Topic("mono","黑白肖像","women monochrome","001",4),
    Topic("neon","霓虹光影","women neon","001",3),
    Topic("night","夜景人像","women night","001",2),
    Topic("nature","山川自然","nature","100",9),
    Topic("city","城市建筑","city","100",5),
    Topic("space","宇宙星空","space","100",3),
    Topic("anime","动漫","anime","010",7),
    Topic("fantasy","幻想艺术","fantasy art","100",3),
    Topic("cars","汽车","cars","100",4),
    Topic("flowers","花卉","flowers","100",2),
    Topic("animals","动物","animals","100",1),
    Topic("games","游戏","video games","100",2),
    Topic("minimal","极简","minimalism","100",2),
    Topic("dark","暗色","dark","100",1),
    Topic("abstract","抽象","abstract","100",1)
)

data class State(
    val enabled: Boolean = false,
    val localOnly: Boolean = false,
    val target: Target = Target.HOME,
    val hours: Int = 24,
    val morning: Int = 8,
    val wifiOnly: Boolean = true,
    val selected: Set<String> = topics.map { it.id }.toSet(),
    val balanced: Boolean = false,
    val history: List<Photo> = emptyList(),
    val favorites: List<Photo> = emptyList(),
    val local: List<Photo> = emptyList(),
    val blocked: List<Photo> = emptyList(),
    val queue: List<Photo> = emptyList(),
    val nextAt: Long = 0,
    val lastAt: Long = 0,
    val ids: String = "",
    val status: String = "",
    val custom: Map<String, Int> = emptyMap()
) {
    fun keptIds(): Set<String> = (history + local + favorites + queue + bundled).map { it.id }.toSet()
    fun isBlocked(p: Photo) = blocked.any { RotationPolicy.same(it, p) }
    fun isFavorite(p: Photo) = favorites.any { RotationPolicy.same(it, p) }
    fun personal() = (local + favorites).distinctBy { it.hash.ifEmpty { it.id } }.filterNot(::isBlocked)
    val ready: Int get() = if (localOnly) personal().size else queue.size
}

internal object StateJson {
    private fun Photo.encode() = JSONObject().apply {
        put("id", id); put("topic", topic); put("url", url); put("thumb", thumb); put("page", page)
        put("width", width); put("height", height); put("hash", hash)
        if (downloadBytes > 0) put("bytes", downloadBytes)
        crop?.let { put("x", it.x.toDouble()); put("y", it.y.toDouble()); put("fit", it.fit) }
    }

    fun encode(s: State) = JSONObject().apply {
        put("enabled", s.enabled); put("localOnly", s.localOnly); put("target", s.target.name)
        put("hours", s.hours); put("morning", s.morning); put("wifiOnly", s.wifiOnly)
        put("selected", JSONArray(s.selected)); put("balanced", s.balanced)
        put("custom", JSONObject(s.custom))
        put("history", JSONArray(s.history.map { it.encode() }))
        put("favorites", JSONArray(s.favorites.map { it.encode() }))
        put("local", JSONArray(s.local.map { it.encode() }))
        put("blocked", JSONArray(s.blocked.map { it.encode() }))
        put("queue", JSONArray(s.queue.map { it.encode() }))
        put("nextAt", s.nextAt); put("lastAt", s.lastAt); put("ids", s.ids); put("status", s.status)
    }.toString()

    fun decode(raw: String): State = with(JSONObject(raw)) {
        fun photos(key: String): List<Photo> {
            val arr = optJSONArray(key) ?: return emptyList()
            return List(arr.length()) { i ->
                with(arr.getJSONObject(i)) {
                    Photo(getString("id"), getString("topic"), optString("url"), optString("thumb"),
                        optString("page"), optInt("width"), optInt("height"), optString("hash"),
                        if (has("x")) Crop(getDouble("x").toFloat(), getDouble("y").toFloat(), optBoolean("fit")) else null,
                        optLong("bytes"))
                }
            }
        }
        val selected = optJSONArray("selected")?.let { a ->
            List(a.length()) { a.getString(it) }.toSet()
        } ?: State().selected
        State(optBoolean("enabled"), optBoolean("localOnly"), Target.valueOf(optString("target", "HOME")),
            optInt("hours",24), optInt("morning",8), optBoolean("wifiOnly",true), selected,
            optBoolean("balanced"), photos("history"), photos("favorites"), photos("local"),
            photos("blocked"), photos("queue"), optLong("nextAt"), optLong("lastAt"), optString("ids"), optString("status"),
            optJSONObject("custom")?.let { data ->
                data.keys().asSequence().associateWith { data.getInt(it).coerceIn(1,20) }
            }.orEmpty())
    }
}

/** The UI and WorkManager use the same in-process state. Commit before publishing changes. */
object Store {
    private var current: MutableStateFlow<State>? = null
    private fun prefs(c: Context) = c.getSharedPreferences("library", Context.MODE_PRIVATE)

    @Synchronized fun flow(context: Context): StateFlow<State> {
        current?.let { return it }
        val saved = prefs(context).getString("state", null)
        val initial = if (saved == null) State() else StateJson.decode(saved)
        return MutableStateFlow(initial).also { current = it }
    }
    fun read(context: Context) = flow(context).value

    @Synchronized fun edit(context: Context, change: (State) -> State): State {
        val before = read(context)
        val updated = change(before)
        if (before != updated) {
            check(prefs(context).edit().putString("state", StateJson.encode(updated)).commit()) {
                "无法保存设置，请检查存储空间"
            }
            current!!.value = updated
        }
        return updated
    }

    fun clean(context: Context) {
        Gallery.prune(context, read(context).keptIds())
    }
}
