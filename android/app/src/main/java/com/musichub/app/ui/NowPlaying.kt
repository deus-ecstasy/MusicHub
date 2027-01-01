package com.musichub.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.musichub.app.core.Lyrics
import com.musichub.app.data.ArtStore
import com.musichub.app.data.Playlists
import com.musichub.app.playback.PlayerState
import com.musichub.app.playback.RadioUi
import com.musichub.app.ui.theme.Accent
import com.musichub.app.ui.theme.LocalExtra
import com.musichub.app.ui.theme.MhIcons
import com.musichub.app.ui.theme.Neon
import com.musichub.app.ui.theme.Success
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ======================================================================= cover + its colour
/** The playing song's cover: art embedded in the file, else the cached/looked-up cover.
 *  Keyed on the song, so a new song never keeps the previous picture. */
@Composable
private fun rememberCover(p: PlayerState): Bitmap? {
    val ctx = LocalContext.current
    val hasEmbedded = p.artwork != null
    var bmp by remember(p.mediaId, hasEmbedded, p.title) {
        mutableStateOf(p.artwork?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
            ?: ArtStore.cached(p.artist, p.title))
    }
    LaunchedEffect(p.mediaId, hasEmbedded, p.title) {
        if (bmp == null && p.title.isNotEmpty()) bmp = withContext(Dispatchers.IO) {
            ArtStore.load(ctx, p.mediaId.orEmpty(), p.artist, p.title, p.mediaId?.startsWith("content://media") == true)
        }
    }
    return bmp
}

