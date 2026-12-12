package com.musichub.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musichub.app.core.HomeSection
import com.musichub.app.core.Song
import com.musichub.app.data.LibTrack
import com.musichub.app.ui.theme.Accent
import com.musichub.app.ui.theme.LocalExtra
import com.musichub.app.ui.theme.Neon
import com.musichub.app.ui.theme.SunsetBrush
import java.util.Calendar

/** Home: your recent downloads, top artists, and picks based on what you download. */
@Composable
fun HomeScreen(vm: AppViewModel) {
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val online by vm.homeOnline.collectAsStateWithLifecycle()
    val loading by vm.homeLoading.collectAsStateWithLifecycle()
    val failed by vm.homeFailed.collectAsStateWithLifecycle()
    val radio by vm.radio.ui.collectAsStateWithLifecycle()
    val player by vm.player.state.collectAsStateWithLifecycle()
    val plays by vm.history.plays.collectAsStateWithLifecycle()
    val mixes by vm.homeMixes.collectAsStateWithLifecycle()
    val local = remember(tracks) { vm.homeLocal(tracks) }
    LaunchedEffect(Unit) { vm.refreshHome() }

    val greeting = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "Good morning"; in 12..17 -> "Good afternoon"; else -> "Good evening"
    }
    val artistCount = remember(tracks) { tracks.map { com.musichub.app.core.Recommend.artistKey(it.artist) }.filter { it.isNotEmpty() }.toSet().size }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(greeting, style = MaterialTheme.typography.headlineMedium)
                    Text(if (tracks.isEmpty()) "Let's find some music" else "${tracks.size} songs  •  $artistCount artists",
                        color = LocalExtra.current.muted)
                }
                if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                IconButton({ vm.rescan(); vm.refreshHome(force = true) }) { Icon(Icons.Filled.Refresh, "Refresh") }
            }
        }
        if (tracks.isEmpty()) item {
            MhCard {
                Text("Your home for music", style = MaterialTheme.typography.titleLarge)
                Text("Download a few songs and this page fills up with your recent downloads, your top artists, " +
                     "and new songs picked for you.", color = LocalExtra.current.muted, modifier = Modifier.padding(top = 4.dp))
                Button({ vm.tab.value = Tab.Search }, Modifier.padding(top = 12.dp)) {
                    Icon(Icons.Filled.Search, null); Spacer(Modifier.width(6.dp)); Text("Find a song")
                }
            }
        }
        if (plays.isNotEmpty()) {
            item(key = "jump") { SectionHeader("Jump back in", "What you played recently") }
            item(key = "jump-row") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(plays.take(12)) { e ->
                        Column(Modifier.width(132.dp).clickable { vm.replay(e) }) {
                            if (e.artworkUrl.isNotEmpty()) RemoteArt(e.artworkUrl, 132.dp, 14.dp)
                            else TrackArt(e.libUri.orEmpty(), e.artist, e.title, e.libUri?.startsWith("content://media") == true, 132.dp, 14.dp)
                            Text(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 6.dp))
                            Text(e.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = LocalExtra.current.muted,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        if (mixes.isNotEmpty()) {
            item(key = "mixes") { SectionHeader("Your mixes", "Endless radio built around your top artists") }
            item(key = "mixes-row") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(mixes) { m -> MixCard(m) { vm.playMix(m) } }
                }
            }
        }
        for (section in local + online) {
            item(key = "h:" + section.title) { SectionHeader(section.title, section.subtitle) }
            when (section) {
                is HomeSection.Recent -> item(key = "r:" + section.title) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(section.songs) { i, s ->
                            SongCard(s) { vm.play(section.songs.mapNotNull { it.ref as? LibTrack }, i, from = "Home › Recently added") }
                        }
                    }
                }
                is HomeSection.Artists -> item(key = "a:" + section.title) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(section.artists) { a ->
                            Column(Modifier.width(96.dp).clickable { vm.openArtist(a.name) },
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.clip(RoundedCornerShape(48.dp)).background(SunsetBrush).padding(2.dp)) {
                                    val t = a.sample.ref as? LibTrack
                                    TrackArt(t?.uri.orEmpty(), a.sample.artist, a.sample.title, t?.location == "Phone", 88.dp, 44.dp)
                                }
                                Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                                Text("${a.count} song${if (a.count == 1) "" else "s"}", color = LocalExtra.current.muted,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                is HomeSection.Tracks -> {
                    item(key = "t:" + section.title) {
                        var expanded by rememberSaveable(section.title) { mutableStateOf(false) }
                        Column {
                            section.tracks.take(if (expanded) section.tracks.size else 5).forEachIndexed { i, t ->
                                ResultRow(i, t, vm.rowStatus(t, radio.loading, player.mediaId),
                                    onPlay = { vm.playTrack(t, "Home › ${section.title}") }, showNumber = false,
                                    onLongPress = { vm.openOptions(t) })
                            }
                            if (section.tracks.size > 5) TextButton({ expanded = !expanded }, Modifier.padding(start = 8.dp)) {
                                Text(if (expanded) "Show less" else "Show all ${section.tracks.size}")
                            }
                        }
                    }
                }
            }
        }
        if (!loading && failed && online.isEmpty()) item {
            MhCard {
                Text("Couldn't load picks for you", style = MaterialTheme.typography.titleMedium)
                Text("Check your internet connection.", color = LocalExtra.current.muted)
                TextButton({ vm.refreshHome(force = true) }) { Text("Try again") }
            }
        }
        if (loading && online.isEmpty()) item {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("Finding songs you might like…", color = LocalExtra.current.muted, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}

private val MIX_COLORS = listOf(
    listOf(Color(0xFF7C5CFF), Color(0xFF2E1F66)), listOf(Color(0xFFFF5CA8), Color(0xFF5A1638)),
    listOf(Color(0xFF2FB3A6), Color(0xFF0E3D3A)), listOf(Color(0xFFFFB347), Color(0xFF5A3410)),
)

/** A Daily Mix card: tap to start a radio around that artist and similar ones. */
@Composable
private fun MixCard(m: com.musichub.app.core.Mix, onClick: () -> Unit) {
    val colors = MIX_COLORS[(m.number - 1) % MIX_COLORS.size]
    Column(Modifier.width(150.dp).clickable(onClick = onClick)) {
        Box(Modifier.size(150.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(colors))) {
            if (m.picture.isNotEmpty()) Box(Modifier.align(Alignment.Center).padding(bottom = 18.dp)) { RemoteArt(m.picture, 84.dp, 42.dp) }
            Text("Daily Mix ${m.number}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
        }
        Text(m.artists.joinToString(", ") + " and more", maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 4.dp, height = 18.dp).clip(RoundedCornerShape(2.dp))
                .background(Brush.verticalGradient(listOf(Accent, Neon))))
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 10.dp))
        }
        if (subtitle.isNotEmpty()) Text(subtitle, color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 14.dp))
    }
}

@Composable
private fun SongCard(s: Song, onClick: () -> Unit) {
    val t = s.ref as? LibTrack
    Column(Modifier.width(132.dp).clickable(onClick = onClick)) {
        TrackArt(t?.uri.orEmpty(), s.artist, s.title, t?.location == "Phone", 132.dp, 14.dp)
        Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 6.dp))
        Text(s.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = LocalExtra.current.muted,
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(2.dp))
    }
}
