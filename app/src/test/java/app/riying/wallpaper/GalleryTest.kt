package app.riying.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class GalleryTest {
    @get:Rule val temp = TemporaryFolder()
    private val people = Topic("hanfu", "汉服", "women hanfu", "001", 1)
    private val row = """{"id":"o3vgm9","category":"people","purity":"sfw","dimension_x":2688,
        "dimension_y":4032,"file_size":1913103,"file_type":"image/jpeg",
        "path":"https://w.wallhaven.cc/full/o3/wallhaven-o3vgm9.jpg"}"""

    @Test fun alwaysRequestsSafePortraitPhotos() {
        val url = Wallhaven.searchUrl(people, true, 3)
        assertEquals("women hanfu", url.queryParameter("q"))
        assertEquals("001", url.queryParameter("categories"))
        assertEquals("100", url.queryParameter("purity"))
        assertEquals("portrait", url.queryParameter("ratios"))
        assertEquals("1080x2400", url.queryParameter("atleast"))
        assertEquals("date_added", url.queryParameter("sorting"))
        assertEquals("3", url.queryParameter("page"))
        assertEquals("favorites", Wallhaven.searchUrl(people, false, 1).queryParameter("sorting"))
    }

    @Test fun rejectsWrongCategoryPuritySourceFormatOrSize() {
        val invalidRows = listOf(
            row.replace("sfw", "nsfw"), row.replace("people", "anime"),
            row.replace("w.wallhaven.cc", "other.invalid"), row.replace("jpeg", "gif"),
            row.replace("2688", "500"), row.replace("4032", "2300"),
            row.replace("2688", "5000"), row.replace("1913103", "50000000")
        )
        for (invalid in invalidRows) {
            assertTrue(Wallhaven.parse(people, """{"data":[$invalid]}""").isEmpty())
        }
        assertThrows(IOException::class.java) { Wallhaven.parse(people, "<html></html>") }
        val item = Wallhaven.parse(people, """{"data":[$row,$row]}""").single()
        assertEquals("https://th.wallhaven.cc/orig/o3/o3vgm9.jpg", item.thumb)
        assertEquals("https://wallhaven.cc/w/o3vgm9", item.page)
        assertEquals(people.id, item.topic)
        assertEquals(2688, item.width)
        assertEquals(4032, item.height)
    }

    @Test fun manualPickCanAvoidAnOversizedDownloadWithoutLosingResolution() {
        val big = row.replace("o3vgm9","o3abcd").replace("1913103","29000000")
        val small = row.replace("o3vgm9","o3tiny").replace("2688","1080").replace("1913103","400000")
        val items = Wallhaven.parse(people, """{"data":[$big,$small,$row]}""")
        val chosen = items.minBy { RotationPolicy.downloadRank(it, 1208, 2624) }
        assertEquals("o3vgm9", chosen.id)
    }

    @Test fun failedCopiesNeverPublishPartialImages() {
        val files = GalleryFiles(temp.root)
        assertThrows(IOException::class.java) {
            files.store("a".byteInputStream(), length = 2) { _, _ -> error("incomplete") }
        }
        assertThrows(IOException::class.java) {
            files.store("a".byteInputStream(), length = GalleryFiles.MAX_BYTES + 1) { _, _ -> error("oversized") }
        }
        assertThrows(IOException::class.java) {
            files.store("abc".byteInputStream()) { _, _ -> throw IOException("invalid") }
        }
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun samePhotoFetchedOnceAcrossSimultaneousRequests() {
        val files = GalleryFiles(temp.root)
        val item = Photo(id = "o3vgm9", topic = "hanfu")
        val count = AtomicInteger()
        val executor = Executors.newFixedThreadPool(4)
        val start = CountDownLatch(1)
        try {
            val jobs = List(4) {
                executor.submit<Photo> {
                    start.await()
                    files.obtain(item) {
                        count.incrementAndGet()
                        files.store("abc".byteInputStream()) { _, _ -> item }
                    }
                }
            }
            start.countDown()
            val results = jobs.map { it.get(5, TimeUnit.SECONDS) }
            assertEquals(1, count.get())
            assertEquals(1, results.distinct().size)
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", results.first().hash)
            assertEquals("abc", files.file(item.id).readText())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun duplicateLocalImportsAndProtectedCacheCleanup() {
        val files = GalleryFiles(temp.root)
        fun add(data: String) = files.store(data.byteInputStream()) { _, hash ->
            Photo(id = "local-$hash", topic = "local")
        }
        val chosen = add("first")
        assertEquals(chosen, add("first"))
        val other = add("second")
        assertEquals(2, temp.root.listFiles()!!.size)
        files.prune(setOf(chosen.id), graceMs = 600_000L)
        assertTrue(files.file(other.id).isFile)
        files.prune(setOf(chosen.id), graceMs = 0L)
        assertFalse(files.file(other.id).exists())
        assertTrue(files.file(chosen.id).isFile)
        assertThrows(IllegalArgumentException::class.java) { files.file("../other") }
    }
}