/** A deep, saturated colour taken from the cover (for the player background). */
private fun coverColor(bmp: Bitmap?): Color {
    if (bmp == null) return Color(0xFF2E1F66)
    val small = Bitmap.createScaledBitmap(bmp, 12, 12, true)
    var r = 0L; var g = 0L; var b = 0L
    for (x in 0 until 12) for (y in 0 until 12) {
        val c = small.getPixel(x, y); r += (c shr 16) and 0xff; g += (c shr 8) and 0xff; b += c and 0xff
    }
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV((r / 144).toInt(), (g / 144).toInt(), (b / 144).toInt(), hsv)
    hsv[1] = hsv[1].coerceAtLeast(0.45f)
    hsv[2] = hsv[2].coerceIn(0.30f, 0.45f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

@Composable
private fun CoverImage(bmp: Bitmap?, size: Dp, corner: Dp) {
    if (bmp == null) PlaceholderArt(size, corner)
    else Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(size).clip(RoundedCornerShape(corner)))
}

// ======================================================================= small buttons
/** ★ Favorite: adds the song to Favorites (a temp song is kept first). */
@Composable
private fun StarButton(vm: AppViewModel, mediaId: String?, size: Dp = 48.dp) {
    val lists by vm.playlists.flow.collectAsStateWithLifecycle()
    val items by vm.radio.items.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    if (mediaId == null) return
    val uri = remember(mediaId, items, tracks) { vm.libraryUriFor(mediaId) }
    if (uri == null && items[mediaId]?.temp == null) return
    val fav = uri != null && uri in lists[Playlists.FAVORITES].orEmpty()
    IconButton({ vm.toggleFavorite(mediaId) }, Modifier.size(size)) {
        Icon(if (fav) MhIcons.Star else MhIcons.StarOutline, if (fav) "Remove from Favorites" else "Add to Favorites",
            tint = if (fav) Neon else LocalExtra.current.muted)
    }
}

/** Quick download for the playing temp song: tap = keep with your defaults; hold = download options. */
@Composable
private fun QuickDownloadIcon(vm: AppViewModel, mediaId: String?, size: Dp = 44.dp) {
    val items by vm.radio.items.collectAsStateWithLifecycle()
    val keeping by vm.keeping.collectAsStateWithLifecycle()
    val item = mediaId?.let { items[it] } ?: return
    if (item.temp == null) return
    Box(Modifier.size(size).clip(CircleShape)
        .tapOrHold({ if (item.canKeep && mediaId !in keeping) vm.quickDownload(mediaId) }, { vm.openOptions(item.track, mediaId) }),
        contentAlignment = Alignment.Center) {
        when {
            mediaId in keeping -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            item.kept != null -> Icon(Icons.Filled.Check, "Saved to your library", tint = Success)
            else -> Icon(MhIcons.Download, "Quick download (hold for options)", tint = Neon)
        }
    }
}

private fun skipStatus(radio: RadioUi) =
    radio.fetchStatus.ifEmpty { if (radio.fetching == null) "Picking the next song…" else "Getting it ready…" }

// ======================================================================= mini player
/** Mini player above the tabs: tap for the full player, swipe left/right to skip. */
@Composable
fun MiniPlayer(vm: AppViewModel) {
    val p by vm.player.state.collectAsStateWithLifecycle()
    val radio by vm.radio.ui.collectAsStateWithLifecycle()
    var full by remember { mutableStateOf(false) }
    val loading = radio.loading
    val skipping = radio.skipping && loading == null      // you skipped, and the next song isn't ready yet
    if (!p.hasMedia && loading == null) return

    val cover = rememberCover(p)
    val coverTint = remember(cover) { coverColor(cover) }
    val tint by animateColorAsState(lerp(LocalExtra.current.bar, coverTint, 0.55f), tween(600), label = "mini")
    Column(Modifier.fillMaxWidth().background(if (loading != null || skipping) LocalExtra.current.bar else tint)) {
        if (loading != null || skipping) {
            // the song you tapped (or skipped to) is downloading to the temp folder
            val coming = loading ?: radio.fetching
            LinearProgressIndicator(progress = { if (skipping) radio.fetchProgress else radio.progress }, modifier = Modifier.fillMaxWidth().height(2.dp),
                drawStopIndicator = {}, gapSize = 0.dp, color = Neon)
            Row(Modifier.fillMaxWidth().clickable(enabled = skipping) { full = true }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (coming == null) PlaceholderArt(44.dp, 8.dp) else RemoteArt(coming.thumbUrl.ifEmpty { coming.artworkUrl }, 44.dp, 8.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    if (skipping) Text("Skipping to", color = Neon, style = MaterialTheme.typography.labelSmall)
                    Text(coming?.title ?: "Next song", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(if (skipping) skipStatus(radio) else radio.status.ifEmpty { "Getting your song…" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall)
                }
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                if (skipping) IconButton(vm.player::togglePlay) {      // (the current song plays on until it's ready)
                    Icon(if (p.isPlaying) MhIcons.Pause else MhIcons.Play, "Play/pause", Modifier.size(22.dp))
                }
                IconButton({ if (skipping) vm.radio.cancelSkip() else vm.radio.stop() }) {
                    Icon(Icons.Filled.Close, if (skipping) "Stay on this song" else "Cancel")
                }
            }
        } else {
            val progress = if (p.durationMs > 0) p.positionMs.toFloat() / p.durationMs else 0f
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(2.dp),
                drawStopIndicator = {}, gapSize = 0.dp, color = Color.White, trackColor = Color.White.copy(alpha = 0.15f))
            // swipe the song sideways to skip (left = next, right = previous)
            val scope = rememberCoroutineScope()
            val offset = remember { Animatable(0f) }
            val threshold = with(LocalDensity.current) { 90.dp.toPx() }
            Row(Modifier.fillMaxWidth()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val dx = offset.value
                            if (dx < -threshold) vm.player.next() else if (dx > threshold) vm.player.previous()
                            scope.launch { offset.animateTo(0f, tween(220)) }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f) } },
                    ) { change, amount -> change.consume(); scope.launch { offset.snapTo(offset.value + amount) } }
                }
                .clickable { full = true }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).graphicsLayer { translationX = offset.value; alpha = 1f - (Math.abs(offset.value) / (threshold * 3)).coerceAtMost(0.6f) },
                    verticalAlignment = Alignment.CenterVertically) {
                    CoverImage(cover, 44.dp, 8.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        // where it's playing from, e.g. "Library › Hip-Hop › Underground" or "Playlists › Favorites"
                        val from = p.context.ifEmpty { if (radio.active) "Radio" else "" }
                        if (from.isNotEmpty()) BouncingText(from, color = Neon, style = MaterialTheme.typography.labelSmall)
                        BouncingText(p.title.ifEmpty { "Nothing playing" }, style = MaterialTheme.typography.titleMedium)
                        BouncingText(p.artist, color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
                StarButton(vm, p.mediaId, 36.dp)
                QuickDownloadIcon(vm, p.mediaId, 36.dp)
                IconButton(vm.player::previous, Modifier.size(36.dp)) { Icon(MhIcons.Previous, "Previous song", Modifier.size(22.dp)) }
                FilledIconButton(vm.player::togglePlay, Modifier.size(40.dp)) {
                    Icon(if (p.isPlaying) MhIcons.Pause else MhIcons.Play, "Play/pause", Modifier.size(22.dp))
                }
                IconButton(vm.player::next, Modifier.size(36.dp)) { Icon(MhIcons.Next, "Next song", Modifier.size(22.dp)) }
            }
        }
    }
    if (full) FullPlayer(vm) { full = false }
}

