package com.musichub.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musichub.app.ui.theme.Accent
import com.musichub.app.ui.theme.LocalExtra
import com.musichub.app.ui.theme.MhIcons
import com.musichub.app.ui.theme.Neon

private const val FAV = com.musichub.app.data.Playlists.FAVORITES

@Composable
fun PlaylistsScreen(vm: AppViewModel) {
    val lists by vm.playlists.flow.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    if (open != null && open != FAV && open !in lists) open = null

    val name = open
    if (name == null) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Text("Playlists", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp))
                // ★ Favorites is always first
                val names = listOf(FAV) + lists.keys.filter { it != FAV }
                LazyColumn {
                    items(names) { n ->
                        val count = lists[n].orEmpty().count { u -> tracks.any { it.uri == u } }
                        Row(Modifier.fillMaxWidth().clickable { open = n }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))
                                .background(Brush.linearGradient(if (n == FAV) listOf(Color(0xFF5A1638), Neon, Color(0xFFFFD666))
                                                                 else listOf(Color(0xFF2E1F66), Accent, Neon))),
                                contentAlignment = Alignment.Center) {
                                Icon(if (n == FAV) MhIcons.Star else MhIcons.Queue, null, tint = Color.White)
                            }
                            Column(Modifier.padding(start = 14.dp)) {
                                Text(n, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("$count song${if (count == 1) "" else "s"}", color = LocalExtra.current.muted,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            ExtendedFloatingActionButton(onClick = { dialog = "new" }, icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("New playlist") }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp))
        }
    } else {
        BackHandler { open = null }
        val songs = vm.playlistTracks(name)
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ open = null }) { Icon(Icons.Filled.ArrowBack, "Back") }
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${songs.size} songs", color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall)
                }
                if (name != FAV) {
                    IconButton({ dialog = "rename" }) { Icon(Icons.Filled.Edit, "Rename") }
                    IconButton({ dialog = "delete" }) { Icon(Icons.Filled.Delete, "Delete playlist") }
                }
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ vm.play(songs, from = "Playlists › $name") }, enabled = songs.isNotEmpty()) { Icon(MhIcons.Play, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Play") }
                OutlinedButton({ vm.play(songs, shuffle = true, from = "Playlists › $name") }, enabled = songs.isNotEmpty()) {
                    Icon(MhIcons.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Shuffle")
                }
            }
            if (songs.isEmpty()) EmptyState(if (name == FAV) "No favorites yet" else "This playlist is empty",
                if (name == FAV) "Tap ☆ on the player or hold any song and choose Favorite."
                else "In the Library, use ⋮ › Add to playlist on any song.")
            else TrackList(vm, songs, playlist = name)
        }
    }
    when (dialog) {
        "new" -> TextInputDialog("New playlist", "Playlist name", "", "Create", { dialog = null }) {
            if (!vm.playlists.create(it)) vm.messages.tryEmit("A playlist called “$it” already exists.") else open = it
        }
        "rename" -> name?.let { n -> TextInputDialog("Rename playlist", "New name", n, "Rename", { dialog = null }) {
            if (vm.playlists.rename(n, it)) open = it else vm.messages.tryEmit("Couldn't rename (that name may be taken).")
        } }
        "delete" -> name?.let { n -> ConfirmDialog("Delete “$n”?", "The playlist is removed. Your songs stay in the library.",
            "Delete", { dialog = null }) { vm.playlists.delete(n); open = null } }
    }
}
