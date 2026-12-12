package com.musichub.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musichub.app.data.LibTrack
import com.musichub.app.ui.theme.Accent
import com.musichub.app.ui.theme.LocalExtra
import com.musichub.app.ui.theme.MhIcons

private val AUDIO_PERMISSION = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
                               else Manifest.permission.READ_EXTERNAL_STORAGE

private fun hasAudioPermission(ctx: Context) =
    ContextCompat.checkSelfPermission(ctx, AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED

@Composable
fun LibraryScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    var granted by remember { mutableStateOf(hasAudioPermission(ctx)) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it; vm.rescan()
    }
    LaunchedEffect(Unit) {
        val prefs = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
        if (!granted && !prefs.getBoolean("asked_audio", false)) {
            prefs.edit().putBoolean("asked_audio", true).apply()
            askPermission.launch(AUDIO_PERMISSION)
        }
    }

    var filter by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var subcategory by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(setOf<String>()) }

    val cats = remember(tracks) { tracks.groupBy { it.category }.toSortedMap(String.CASE_INSENSITIVE_ORDER) }
    if (category != null && category !in cats) { category = null; subcategory = null }
    val shown = remember(tracks, filter, category, subcategory) {
        val f = filter.trim().lowercase()
        tracks.filter { t ->
            (category == null || t.category == category) && (subcategory == null || t.subcategory == subcategory) &&
            (f.isEmpty() || listOf(t.title, t.artist, t.album, t.category, t.subcategory).any { f in it.lowercase() })
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Library", style = MaterialTheme.typography.headlineMedium)
            Text("  ${tracks.size} songs", color = LocalExtra.current.muted, modifier = Modifier.weight(1f))
            if (scanning) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            IconButton(vm::rescan) { Icon(Icons.Filled.Refresh, "Refresh") }
        }
        if (!granted) MhCard {
            Text("See all your MusicHub songs", style = MaterialTheme.typography.titleMedium)
            Text("Allow access to audio so songs saved before (or by another device) in Music/MusicHub show up here.",
                color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall)
            Button({ askPermission.launch(AUDIO_PERMISSION) }, Modifier.padding(top = 8.dp)) { Text("Allow") }
        }
        OutlinedTextField(filter, { filter = it }, singleLine = true, placeholder = { Text("Filter songs") },
            leadingIcon = { Icon(Icons.Filled.Search, null) }, shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = LocalExtra.current.card,
                focusedContainerColor = LocalExtra.current.card, unfocusedBorderColor = Color.Transparent),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(category == null, { category = null; subcategory = null }, { Text("All") }) }
            items(cats.keys.toList()) { c ->
                FilterChip(category == c, { category = if (category == c) null else c; subcategory = null },
                    { Text("$c  ${cats[c]?.size}") })
            }
        }
        category?.let { c ->
            val subs = cats[c].orEmpty().groupBy { it.subcategory }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(subcategory == null, { subcategory = null }, { Text("All $c") }) }
                items(subs.keys.toList()) { s ->
                    FilterChip(subcategory == s, { subcategory = if (subcategory == s) null else s }, { Text("$s  ${subs[s]?.size}") })
                }
            }
        }
        if (selected.isNotEmpty()) SelectionBar(vm, tracks.filter { it.uri in selected }, onClear = { selected = emptySet() })
        else Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ vm.play(shown) }, enabled = shown.isNotEmpty()) { Icon(MhIcons.Play, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Play") }
            OutlinedButton({ vm.play(shown, shuffle = true) }, enabled = shown.isNotEmpty()) {
                Icon(MhIcons.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Shuffle")
            }
        }
        if (tracks.isEmpty() && !scanning) EmptyState("No songs yet", "Download songs from the Search tab and they'll be filed here automatically.")
        else if (shown.isEmpty()) EmptyState("Nothing matches", "Try a different filter or category.")
        else TrackList(vm, shown, selected, onSelect = { uri ->
            selected = if (uri in selected) selected - uri else selected + uri
        })
    }
}

