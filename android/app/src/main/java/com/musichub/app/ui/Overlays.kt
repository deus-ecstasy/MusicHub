package com.musichub.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.musichub.app.core.ArtistPage
import com.musichub.app.core.Candidate
import com.musichub.app.core.SongMatch
import com.musichub.app.core.Track
import com.musichub.app.playback.QueueEntry
import com.musichub.app.ui.theme.Accent
import com.musichub.app.ui.theme.Danger
import com.musichub.app.ui.theme.LocalExtra
import com.musichub.app.ui.theme.MhIcons
import com.musichub.app.ui.theme.Neon
import java.text.NumberFormat
import kotlin.math.roundToInt

@Composable
private fun OverlayTopBar(title: String, subtitle: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.Filled.ArrowBack, "Back") }
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (subtitle.isNotEmpty()) Text(subtitle, color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

// =================================================================================== queue
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueScreen(vm: AppViewModel) {
    BackHandler { vm.closeOverlay() }
    val queue by vm.player.queue.collectAsStateWithLifecycle()
    val current by vm.player.currentIndex.collectAsStateWithLifecycle()
    val p by vm.player.state.collectAsStateWithLifecycle()
    val radio by vm.radio.ui.collectAsStateWithLifecycle()
    val rowH = 64.dp
    val rowPx = with(LocalDensity.current) { rowH.toPx() }
    val base = current + 1
    val upcoming = queue.drop(base)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            OverlayTopBar("Queue", if (p.shuffle) "Shuffle is on – songs play in a shuffled order" else
                "Drag ≡ to reorder · swipe a song away to remove it") { vm.closeOverlay() }
            if (queue.isEmpty()) { EmptyState("Nothing playing", "Play a song and your queue shows up here."); return@Column }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                QueueHeader("Now playing")
                queue.getOrNull(current)?.let { QueueRow(it, playing = true, height = rowH, onClick = {}, handle = null) }
                QueueHeader(if (radio.active) "Next up · radio" else "Next up")
                if (upcoming.isEmpty()) Text(radio.fetching?.let { "Downloading “${it.title}”…" }
                    ?: if (radio.active) "Picking the next song…" else "Nothing queued after this song.",
                    color = LocalExtra.current.muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))

                var dragFrom by remember { mutableIntStateOf(-1) }
                var dragOffset by remember { mutableFloatStateOf(0f) }
                val lastPlace by rememberUpdatedState(upcoming.lastIndex)      // (the radio adds songs while you drag)
                val target = if (dragFrom >= 0) (dragFrom + (dragOffset / rowPx).roundToInt()).coerceIn(0, upcoming.lastIndex) else -1
                upcoming.forEachIndexed { k, e ->
                    key(e.mediaId, k) {
                        val shift = when {
                            dragFrom < 0 || k == dragFrom -> 0f
                            dragFrom < target && k in (dragFrom + 1)..target -> -rowPx
                            dragFrom > target && k in target until dragFrom -> rowPx
                            else -> 0f
                        }
                        val dismiss = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
                            if (v != SwipeToDismissBoxValue.Settled) { vm.player.removeAt(base + k); true } else false
                        })
                        Box(Modifier.zIndex(if (k == dragFrom) 1f else 0f)
                            .graphicsLayer { translationY = if (k == dragFrom) dragOffset else shift }) {
                            SwipeToDismissBox(dismiss, backgroundContent = {
                                Box(Modifier.fillMaxSize().background(Danger.copy(alpha = 0.8f)).padding(horizontal = 20.dp),
                                    contentAlignment = Alignment.CenterEnd) { Text("Remove", color = Color.White, fontWeight = FontWeight.Bold) }
                            }) {
                                QueueRow(e, playing = false, height = rowH, onClick = { vm.player.playAt(base + k) },
                                    handle = Modifier.pointerInput(e.mediaId, k) {
                                        detectDragGestures(
                                            onDragStart = { dragFrom = k; dragOffset = 0f },
                                            onDragEnd = {
                                                val to = (dragFrom + (dragOffset / rowPx).roundToInt()).coerceIn(0, lastPlace.coerceAtLeast(0))
                                                if (dragFrom >= 0) vm.player.moveItem(base + dragFrom, base + to)
                                                dragFrom = -1; dragOffset = 0f
                                            },
                                            onDragCancel = { dragFrom = -1; dragOffset = 0f },
                                            onDrag = { change, amount -> change.consume(); dragOffset += amount.y },
                                        )
                                    })
                            }
                        }
                    }
                }
                if (radio.active) Text("The radio adds more songs in this mood as you listen.",
                    color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            }
        }
    }
}

