package app.portero.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.CreditCardOff
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneMissed
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.portero.R
import app.portero.data.ActivityFeed
import app.portero.data.ActivityItem
import app.portero.data.ActivityKind
import app.portero.data.ActivityLog
import app.portero.data.Capabilities
import app.portero.data.PorteroApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private class StationLog(val items: List<ActivityItem>, val failed: List<String>)

/**
 * Activity of every door together, by day, newest first: the station's access
 * log (openings and cards) mixed with what this phone saw (rings and motion).
 */
@Composable
fun ActivityScreen(api: PorteroApi, doors: List<Door>, filter: String?, onFilter: (String?) -> Unit) {
    var reload by remember { mutableIntStateOf(0) }
    val local by ActivityLog.state.collectAsStateWithLifecycle()
    val caps by Capabilities.state.collectAsStateWithLifecycle()
    val station by produceState<StationLog?>(null, doors.map { it.key }, reload, caps) {
        value = null
        value = withContext(Dispatchers.IO) {
            val failed = mutableListOf<String>()
            val items = doors.filter { Capabilities.of(it.server).hasHistory }.flatMap { door ->
                runCatching { api.history(door.server, limit = 50, major = 5).events }
                    .onFailure { failed += door.title }
                    .getOrDefault(emptyList())
                    .let { ActivityFeed.fromAccess(door.key, it) }
            }
            StationLog(items, failed)
        }
    }
    val byKey = remember(doors) { doors.associateBy { it.key } }
    val days = remember(station, local, filter, byKey) {
        val all = (station?.items.orEmpty() + ActivityFeed.fromLocal(local))
            .filter { it.door in byKey && (filter == null || it.door == filter) }
        ActivityFeed.byDay(all)
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, top = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.nav_activity),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { reload += 1 }) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_refresh), tint = MaterialTheme.colorScheme.onBackground)
            }
        }
        if (doors.size > 1) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = filter == null, onClick = { onFilter(null) }, label = { Text(stringResource(R.string.activity_all)) })
                doors.forEach { door ->
                    FilterChip(
                        selected = door.key == filter,
                        onClick = { onFilter(if (filter == door.key) null else door.key) },
                        label = { Text(door.title) },
                        leadingIcon = { BadgePlate(door.badge, Modifier.size(22.dp)) },
                    )
                }
            }
        }
        station?.failed?.takeIf { it.isNotEmpty() }?.let { failed ->
            Text(
                stringResource(R.string.activity_error, failed.joinToString(", ")),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        when {
            station == null && days.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            days.isEmpty() -> Text(
                stringResource(R.string.activity_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                days.forEach { (day, items) ->
                    item(key = "day-$day") { DayHeader(day) }
                    items(items, key = { "${it.door}-${it.at}-${it.kind}" }) { entry ->
                        ActivityRow(entry, byKey[entry.door], showDoor = doors.size > 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun DayHeader(day: LocalDate) {
    val today = LocalDate.now()
    val text = when (day) {
        today -> stringResource(R.string.activity_today)
        today.minusDays(1) -> stringResource(R.string.activity_yesterday)
        // The app speaks Spanish only, so the date does too, whatever the phone says.
        else -> day.format(if (day.year == today.year) dayFormat else dayYearFormat)
            .replaceFirstChar { it.uppercase() }
    }
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp, start = 4.dp),
    )
}

private fun ActivityKind.icon(): ImageVector = when (this) {
    ActivityKind.MISSED_CALL -> Icons.Filled.PhoneMissed
    ActivityKind.CALL -> Icons.Filled.Call
    ActivityKind.OPENED -> Icons.Filled.LockOpen
    ActivityKind.CARD -> Icons.Filled.CreditCard
    ActivityKind.CARD_REJECTED -> Icons.Filled.CreditCardOff
    ActivityKind.MOTION -> Icons.AutoMirrored.Filled.DirectionsWalk
    ActivityKind.PERSON -> Icons.Filled.Person
}

@Composable
private fun ActivityKind.title(owner: String): String = when (this) {
    ActivityKind.MISSED_CALL -> stringResource(R.string.activity_missed)
    ActivityKind.CALL -> stringResource(R.string.activity_call)
    ActivityKind.OPENED -> stringResource(R.string.activity_opened)
    ActivityKind.CARD -> if (owner.isBlank()) stringResource(R.string.activity_card) else stringResource(R.string.activity_card_of, owner)
    ActivityKind.CARD_REJECTED -> if (owner.isBlank()) stringResource(R.string.activity_card_rejected) else stringResource(R.string.activity_card_rejected_of, owner)
    ActivityKind.MOTION -> stringResource(R.string.activity_motion)
    ActivityKind.PERSON -> stringResource(R.string.activity_person)
}

private val clock = DateTimeFormatter.ofPattern("HH:mm")
private val spanish = Locale.forLanguageTag("es-ES")
private val dayFormat = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", spanish)
private val dayYearFormat = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM 'de' yyyy", spanish)

@Composable
internal fun ActivityRow(entry: ActivityItem, door: Door?, showDoor: Boolean) {
    val alert = entry.kind == ActivityKind.MISSED_CALL || entry.kind == ActivityKind.CARD_REJECTED
    val tint = if (alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(tint.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(entry.kind.icon(), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.kind.title(entry.text), color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Medium)
            if (showDoor && door != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(Color(door.badge.argb), CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(door.title, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Text(
            Instant.ofEpochMilli(entry.at).atZone(ZoneId.systemDefault()).format(clock),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
