package app.resona.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/**
 * UX-17: committed screen-state matrix as `@Preview`s. Each preview renders one loading / empty /
 * partial / offline / error state so a designer can diff them without running the app. The matrix
 * is the acceptance evidence for SEN-39's accessibility pass.
 */
object PreviewMatrix {
    @Preview(name = "01-home-loading-light", showSystemUi = true)
    @Composable
    fun HomeLoadingLight() = ResonaTheme(darkTheme = false) {
        Scaffold(bottomBar = { DemoBottomBar(selected = 0) }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ResonaScreenTitle("Home", "0 tracks")
                ResonaTrackRow(title = "Loading…", subtitle = null, active = false, onClick = {})
                Text("Updating your library…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    @Preview(name = "02-home-empty-dark", showSystemUi = true)
    @Composable
    fun HomeEmptyDark() = ResonaTheme(darkTheme = true) {
        Scaffold(bottomBar = { DemoBottomBar(selected = 0) }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ResonaScreenTitle("Home", "0 tracks")
                Text("Your library is ready to sync.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    @Preview(name = "03-library-partial-dark", showSystemUi = true)
    @Composable
    fun LibraryPartialDark() = ResonaTheme(darkTheme = true) {
        Scaffold(bottomBar = { DemoBottomBar(selected = 2) }) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { ResonaScreenTitle("Library", "1,247 tracks synced") }
                item {
                    ResonaTrackRow(title = "Midnight City", subtitle = "The Midnight", active = true, onClick = {})
                }
                item {
                    ResonaTrackRow(title = "Blinding Lights", subtitle = "The Weeknd", onClick = {})
                }
            }
        }
    }

    @Preview(name = "04-search-empty-light", showSystemUi = true)
    @Composable
    fun SearchEmptyLight() = ResonaTheme(darkTheme = false) {
        Scaffold(bottomBar = { DemoBottomBar(selected = 1) }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ResonaScreenTitle("Search")
                Text("Find something to play", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    @Preview(name = "05-settings-offline-dark", showSystemUi = true)
    @Composable
    fun SettingsOfflineDark() = ResonaTheme(darkTheme = true) {
        Scaffold(bottomBar = { DemoBottomBar(selected = 3) }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ResonaScreenTitle("Settings")
                Text("Offline playback is on.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    @Preview(name = "06-account-setup-light", showSystemUi = true)
    @Composable
    fun AccountSetupLight() = ResonaTheme(darkTheme = false) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Connect your library", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "Resona works with your own Navidrome or OpenSubsonic server.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    @Preview(name = "07-now-playing-dark", showSystemUi = true)
    @Composable
    fun NowPlayingDark() = ResonaTheme(darkTheme = true) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ResonaArtwork(
                seed = "Now Playing",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(28.dp)),
                glow = true,
            )
            Text("Now Playing", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
    }

    @Preview(name = "08-downloads-empty-dark", showSystemUi = true)
    @Composable
    fun DownloadsEmptyDark() = ResonaTheme(darkTheme = true) {
        Column(
            Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Downloads", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Text("No downloads yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    @Composable
    private fun DemoBottomBar(selected: Int) {
        NavigationBar {
            listOf("Home", "Search", "Library", "Settings").forEachIndexed { i, label ->
                NavigationBarItem(
                    selected = selected == i,
                    onClick = {},
                    icon = { Text(label) },
                    label = { Text(label) },
                )
            }
        }
    }
}