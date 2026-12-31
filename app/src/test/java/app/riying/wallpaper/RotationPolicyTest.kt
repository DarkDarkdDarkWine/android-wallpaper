package app.riying.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class RotationPolicyTest {
    private val zone = TimeZone.getTimeZone("America/Los_Angeles")
    private fun at(day: Int, hour: Int, minute: Int = 0) = Calendar.getInstance(zone).apply {
        clear()
        set(2026, Calendar.MARCH, day, hour, minute)
    }.timeInMillis

    private val enabled = State(enabled = true, morning = 8)
    private val photo = Photo("one", "nature", hash = "first")
    private val other = Photo("two", "nature", hash = "second")

    @Test fun dailyFollowsLocalMorningAcrossDaylightSaving() {
        assertEquals(at(7, 8), RotationPolicy.nextAt(enabled, at(7, 7, 55), zone))
        assertEquals(at(8, 8), RotationPolicy.nextAt(enabled, at(7, 8), zone))
        assertEquals(at(9, 8), RotationPolicy.nextAt(enabled, at(8, 14), zone))
        assertEquals(0L, RotationPolicy.nextAt(State(), at(7, 8), zone))
    }

    @Test fun manualChangeConsumesImminentSlot() {
        val now = at(9, 7, 45)
        assertEquals(at(10, 8), RotationPolicy.nextAt(enabled.copy(lastAt = now), now, zone))
    }

    @Test fun missedIntervalsOnlyProduceOneChange() {
        for (hours in listOf(6, 12)) {
            val initial = enabled.copy(hours = hours, nextAt = at(7, 8))
            val now = at(10, 13)
            assertTrue(RotationPolicy.due(initial, now))
            val changed = RotationPolicy.record(initial, photo, now, "H12", true)
            assertEquals(now + TimeUnit.HOURS.toMillis(hours.toLong()), changed.nextAt)
            assertEquals(now, changed.lastAt)
            assertFalse(RotationPolicy.due(changed, now + 1))
            assertFalse(RotationPolicy.due(changed.copy(enabled = false), changed.nextAt))
            assertTrue(RotationPolicy.due(changed, changed.nextAt))
        }
    }

    @Test fun systemChangeIsDetectedOnlyAgainstAnEstablishedBaseline() {
        val current = enabled.copy(ids = "H17/L6")
        assertTrue(RotationPolicy.externalChange(current, "H17/L8"))
        assertFalse(RotationPolicy.externalChange(current, "H17/L6"))
        assertFalse(RotationPolicy.externalChange(enabled, "H17/L6"))
    }

    @Test fun queueRejectsBlockedMissingRecentAndUnselectedEvenUnderDifferentIds() {
        val unseen = Photo("next", "nature")
        val state = enabled.copy(
            selected = setOf("nature"),
            history = listOf(photo),
            blocked = listOf(other),
            queue = listOf(
                photo.copy(id = "same-content"),
                other.copy(id = "another-copy"),
                Photo("missing", "nature"),
                Photo("unused", "city"),
                unseen, unseen
            )
        )
        assertEquals(listOf(unseen), RotationPolicy.queue(state) { it.id != "missing" })
        assertTrue(RotationPolicy.queue(state.copy(localOnly = true)) { true }.isEmpty())
        assertEquals(5, RotationPolicy.queue(enabled.copy(queue = (0..8).map {
            Photo("p$it", "nature")
        })) { true }.size)
    }

    @Test fun localAlbumNeverFallsBackToOnlineOrRepeatsCurrentImage() {
        val initial = enabled.copy(localOnly = true, local = listOf(photo), history = listOf(photo))
        assertTrue(RotationPolicy.personal(initial) { true }.isEmpty())
        val third = Photo("three", "local")
        val state = initial.copy(
            favorites = listOf(other, third, photo.copy(id = "copy")),
            history = listOf(photo, third)
        )
        assertEquals(other, RotationPolicy.personal(state) { true }.first())
        assertEquals(listOf(third), RotationPolicy.personal(state.copy(blocked = listOf(other))) { true })
        val updated = RotationPolicy.record(state, other, 10L, "H2", true)
        assertEquals(third, RotationPolicy.personal(updated) { true }.first())
    }

    @Test fun successKeepsThirtyUniqueHistoryEntriesAndSavedCrop() {
        val state = enabled.copy(
            queue = listOf(photo, other),
            history = listOf(photo.copy(id = "duplicate")) + (1..31).map { Photo("$it", "nature") },
            favorites = listOf(photo)
        )
        val cropped = photo.copy(crop = Crop(.25f, .75f))
        val result = RotationPolicy.record(state, cropped, at(9, 14), "L5", false)
        assertEquals(30, result.history.size)
        assertEquals(cropped, result.history.first())
        assertEquals(cropped, result.favorites.single())
        assertEquals(other, result.queue.single())
        assertEquals(1, result.history.count { it.hash == "first" })
    }

    @Test fun selectionHonorsExcludedTopicsAndWeightMode() {
        val only = enabled.copy(selected = setOf("nature", "portrait"))
        assertNull(RotationPolicy.pickTopic(only, only.selected))
        assertEquals("portrait", RotationPolicy.pickTopic(only, setOf("nature"))?.id)
        fun portraitCount(state: State): Int {
            val random = Random(2026)
            return (1..2_000).count {
                RotationPolicy.pickTopic(state, emptySet(), random)?.category == "001"
            }
        }
        assertTrue(portraitCount(enabled) > portraitCount(enabled.copy(balanced = true)))
    }
}
