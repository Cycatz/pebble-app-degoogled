package com.anopticlabs.gravel.battery

import coredevices.database.BatteryReadingEntity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class BatteryHistoryTest {
    private val hour = 1.hours.inWholeMilliseconds

    private fun r(hours: Double, level: Int) =
        BatteryReadingEntity(watch = "W", level = level, timestamp = (hours * hour).toLong())

    @Test
    fun aChangedLevelIsRecorded() {
        assertTrue(shouldRecordBattery(null, 50, 0))
        assertTrue(shouldRecordBattery(r(0.0, 50), 49, 10.minutes.inWholeMilliseconds))
    }

    @Test
    fun anUnchangedLevelIsRecordedAgainOnlyAfterAnHour() {
        assertFalse(shouldRecordBattery(r(0.0, 50), 50, 30.minutes.inWholeMilliseconds))
        assertTrue(shouldRecordBattery(r(0.0, 50), 50, hour))
    }

    @Test
    fun noReadingsGiveNoStats() {
        assertNull(batteryStats(emptyList()))
    }

    @Test
    fun aSteadyDischargeGivesARateAndTimeLeft() {
        // 100 to 88 over 24 hours: 12 points a day, 88 points left is about 176 hours.
        val readings = listOf(r(0.0, 40), r(1.0, 100)) + (1..12).map { r(1.0 + it * 2.0, 100 - it) }
        val stats = assertNotNull(batteryStats(readings))
        assertEquals(88, stats.level)
        assertFalse(stats.charging)
        assertEquals(12.0, assertNotNull(stats.drainPerDay), 0.01)
        assertEquals(176.0, assertNotNull(stats.hoursLeft), 0.1)
        assertEquals(hour, stats.lastCharged)
    }

    @Test
    fun aRisingLevelIsCharging() {
        val readings = listOf(r(0.0, 60), r(5.0, 55), r(5.2, 58), r(5.4, 63))
        val stats = assertNotNull(batteryStats(readings))
        assertTrue(stats.charging)
        assertNull(stats.drainPerDay)
    }

    @Test
    fun aOnePointBlipDoesNotEndTheDischarge() {
        // 90, 85, then a 1-point recovery to 86, then 80: still one discharge from 90.
        val readings = listOf(r(0.0, 90), r(4.0, 85), r(5.0, 86), r(10.0, 80))
        val stats = assertNotNull(batteryStats(readings))
        assertFalse(stats.charging)
        assertNull(stats.lastCharged)
        assertEquals(24.0, assertNotNull(stats.drainPerDay), 0.01)
    }

    @Test
    fun aFreshChargeShowsNoRateYet() {
        // Full for 3 hours: no longer charging, and nothing drained yet.
        val readings = listOf(r(0.0, 20), r(2.0, 100), r(5.0, 100))
        val stats = assertNotNull(batteryStats(readings))
        assertFalse(stats.charging)
        assertNull(stats.drainPerDay)
        assertNull(stats.hoursLeft)
    }
}
