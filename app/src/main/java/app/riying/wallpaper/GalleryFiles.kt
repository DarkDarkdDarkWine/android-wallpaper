package app.riying.wallpaper

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Files are immutable once published. Never expose a partial download to a renderer. */
internal class GalleryFiles(private val dir: File) {
    companion object {
        const val MAX_BYTES = 40L * 1024 * 1024
        private val idPattern = Regex("[A-Za-z0-9_-]{1,96}")
        private val locks = Array(64) { Any() }
        private const val SUFFIX = ".img"
        private const val HEX = "0123456789abcdef"
    }

    fun file(id: String): File {
        require(idPattern.matches(id)) { "无效的图片编号" }
        return File(dir, id + SUFFIX)
    }

    private fun lock(id: String) = locks[id.hashCode() and (locks.size - 1)]

    fun obtain(photo: Photo, fetch: () -> Photo): Photo = synchronized(lock(photo.id)) {
        val target = file(photo.id)
        if (target.isFile && target.length() in 1..MAX_BYTES) {
            if (photo.hash.isNotEmpty()) photo
            else photo.copy(hash = target.inputStream().use { digest(it, null) })
        } else {
            fetch()
        }
    }

    /** The caller closes the source. Identify local imports by their content, never by the picker URI. */
    fun store(source: InputStream, length: Long = -1L, inspect: (File, String) -> Photo): Photo {
        if (length > MAX_BYTES) throw IOException("单张图片不能超过 40 MB")
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw IOException("无法创建壁纸目录")
        val pending = File.createTempFile("image-", ".part", dir)
        try {
            val hash = pending.outputStream().buffered().use { digest(source, it) }
            if (pending.length() == 0L || (length >= 0 && length != pending.length())) {
                throw IOException("图片没有完整下载")
            }
            val item = inspect(pending, hash).copy(hash = hash)
            val target = file(item.id)
            synchronized(lock(item.id)) {
                if (target.length() != pending.length() && !pending.renameTo(target)) {
                    throw IOException("无法保存图片，请检查剩余空间")
                }
            }
            return item
        } finally {
            pending.delete()
        }
    }

    private fun digest(source: InputStream, copy: OutputStream?): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        var size = 0L
        while (true) {
            val n = source.read(buffer)
            if (n < 0) break
            size += n
            if (size > MAX_BYTES) throw IOException("单张图片不能超过 40 MB")
            hash.update(buffer, 0, n)
            copy?.write(buffer, 0, n)
        }
        return buildString(64) {
            for (byte in hash.digest()) {
                append(HEX[(byte.toInt() and 0xff) ushr 4])
                append(HEX[byte.toInt() and 15])
            }
        }
    }

    fun prune(keep: Set<String>, graceMs: Long) {
        val now = System.currentTimeMillis()
        dir.listFiles()?.forEach { entry ->
            val name = entry.name
            if (name.endsWith(".part") && now - entry.lastModified() > 3_600_000L) {
                entry.delete()
            } else if (name.endsWith(SUFFIX)) {
                val id = name.removeSuffix(SUFFIX)
                if (id !in keep && now - entry.lastModified() >= graceMs) {
                    synchronized(lock(id)) {
                        if (now - entry.lastModified() >= graceMs) entry.delete()
                    }
                }
            }
        }
    }
}
