package coredevices.pebble.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.anopticlabs.gravel.battery.BATTERY_GAP_MS
import com.anopticlabs.gravel.battery.BATTERY_RETENTION_MS
import com.anopticlabs.gravel.battery.batteryStats
import coredevices.database.BatteryReadingDao
import coredevices.database.BatteryReadingEntity
import io.rebble.libpebblecommon.connection.CommonConnectedDevice
import io.rebble.libpebblecommon.connection.LibPebble
import kotlinx.coroutines.flow.flowOf
import org.koin.compose.koinInject
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

/** Fork: how far back the Battery chart reaches. */
private enum class BatteryRange(val label: String, val millis: Long) {
    Day("24 hours", 1.days.inWholeMilliseconds),
    Week("7 days", 7.days.inWholeMilliseconds),
    Month("30 days", 30.days.inWholeMilliseconds),
}

/**
 * Fork: the watch's battery history, recorded on this phone. Upstream showed a page from Core
 * Devices' server, built from telemetry this fork does not send; this one is drawn from the
 * levels the watch reports over Bluetooth, kept by [com.anopticlabs.gravel.battery.BatteryHistoryRecorder].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatterySettingsScreen(navBarNav: NavBarNav, topBarParams: TopBarParams) {
    val dao = koinInject<BatteryReadingDao>()
    val libPebble = koinInject<LibPebble>()

    LaunchedEffect(Unit) {
        topBarParams.searchAvailable(null)
        topBarParams.title("Battery")
        topBarParams.actions { }
    }

    val watches by libPebble.watches.collectAsState()
    val connected = watches.filterIsInstance<CommonConnectedDevice>().firstOrNull()
    var lastWatch by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { lastWatch = dao.latestWatch() }
    val watch = connected?.serial ?: lastWatch

    var range by remember { mutableStateOf(BatteryRange.Week) }
    val now = remember(watch) { Clock.System.now().toEpochMilliseconds() }
    val readingsFlow = remember(watch, now) {
        watch?.let { dao.readingsSince(it, now - BATTERY_RETENTION_MS) } ?: flowOf(emptyList())
    }
    val readings by readingsFlow.collectAsState(emptyList())

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val stats = batteryStats(readings)
        if (stats == null) {
            Text("No battery history yet", style = MaterialTheme.typography.titleMedium)
            Text(
                "Gravel records your watch's battery level while the watch is connected. " +
                    "Come back after a few hours to see it here.",
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            val nowMs = Clock.System.now().toEpochMilliseconds()
            val latest = readings.last()

            Text("${stats.level}%", style = MaterialTheme.typography.displayMedium)
            Text(statusLine(stats.charging, stats.level, stats.hoursLeft), style = MaterialTheme.typography.titleMedium)
            if (connected == null) {
                Text(
                    "Watch not connected. Last seen ${ago(nowMs - latest.timestamp)}.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            stats.drainPerDay?.let {
                Text("Drain: about ${formatOne(it)}% per day", style = MaterialTheme.typography.bodyLarge)
            }
            stats.lastCharged?.let {
                Text("Last charged ${ago(nowMs - it)}", style = MaterialTheme.typography.bodyLarge)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BatteryRange.entries.forEach { option ->
                    FilterChip(
                        selected = range == option,
                        onClick = { range = option },
                        label = { Text(option.label) },
                    )
                }
            }
            BatteryChart(
                readings = readings.filter { it.timestamp >= nowMs - range.millis },
                from = nowMs - range.millis,
                to = nowMs,
            )
            Text(
                "Recorded on this phone while your watch is connected. Gaps are times it was away. " +
                    "Nothing is uploaded.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun statusLine(charging: Boolean, level: Int, hoursLeft: Double?): String = when {
    charging -> "Charging"
    level >= 100 -> "Full"
    hoursLeft == null -> "Draining, not enough history for an estimate yet"
    hoursLeft >= 48 -> "About ${(hoursLeft / 24).roundToInt()} days left"
    else -> "About ${hoursLeft.roundToInt()} hours left"
}

private fun formatOne(value: Double): String {
    val tenths = (value * 10).roundToInt()
    return "${tenths / 10}.${tenths % 10}"
}

private fun ago(millis: Long): String {
    val d = millis.milliseconds
    return when {
        d < 1.hours -> "${d.inWholeMinutes.coerceAtLeast(1)} min ago"
        d < 2.days -> "${d.inWholeHours} h ago"
        else -> "${d.inWholeDays} days ago"
    }
}

/** A line of the level over [from]..[to], 0 to 100%, broken where readings are far apart. */
@Composable
private fun BatteryChart(readings: List<BatteryReadingEntity>, from: Long, to: Long) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(200.dp)) {
        val w = size.width
        val h = size.height
        listOf(0f, 0.5f, 1f).forEach { f ->
            drawLine(grid, Offset(0f, h * f), Offset(w, h * f), strokeWidth = 1.dp.toPx())
        }
        if (readings.isEmpty() || to <= from) return@Canvas
        fun x(t: Long) = ((t - from).toFloat() / (to - from)) * w
        fun y(level: Int) = h - level / 100f * h
        val path = Path()
        var previous: BatteryReadingEntity? = null
        readings.forEach { r ->
            val p = previous
            if (p == null || r.timestamp - p.timestamp > BATTERY_GAP_MS) {
                path.moveTo(x(r.timestamp), y(r.level))
            } else {
                // Step: the level held until the next reading changed it.
                path.lineTo(x(r.timestamp), y(p.level))
                path.lineTo(x(r.timestamp), y(r.level))
            }
            previous = r
        }
        drawPath(path, line, style = Stroke(width = 2.dp.toPx()))
    }
}