// ======================================================================= full player
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullPlayer(vm: AppViewModel, onDismiss: () -> Unit) {
    val p by vm.player.state.collectAsStateWithLifecycle()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)   // drag down to close
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val cover = rememberCover(p)
    val coverTint = remember(cover) { coverColor(cover) }
    val color by animateColorAsState(coverTint, tween(700), label = "cover")
    val bg = MaterialTheme.colorScheme.background
    fun close(then: () -> Unit) { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss(); then() } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = color) {
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to color, 0.55f to bg, 1f to bg))
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (p.context.isNotEmpty()) {
                Text("PLAYING FROM", color = LocalExtra.current.muted, style = MaterialTheme.typography.labelSmall)
                BouncingText(p.context, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.padding(top = 12.dp)) { CoverImage(cover, 300.dp, 20.dp) }

            // title + artist (tap the artist for their page) + star
            Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BouncingText(p.title, style = MaterialTheme.typography.headlineMedium)
                    BouncingText(p.artist, color = LocalExtra.current.muted, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.clickable(enabled = p.artist.isNotEmpty()) { close { vm.openArtist(p.artist) } })
                }
                StarButton(vm, p.mediaId)
            }

            // Quick download (temp songs) + what the radio plays next
            val radio by vm.radio.ui.collectAsStateWithLifecycle()
            val items by vm.radio.items.collectAsStateWithLifecycle()
            val keeping by vm.keeping.collectAsStateWithLifecycle()
            val item = p.mediaId?.let { items[it] }
            if (item != null && item.temp != null) {
                val id = p.mediaId!!
                val saving = id in keeping
                val kept = item.kept != null
                Surface(shape = CircleShape, color = if (kept || saving) LocalExtra.current.card else Neon,
                    modifier = Modifier.padding(top = 12.dp).clip(CircleShape)
                        .tapOrHold({ if (!kept && !saving) vm.quickDownload(id) }, { vm.openOptions(item.track, id) })) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        when {
                            saving -> { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text("Saving…") }
                            kept -> { Icon(Icons.Filled.Check, null, tint = Success); Spacer(Modifier.width(8.dp)); Text("Saved to your library") }
                            else -> {
                                Icon(MhIcons.Download, null, Modifier.size(18.dp), tint = Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text("Quick download", color = Color.White, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
                Text("Hold for format, quality and folder options", color = LocalExtra.current.muted,
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
            }
            if (radio.skipping) {
                Text("Skipping to ${radio.fetching?.display ?: "the next song"}", fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
                LinearProgressIndicator(progress = { radio.fetchProgress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(3.dp),
                    drawStopIndicator = {}, gapSize = 0.dp, color = Neon)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(skipStatus(radio), color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall)
                    TextButton(vm.radio::cancelSkip) { Text("Cancel") }
                }
            } else if (radio.active) {
                val next = radio.upNext
                Text(when {
                    next != null && radio.preparingNext && items.values.none { it.track === next } -> "Up next: ${next.display}  (downloading…)"
                    next != null -> "Up next: ${next.display}"
                    radio.preparingNext -> "Picking the next song…"
                    radio.status.isNotEmpty() -> radio.status
                    else -> "Radio"
                }, color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
            }

            val dur = p.durationMs.coerceAtLeast(1)
            Slider(value = dragging ?: (p.positionMs.toFloat() / dur).coerceIn(0f, 1f),
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { vm.player.seekTo((it * dur).toLong()) }; dragging = null },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White),
                modifier = Modifier.padding(top = 16.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(fmtMs(((dragging ?: (p.positionMs.toFloat() / dur)) * dur).toLong()), color = LocalExtra.current.muted,
                    style = MaterialTheme.typography.bodySmall)
                Box(Modifier.weight(1f))
                Text(fmtMs(p.durationMs), color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                IconButton({ vm.player.setShuffle(!p.shuffle) }) {
                    Icon(MhIcons.Shuffle, "Shuffle", tint = if (p.shuffle) Neon else LocalExtra.current.muted)
                }
                IconButton(vm.player::previous, Modifier.size(56.dp)) { Icon(MhIcons.Previous, "Previous", Modifier.size(34.dp)) }
                FilledIconButton(vm.player::togglePlay, Modifier.size(72.dp), shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color.Black)) {
                    Icon(if (p.isPlaying) MhIcons.Pause else MhIcons.Play, "Play/pause", Modifier.size(38.dp))
                }
                IconButton(vm.player::next, Modifier.size(56.dp)) {
                    if (radio.skipping) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = Color.White)
                    else Icon(MhIcons.Next, "Next", Modifier.size(34.dp))
                }
                IconButton(vm.player::cycleRepeat) {
                    Icon(if (p.repeat == Player.REPEAT_MODE_ONE) MhIcons.RepeatOne else MhIcons.Repeat, "Repeat",
                        tint = if (p.repeat != Player.REPEAT_MODE_OFF) Neon else LocalExtra.current.muted)
                }
            }
            // volume with a number, like the desktop app
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(MhIcons.Volume, null, tint = LocalExtra.current.muted)
                Slider(value = p.volume, onValueChange = vm::setVolume, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    colors = SliderDefaults.colors(thumbColor = Neon, activeTrackColor = Neon))
                Text("${(p.volume * 100).toInt()}%", fontWeight = FontWeight.SemiBold, modifier = Modifier.width(44.dp),
                    textAlign = TextAlign.End)
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton({ close { vm.openQueue() } }) {
                    Icon(MhIcons.Queue, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Queue")
                }
            }
            LyricsCard(vm, p)
        }
    }
}

// ======================================================================= lyrics
/** Synced lyrics that follow the song (tap a line to jump there). From LRCLIB. */
@Composable
private fun LyricsCard(vm: AppViewModel, p: PlayerState) {
    if (p.title.isEmpty()) return
    // The song's length picks the lyrics with the right timings, and it's only known once the file is open
    val lengthKnown = p.durationMs > 0
    val lyrics by produceState<Lyrics?>(null, p.artist, p.title, lengthKnown) {
        value = null
        if (!lengthKnown) kotlinx.coroutines.delay(4000)
        value = vm.lyrics(p.artist, p.title, p.durationMs / 1000.0)
    }
    Surface(shape = RoundedCornerShape(18.dp), color = Color.White.copy(alpha = 0.07f),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("Lyrics", style = MaterialTheme.typography.titleMedium)
            val l = lyrics
            when {
                l == null -> Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Looking for lyrics…", color = LocalExtra.current.muted, modifier = Modifier.padding(start = 10.dp))
                }
                l.isEmpty -> Text("No lyrics found for this song.", color = LocalExtra.current.muted,
                    modifier = Modifier.padding(vertical = 12.dp))
                l.synced.isNotEmpty() -> {
                    val current = l.lineAt(p.positionMs + 300)
                    val list = rememberLazyListState()
                    LaunchedEffect(current) { if (current >= 0) list.animateScrollToItem((current - 2).coerceAtLeast(0)) }
                    LazyColumn(Modifier.fillMaxWidth().height(300.dp).padding(top = 8.dp), state = list) {
                        itemsIndexed(l.synced) { i, line ->
                            Text(line.text.ifEmpty { "♪" }, fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp,
                                color = when {
                                    i == current -> Color.White
                                    i < current -> Color.White.copy(alpha = 0.45f)
                                    else -> LocalExtra.current.muted
                                },
                                modifier = Modifier.fillMaxWidth().clickable { vm.player.seekTo(line.timeMs) }.padding(vertical = 5.dp))
                        }
                    }
                }
                else -> Text(l.plain, color = LocalExtra.current.muted, lineHeight = 24.sp,
                    modifier = Modifier.height(300.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp))
            }
            Text("Lyrics from LRCLIB", color = LocalExtra.current.muted, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}
