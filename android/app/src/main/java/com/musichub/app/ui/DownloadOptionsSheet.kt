package com.musichub.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.Person
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musichub.app.core.Categorize
import com.musichub.app.data.AUDIO_FORMATS
import com.musichub.app.data.BITRATES
import com.musichub.app.data.DownloadOptions
import com.musichub.app.data.PhoneLibrary
import com.musichub.app.data.audioFormat
import com.musichub.app.data.safeName
import com.musichub.app.ui.theme.LocalExtra
import com.musichub.app.ui.theme.MhIcons
import com.musichub.app.ui.theme.Neon

/** Hold a song or the Quick download button: where to save, format, quality and folder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadOptionsSheet(vm: AppViewModel, req: OptionsRequest) {
    val s by vm.settings.flow.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val t = req.track
    val cats = remember(tracks) {
        Categorize.allCategories().also { m -> tracks.forEach { m.getOrPut(it.category) { sortedSetOf() }.add(it.subcategory) } }
    }
    var toCloud by remember { mutableStateOf(s.hasCloud && s.defaultDestination == "cloud") }
    var format by remember { mutableStateOf(s.defaultFormat) }
    var bitrate by remember { mutableStateOf(s.defaultBitrate) }
    var category by remember { mutableStateOf(t.category) }
    var sub by remember { mutableStateOf(t.subcategory) }
    val fmt = audioFormat(format)
    val opts = DownloadOptions(toCloud, format, bitrate, category, sub)

    ModalBottomSheet(onDismissRequest = { vm.options.value = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .navigationBarsPadding().padding(bottom = 16.dp)) {
            // the song
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (t.artworkUrl.isNotEmpty() || t.thumbUrl.isNotEmpty()) RemoteArt(t.thumbUrl.ifEmpty { t.artworkUrl }, 56.dp, 10.dp)
                else TrackArt("", t.artist, t.title, false, 56.dp, 10.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(t.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.artist, color = LocalExtra.current.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // song actions (like Spotify's song menu)
            val lists by vm.playlists.flow.collectAsStateWithLifecycle()
            val libUri = remember(req, tracks) {
                req.tempMediaId?.let { vm.libraryUriFor(it) } ?: com.musichub.app.data.Graph.findInLibrary(t.artist, t.title)?.uri
            }
            val fav = libUri != null && libUri in lists[com.musichub.app.data.Playlists.FAVORITES].orEmpty()
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (req.tempMediaId == null) {
                    Action(MhIcons.Play, "Play") { vm.options.value = null; vm.playTrack(t) }
                    Action(MhIcons.AddToQueue, "Add to queue") { vm.addToQueue(t) }
                }
                Action(if (fav) MhIcons.Star else MhIcons.StarOutline, if (fav) "Favorited" else "Favorite",
                    tint = if (fav) Neon else null) { vm.favoriteTrack(req, opts) }
                if (t.artist.isNotEmpty()) Action(androidx.compose.material.icons.Icons.Filled.Person, "Go to artist") { vm.openArtist(t.artist) }
            }
            if (!fav && libUri == null) Hint("★ Favorite downloads it with the options below and adds it to Favorites.")

            Text("DOWNLOAD OPTIONS", color = Neon, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 18.dp))
            Label("Save to")
            Segmented(listOf("phone" to "This phone", "cloud" to if (s.hasCloud) s.cloudName.ifEmpty { "Cloud" } else "Cloud (not set up)"),
                if (toCloud) "cloud" else "phone", enabled = { it == "phone" || s.hasCloud }) { toCloud = it == "cloud" }

            Label("Format")
            AUDIO_FORMATS.chunked(3).forEachIndexed { i, row ->
                Column(Modifier.padding(top = if (i == 0) 0.dp else 6.dp)) {
                    Segmented(row.map { it.key to it.key.uppercase() }, format) { format = it }
                }
            }
            Hint(fmt.label)

            Label(if (fmt.lossy) "Quality (kbps)" else "Quality: lossless – no setting needed")
            Segmented(BITRATES.map { it to it }, bitrate, enabled = { fmt.lossy }) { bitrate = it }

            Label("Folder")
            SuggestField("Category", category, cats.keys.toList(), {
                if (it != category && cats.containsKey(it)) sub = cats[it]?.firstOrNull() ?: "General"
                category = it
            })
            SuggestField("Subcategory", sub, cats[category]?.toList() ?: listOf("General"), { sub = it },
                Modifier.padding(top = 8.dp))

            val name = "${safeName(t.display)}.${fmt.ext}"
            val where = if (toCloud) listOf(s.cloudName.ifEmpty { "Cloud" }, s.cloudSubfolder,
                    safeName(category.ifBlank { "Other" }), safeName(sub.ifBlank { "Uncategorized" }))
                    .filter { it.isNotEmpty() }.joinToString("/") + "/"
                else PhoneLibrary.relPath(category.ifBlank { "Other" }, sub.ifBlank { "Uncategorized" })
            Hint("Will be saved as:  $where$name")
            if (req.tempMediaId != null) Hint(
                if (vm.downloads.canReuse(req.tempMediaId, opts)) "Uses the copy that's already downloaded – no waiting."
                else "Downloads again in the format/quality you picked.")

            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End) {
                TextButton({ vm.options.value = null }) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button({ vm.downloadWith(req, opts) }) {
                    Icon(MhIcons.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Download")
                }
            }
        }
    }
}

@Composable
private fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String,
                   tint: androidx.compose.ui.graphics.Color? = null, onClick: () -> Unit) {
    androidx.compose.material3.AssistChip(onClick = onClick, label = { Text(label) },
        leadingIcon = { Icon(icon, null, Modifier.size(18.dp), tint = tint ?: androidx.compose.material3.LocalContentColor.current) })
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.labelLarge,
    modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))

@Composable
private fun Hint(text: String) = Text(text, color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall,
    modifier = Modifier.padding(top = 6.dp))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Segmented(options: List<Pair<String, String>>, selected: String, enabled: (String) -> Boolean = { true },
                      onSelect: (String) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (key, label) ->
            SegmentedButton(selected = selected == key, onClick = { onSelect(key) }, enabled = enabled(key),
                shape = SegmentedButtonDefaults.itemShape(i, options.size)) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** "Downloading …" strip above the player while option downloads run in the background. */
@Composable
fun DownloadsBar(vm: AppViewModel) {
    val jobs by vm.downloads.jobs.collectAsStateWithLifecycle()
    val j = jobs.firstOrNull() ?: return
    Column(Modifier.fillMaxWidth().background(LocalExtra.current.bar)) {
        androidx.compose.material3.LinearProgressIndicator(progress = { j.progress },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 0.dp).clip(RoundedCornerShape(0.dp)),
            color = Neon, drawStopIndicator = {}, gapSize = 0.dp)
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(MhIcons.Download, null, tint = Neon, modifier = Modifier.size(18.dp))
            Text(if (jobs.size > 1) "Downloading ${jobs.size} songs – “${j.title}” ${j.status}"
                 else "Downloading “${j.title}” – ${j.status}",
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
            TextButton({ vm.downloads.cancel(j.id) }) { Text("Cancel") }
        }
    }
}