@Composable
private fun QueueHeader(text: String) = Text(text, style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))

@Composable
private fun QueueRow(e: QueueEntry, playing: Boolean, height: androidx.compose.ui.unit.Dp, onClick: () -> Unit, handle: Modifier?) {
    Row(Modifier.fillMaxWidth().height(height).background(MaterialTheme.colorScheme.background).clickable(onClick = onClick)
        .padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TrackArt(e.mediaId, e.artist, e.title, e.mediaId.startsWith("content://media"), 44.dp, 6.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                color = if (playing) Accent else MaterialTheme.colorScheme.onSurface)
            Text(e.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = LocalExtra.current.muted,
                style = MaterialTheme.typography.bodySmall)
        }
        if (playing) Icon(MhIcons.Volume, null, tint = Accent, modifier = Modifier.padding(end = 12.dp))
        if (handle != null) Box(handle.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(MhIcons.DragHandle, "Drag to reorder", tint = LocalExtra.current.muted)
        }
    }
}

// =================================================================================== artist page
@Composable
fun ArtistScreen(vm: AppViewModel, name: String) {
    BackHandler { vm.closeOverlay() }
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val radio by vm.radio.ui.collectAsStateWithLifecycle()
    val player by vm.player.state.collectAsStateWithLifecycle()
    val loaded by produceState<Pair<Boolean, ArtistPage?>>(false to null, name) { value = true to vm.artistPage(name) }
    val page = loaded.second
    val shownName = page?.name ?: name
    val mine = remember(tracks, shownName) { tracks.filter { SongMatch.isBy(shownName, it.artist) } }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Box(Modifier.fillMaxWidth().aspectRatio(1.25f)) {
                    if (page != null && page.picture.isNotEmpty())
                        AsyncImage(page.picture, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxSize())
                    else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2E1F66), Accent, Neon))))
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Transparent, MaterialTheme.colorScheme.background))))
                    IconButton({ vm.closeOverlay() }, Modifier.padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))) {
                        Icon(Icons.Filled.ArrowBack, "Back", tint = Color.White)
                    }
                    Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                        Text(shownName, fontSize = 38.sp, fontWeight = FontWeight.Black, lineHeight = 40.sp)
                        page?.takeIf { it.fans > 0 }?.let {
                            Text("${NumberFormat.getIntegerInstance().format(it.fans)} fans", color = LocalExtra.current.muted)
                        }
                    }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ vm.playArtistRadio(shownName) }) {
                        Icon(MhIcons.Play, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Play artist radio")
                    }
                    if (mine.isNotEmpty()) OutlinedButton({ vm.play(mine, shuffle = true, from = "Artist › $shownName") }) {
                        Icon(MhIcons.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Your songs")
                    }
                }
            }
            if (!loaded.first) item {
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Loading…", color = LocalExtra.current.muted, modifier = Modifier.padding(start = 12.dp))
                }
            }
            if (page != null && page.top.isNotEmpty()) {
                item { SectionTitle("Popular") }
                itemsIndexed(page.top) { i, c ->
                    val t = remember(c) { vm.candidateTrack(c, page.genre) }
                    ResultRow(i, t, vm.rowStatus(t, radio.loading, player.mediaId), onPlay = { vm.playCandidate(c, shownName, page.genre) },
                        onLongPress = { vm.openOptions(t) })
                }
            }
            if (mine.isNotEmpty()) {
                item { SectionTitle("Your songs") }
                itemsIndexed(mine) { i, lib ->
                    Row(Modifier.fillMaxWidth().clickable { vm.play(mine, i, from = "Artist › $shownName") }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        LibArt(lib, 48.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(lib.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                                color = if (player.mediaId == lib.uri) Accent else MaterialTheme.colorScheme.onSurface)
                            Text("${lib.category} › ${lib.subcategory}", color = LocalExtra.current.muted,
                                style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                        if (vm.playlists.isFavorite(lib.uri)) Icon(MhIcons.Star, "Favorite", tint = Neon, modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (page != null && page.related.isNotEmpty()) {
                item { SectionTitle("Fans also like") }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(page.related) { r ->
                            Column(Modifier.width(96.dp).clickable { vm.openArtist(r.name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                RemoteArt(r.picture, 88.dp, 44.dp)
                                Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }
            if (loaded.first && page == null) item {
                Text("Couldn't load more about $name right now.", color = LocalExtra.current.muted,
                    modifier = Modifier.padding(20.dp))
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) = Text(text, style = MaterialTheme.typography.titleLarge,
    modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp))
