package app.resona

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.resona.core.data.ArtistPlayStat
import app.resona.core.data.HistoryPulse
import app.resona.core.data.ListeningTotals
import app.resona.core.data.TrackPlayStat
import java.util.Calendar
import kotlinx.coroutines.flow.Flow
import androidx.compose.runtime.collectAsState

/** Spotify-style listening ranges. */
private enum class StatRange(val label: String, val days: Int) {
    Weeks4("Last 4 weeks", 28),
    Months6("Last 6 months", 182),
    AllTime("All time", 0),
}

private data class StatsData(
    val totals: ListeningTotals,
    val topTracks: List<TrackPlayStat>,
    val topArtists: List<ArtistPlayStat>,
    val byHour: List<Int>,
    val byWeekday: List<Int>,
)

/**
 * Local listening analytics computed entirely from `history_events` — nothing is sent anywhere.
 * Shows minutes listened, songs and artists heard, the top tracks and artists for the range, and
 * when in the day / week the listening happens.
 */
@Composable
fun ListeningStatsScreen(
    totalsFlow: (Long) -> Flow<ListeningTotals>,
    topTracksFlow: (Long) -> Flow<List<TrackPlayStat>>,
    topArtistsFlow: (Long) -> Flow<List<ArtistPlayStat>>,
    pulseFlow: (Long) -> Flow<List<HistoryPulse>>,
    artworkUrl: (String?) -> String?,
    onPlayRecording: (String) -> Unit,
    onClose: () -> Unit,
) {
    var range by remember { mutableStateOf(StatRange.Weeks4) }
    val since = remember(range) {
        if (range.days == 0) 0L else System.currentTimeMillis() - range.days * 86_400_000L
    }
    val totals by totalsFlow(since).collectAsState(initial = ListeningTotals())
    val topTracks by topTracksFlow(since).collectAsState(initial = emptyList())
    val topArtists by topArtistsFlow(since).collectAsState(initial = emptyList())
    val pulse by pulseFlow(since).collectAsState(initial = emptyList())

    val byHour = remember(pulse) { bucketBy(pulse) { it.get(Calendar.HOUR_OF_DAY) } }
    val byWeekday = remember(pulse) { bucketBy(pulse, buckets = 7) { (it.get(Calendar.DAY_OF_WEEK) + 5) % 7 } }

    Surface(Modifier.fillMaxSize().statusBarsPadding(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Text(
                        "Listening stats",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatRange.entries.forEach { r ->
                        RangeChip(r.label, selected = r == range) { range = r }
                    }
                }
            }

            if (totals.plays == 0) {
                item {
                    Text(
                        "No plays recorded in this range yet. Listening history has to be on for stats to build up.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
                return@LazyColumn
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    BigStat(minutesLabel(totals.totalMs), "minutes", Modifier.weight(1f))
                    BigStat(totals.plays.toString(), "plays", Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    BigStat(totals.tracks.toString(), "different songs", Modifier.weight(1f))
                    BigStat(totals.artists.toString(), "artists", Modifier.weight(1f))
                }
            }

            if (topArtists.isNotEmpty()) {
                item { SectionTitle("Top artists") }
                itemsIndexed(topArtists, key = { _, a -> a.artistId ?: a.artistName.orEmpty() }) { i, a ->
                    val name = a.artistName ?: "Unknown artist"
                    val resolver = LocalArtistImages.current
                    val photo by produceState<String?>(null, name, resolver) {
                        if (resolver == null || !resolver.enabled()) return@produceState
                        value = resolver.cached(name) ?: runCatching { resolver.resolve(name) }.getOrNull()
                    }
                    RankRow(
                        rank = i + 1,
                        title = name,
                        subtitle = "${a.playCount} plays · ${a.trackCount} songs",
                        circle = true,
                        artworkUrl = photo,
                    )
                }
            }

            if (topTracks.isNotEmpty()) {
                item { SectionTitle("Top songs") }
                itemsIndexed(topTracks, key = { _, t -> t.recordingId }) { i, t ->
                    RankRow(
                        rank = i + 1,
                        title = t.title,
                        subtitle = "${t.artistName ?: "Unknown artist"} · ${t.playCount} plays",
                        circle = false,
                        artworkUrl = artworkUrl(t.coverArtId),
                        onClick = { onPlayRecording(t.recordingId) },
                    )
                }
            }

            item { SectionTitle("When you listen") }
            item {
                BarChart(
                    values = byHour,
                    labelAt = { h -> if (h % 6 == 0) "${h}h" else "" },
                    highlightPeak = true,
                )
            }
            item { SectionTitle("Which days") }
            item {
                BarChart(
                    values = byWeekday,
                    labelAt = { d -> listOf("M", "T", "W", "T", "F", "S", "S").getOrElse(d) { "" } },
                    highlightPeak = true,
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

private inline fun bucketBy(
    pulse: List<HistoryPulse>,
    buckets: Int = 24,
    slot: (Calendar) -> Int,
): List<Int> {
    val out = IntArray(buckets)
    val cal = Calendar.getInstance()
    pulse.forEach {
        cal.timeInMillis = it.occurredAtEpochMs
        val idx = slot(cal)
        if (idx in 0 until buckets) out[idx]++
    }
    return out.toList()
}

private fun minutesLabel(totalMs: Long): String {
    val minutes = (totalMs / 60_000L).toInt()
    return if (minutes >= 60) {
        val h = minutes / 60
        val m = minutes % 60
        if (m == 0) "${h}h" else "${h}h ${m}m"
    } else {
        minutes.toString()
    }
}

@Composable
private fun RangeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = fg,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun BigStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(18.dp),
    ) {
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun RankRow(
    rank: Int,
    title: String,
    subtitle: String,
    circle: Boolean,
    artworkUrl: String?,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            rank.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(28.dp),
        )
        Spacer(Modifier.width(6.dp))
        app.resona.core.designsystem.ResonaArtwork(
            seed = title,
            url = artworkUrl,
            modifier = Modifier
                .size(48.dp)
                .clip(if (circle) CircleShape else RoundedCornerShape(6.dp)),
        )
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BarChart(
    values: List<Int>,
    labelAt: (Int) -> String,
    highlightPeak: Boolean,
) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val peak = values.indexOf(values.maxOrNull() ?: 0)
    val accent = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.surfaceVariant
    Column {
        Row(
            Modifier.fillMaxWidth().height(120.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            values.forEachIndexed { i, v ->
                val frac = v.toFloat() / max
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(frac.coerceAtLeast(0.02f))
                        .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                        .background(if (highlightPeak && i == peak) accent else dim),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            values.indices.forEach { i ->
                Text(
                    labelAt(i),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