@Composable
private fun SelectionBar(vm: AppViewModel, items: List<LibTrack>, onClear: () -> Unit) {
    val all by vm.tracks.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<String?>(null) }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClear) { Icon(Icons.Filled.Close, "Clear selection") }
            Text("${items.size} selected", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton({ dialog = "recat" }) { Icon(MhIcons.Folder, "Recategorize") }
            IconButton({ dialog = "playlist" }) { Icon(MhIcons.Queue, "Add to playlist") }
            IconButton({ dialog = "delete" }) { Icon(Icons.Filled.Delete, "Delete") }
        }
    }
    when (dialog) {
        "recat" -> RecategorizeDialog(items, all, { dialog = null }) { c, s -> vm.recategorize(items, c, s); onClear() }
        "playlist" -> AddToPlaylistDialog(vm.playlists.names, { dialog = null },
            onPick = { vm.playlists.add(it, items.map { t -> t.uri }); vm.messages.tryEmit("Added to $it"); onClear() },
            onCreate = { vm.playlists.create(it); vm.playlists.add(it, items.map { t -> t.uri }); vm.messages.tryEmit("Added to $it"); onClear() })
        "delete" -> ConfirmDialog("Delete ${items.size} song${if (items.size == 1) "" else "s"}?",
            "The files are deleted from your phone or cloud folder.", "Delete", { dialog = null }) { vm.delete(items); onClear() }
    }
}

/** Song list shared by the Library and playlist pages. */
@Composable
fun TrackList(vm: AppViewModel, tracks: List<LibTrack>, selected: Set<String> = emptySet(),
              onSelect: ((String) -> Unit)? = null, playlist: String? = null) {
    val player by vm.player.state.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        itemsIndexed(tracks, key = { _, t -> t.uri }) { i, t ->
            TrackRow(vm, t, playing = player.mediaId == t.uri, selected = t.uri in selected,
                onClick = { if (selected.isNotEmpty() && onSelect != null) onSelect(t.uri)
                            else vm.play(tracks, i, from = playlist?.let { "Playlists › $it" }) },
                onLongClick = onSelect?.let { { it(t.uri) } }, playlist = playlist)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackRow(vm: AppViewModel, t: LibTrack, playing: Boolean, selected: Boolean, onClick: () -> Unit,
                     onLongClick: (() -> Unit)?, playlist: String?) {
    val all by vm.tracks.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxWidth()
        .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box {
            LibArt(t, 48.dp)
            if (selected) Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(Accent.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center) { Icon(Icons.Filled.Check, null, tint = Color.White) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (playing) Accent else MaterialTheme.colorScheme.onSurface)
            Text(listOf(t.artist, "${t.category} › ${t.subcategory}", if (t.location == "Cloud") "Cloud" else "")
                .filter { it.isNotEmpty() }.joinToString("  •  "),
                color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val lists by vm.playlists.flow.collectAsStateWithLifecycle()
        val fav = t.uri in lists[com.musichub.app.data.Playlists.FAVORITES].orEmpty()
        if (fav) Icon(MhIcons.Star, "Favorite", tint = com.musichub.app.ui.theme.Neon,
            modifier = Modifier.padding(end = 6.dp).size(16.dp))
        if (t.durationMs > 0) Text(fmtMs(t.durationMs), color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall)
        Box {
            IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Play") }, { menu = false; vm.play(listOf(t)) })
                DropdownMenuItem({ Text("Play next") }, { menu = false; vm.player.playNext(t) })
                DropdownMenuItem({ Text("Add to queue") }, { menu = false; vm.addToQueue(t) })
                DropdownMenuItem({ Text(if (fav) "Remove from Favorites" else "★ Favorite") }, { menu = false; vm.toggleFavoriteLib(t.uri) })
                if (t.artist.isNotEmpty()) DropdownMenuItem({ Text("Go to artist") }, { menu = false; vm.openArtist(t.artist) })
                DropdownMenuItem({ Text("Add to playlist…") }, { menu = false; dialog = "playlist" })
                DropdownMenuItem({ Text("Recategorize…") }, { menu = false; dialog = "recat" })
                if (playlist != null) DropdownMenuItem({ Text("Remove from playlist") }, { menu = false; vm.playlists.remove(playlist, listOf(t.uri)) })
                DropdownMenuItem({ Text("Delete file") }, { menu = false; dialog = "delete" })
            }
        }
    }
    when (dialog) {
        "recat" -> RecategorizeDialog(listOf(t), all, { dialog = null }) { c, s -> vm.recategorize(listOf(t), c, s) }
        "playlist" -> AddToPlaylistDialog(vm.playlists.names, { dialog = null },
            onPick = { vm.playlists.add(it, listOf(t.uri)); vm.messages.tryEmit("Added to $it") },
            onCreate = { vm.playlists.create(it); vm.playlists.add(it, listOf(t.uri)); vm.messages.tryEmit("Added to $it") })
        "delete" -> ConfirmDialog("Delete “${t.title}”?", "The file is deleted from your ${if (t.location == "Cloud") "cloud folder" else "phone"}.",
            "Delete", { dialog = null }) { vm.delete(listOf(t)) }
    }
}
