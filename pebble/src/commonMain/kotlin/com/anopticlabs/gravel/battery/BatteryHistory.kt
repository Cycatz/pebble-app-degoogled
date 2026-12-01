package com.anopticlabs.gravel.battery

import co.touchlab.kermit.Logger
import coredevices.database.BatteryReadingDao
import coredevices.database.BatteryReadingEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/** Fork: a level unchanged for this long is recorded again, so a gap means the watch was away. */
internal val BATTERY_REFRESH_MS = 1.hours.inWholeMilliseconds

/** Fork: readings further apart than this are drawn as a gap (the watch was not connected). */
internal val BATTERY_GAP_MS = 2.hours.inWholeMilliseconds

/** Fork: how long readings are kept on the phone. */
internal val BATTERY_RETENTION_MS = 30.days.inWholeMilliseconds

/** Fork: a rise of at least this many points between readings counts as charging, not jitter. */
internal const val BATTERY_CHARGE_RISE = 2

/**
 * Fork: keeps the watch's battery level history on the phone. The watch reports its level over
 * Bluetooth LE when it changes; this stores each new level with the time the phone saw it.
 */
class BatteryHistoryRecorder(
    private val dao: BatteryReadingDao,
    private val clock: Clock,
) {
    private val logger = Logger.withTag("BatteryHistoryRecorder")
    private val mutex = Mutex()
    private val last = mutableMapOf<String, BatteryReadingEntity?>()
    private var lastPrune = 0L

    suspend fun onBatteryLevel(watch: String, level: Int?) {
        if (level == null || level !in 0..100) return
        try {
            mutex.withLock {
                val now = clock.now().toEpochMilliseconds()
                val previous = if (watch in last) last[watch] else dao.latest(watch)
                if (!shouldRecordBattery(previous, level, now)) {
                    last[watch] = previous
                    return
                }
                val reading = BatteryReadingEntity(watch = watch, level = level, timestamp = now)
                dao.insert(reading)
                last[watch] = reading
                if (now - lastPrune >= 1.days.inWholeMilliseconds) {
                    dao.deleteOlderThan(now - BATTERY_RETENTION_MS)
                    lastPrune = now
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Couldn't record a battery level" }
        }
    }
}

internal fun shouldRecordBattery(previous: BatteryReadingEntity?, level: Int, now: Long): Boolean =
    previous == null || previous.level != level || now - previous.timestamp >= BATTERY_REFRESH_MS

/** Fork: what the Battery screen shows, worked out from the stored readings. */
data class BatteryStats(
    val level: Int,
    val charging: Boolean,
    /** Percentage points lost per day over the current discharge, when there is enough of it. */
    val drainPerDay: Double?,
    /** Hours until empty at [drainPerDay]. */
    val hoursLeft: Double?,
    /** When the current discharge started, that is when the last charge ended. */
    val lastCharged: Long?,
)

/**
 * Works out [BatteryStats] from [readings] in time order. The current discharge runs back from
 * the newest reading to the last rise of at least [BATTERY_CHARGE_RISE] points. A drain rate is
 * only given once that discharge spans 3 hours and 2 points, so a fresh charge shows none.
 */
fun batteryStats(readings: List<BatteryReadingEntity>): BatteryStats? {
    val latest = readings.lastOrNull() ?: return null
    val previousDifferent = readings.lastOrNull { it.level != latest.level }
    // Charging: the level rose into the newest reading, and recently (a charge that ended hours
    // ago and has held since is not charging any more).
    val charging = previousDifferent != null &&
        latest.level > previousDifferent.level &&
        isRecentRise(readings)
    var start = readings.lastIndex
    while (start > 0 && readings[start].level - readings[start - 1].level < BATTERY_CHARGE_RISE) {
        start--
    }
    val chargedAt = if (start > 0) readings[start].timestamp else null
    if (charging) {
        return BatteryStats(latest.level, charging = true, drainPerDay = null, hoursLeft = null, lastCharged = chargedAt)
    }
    val first = readings[start]
    val drop = first.level - latest.level
    val span = latest.timestamp - first.timestamp
    val perDay = if (span >= 3.hours.inWholeMilliseconds && drop >= 2) {
        drop.toDouble() / span * 1.days.inWholeMilliseconds
    } else {
        null
    }
    val hoursLeft = perDay?.let { latest.level / it * 24 }
    return BatteryStats(latest.level, charging = false, drainPerDay = perDay, hoursLeft = hoursLeft, lastCharged = chargedAt)
}

/** The level rose into the newest reading, rather than rising long ago and holding since. */
private fun isRecentRise(readings: List<BatteryReadingEntity>): Boolean {
    val latest = readings.last()
    val firstAtLevel = readings.indexOfLast { it.level != latest.level } + 1
    return latest.timestamp - readings[firstAtLevel].timestamp < BATTERY_REFRESH_MS * 2
}
