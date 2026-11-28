package br.com.toquefisico

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.math.sqrt

class MappingTest {
    @Test fun idleAndOppositeKeysAreNeutral() {
        assertEquals(Point(), movement(false, false, false, false))
        assertEquals(Point(), movement(true, true, true, true))
        assertEquals(Point(0f, -1f), movement(true, true, true, false))
    }

    @Test fun cardinalDirectionsFollowScreenAxes() {
        assertEquals(Point(-1f, 0f), movement(true, false, false, false))
        assertEquals(Point(1f, 0f), movement(false, true, false, false))
        assertEquals(Point(0f, -1f), movement(false, false, true, false))
        assertEquals(Point(0f, 1f), movement(false, false, false, true))
    }

    @Test fun diagonalsHaveTheSameRadiusAsCardinals() {
        for (left in listOf(false, true)) {
            for (up in listOf(false, true)) {
                val point = movement(left, !left, up, !up)
                assertEquals(1f, point.length, .0001f)
                assertEquals((if (left) -1 else 1) / sqrt(2f), point.x, .0001f)
                assertEquals((if (up) -1 else 1) / sqrt(2f), point.y, .0001f)
            }
        }
    }

    @Test fun aimHonorsDeadZoneAndCurve() {
        assertEquals(Point(), aim(Point(.1f, 0f), .2f, 1f))
        assertEquals(.5f, aim(Point(0f, .6f), .2f, 1f).y, .0001f)
        assertEquals(.25f, aim(Point(0f, -.6f), .2f, 2f).length, .0001f)
        assertEquals(1f, aim(Point(10f, 0f), .2f, 3f).length, .0001f)
    }

    @Test fun initialProfileRoundTrips() {
        val initial = Profile().validate()
        assertEquals(initial, profileJson.decodeFromString<Profile>(profileJson.encodeToString(initial)).validate())
    }

    @Test fun duplicateChordIsRejected() {
        val profile = Profile()
        val conflict = profile.copy(
            bindings = profile.bindings + (Action.AIM to profile.bindings.getValue(Action.ATTACK))
        )
        assertThrows(IllegalArgumentException::class.java) { conflict.validate() }
    }

    @Test fun invertedOrTinyCalibrationIsRejected() {
        val profile = Profile(portrait = Viewport(Point(.8f, .5f), Point(.2f, .55f)))
        assertThrows(IllegalArgumentException::class.java) { profile.validate() }
    }
}
