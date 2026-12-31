package app.riying.wallpaper

import org.junit.Assert.*
import org.junit.Test

class LibraryTest {
    @Test fun settingsAndGalleryRoundTrip() {
        val p = Photo("abcd", "portrait", "url", "thumb", "page", 2000, 3000, "same", Crop(.4f,.63f,true), 1913103L)
        val s = State(true,true,Target.BOTH,6,19,false,setOf("nature","anime"),true,
            history=listOf(p), favorites=bundled, local=listOf(p.copy(id="local-first")),
            blocked=listOf(p.copy(id="no")),queue=listOf(p), nextAt=16_000_000_000L,
            lastAt=100L,ids="H7/L6",status="已更换")
        assertEquals(s, StateJson.decode(StateJson.encode(s)))
        assertTrue(s.isBlocked(p))
        assertEquals(bundled, s.personal())
    }

    @Test fun noAutoChangeBeforeApproval() {
        assertFalse(StateJson.decode("{}").enabled)
        assertTrue(StateJson.decode("{}").wifiOnly)
        assertEquals(Target.HOME, StateJson.decode("{}").target)
    }

    @Test fun presetsAndAutomaticTopics() {
        assertEquals(100,topics.sumOf { it.weight })
        assertEquals(60,topics.filter { it.category=="001" }.sumOf { it.weight })
        assertEquals(topics.size, State().selected.size)
        assertEquals(setOf("001","010","100"),topics.map { it.category }.toSet())
        assertTrue(topics.all { it.weight>0 && it.query.isNotBlank() })
    }

    @Test fun doNotLoseFilesDuringCleanup() {
        val s = State(local=listOf(Photo("loc1","local")), queue=listOf(Photo("q","nature")),
            favorites=listOf(Photo("fav1","city")), history=listOf(Photo("prev","asian")),
            blocked=listOf(Photo("no","sky")))
        assertEquals(setOf("loc1","q","fav1","prev","dawn","lake"),s.keptIds())
    }
}
