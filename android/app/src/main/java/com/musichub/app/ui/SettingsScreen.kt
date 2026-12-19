package com.musichub.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musichub.app.BuildConfigInfo
import com.musichub.app.data.AUDIO_FORMATS
import com.musichub.app.data.BITRATES
import com.musichub.app.data.Engine
import com.musichub.app.data.TempStore
import com.musichub.app.data.audioFormat
import com.musichub.app.data.estimatedSongMb
import com.musichub.app.ui.theme.LocalExtra
import com.musichub.app.ui.theme.MhIcons

@Composable
private fun Section(title: String, content: @Composable () -> Unit) = MhCard {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
    content()
}

@Composable
private fun Hint(text: String) = Text(text, color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall,
    modifier = Modifier.padding(top = 6.dp))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Segments(options: List<Pair<String, String>>, selected: String, enabled: Boolean = true, onSelect: (String) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (key, label) ->
            SegmentedButton(selected = selected == key, onClick = { onSelect(key) }, enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label, maxLines = 1) }
        }
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.flow.collectAsStateWithLifecycle()
    val engineStatus by Engine.status.collectAsStateWithLifecycle()
    val engineVersion by Engine.version.collectAsStateWithLifecycle()
    val engineNote by Engine.note.collectAsStateWithLifecycle()
    var updating by remember { mutableStateOf(false) }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            ctx.contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (_: SecurityException) { }
        val folder = DocumentFile.fromTreeUri(ctx, uri)?.name ?: "Folder"
        val provider = uri.authority?.let { a ->
            ctx.packageManager.resolveContentProvider(a, 0)?.loadLabel(ctx.packageManager)?.toString()
        }
        val label = if (provider != null && provider != folder) "$provider › $folder" else folder
        vm.settings.update { it.copy(cloudTree = uri.toString(), cloudName = label) }
        vm.rescan()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp))

        Section("Phone folder") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(MhIcons.Phone, null); Text("Music/MusicHub", Modifier.padding(start = 10.dp))
            }
            Hint("Songs are filed as Music/MusicHub/Category/Subcategory, so every music app on your phone can play them.")
        }

        Section("Cloud folder") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(MhIcons.Cloud, null)
                Text(if (s.hasCloud) s.cloudName else "Not set up", Modifier.padding(start = 10.dp).weight(1f))
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ pickFolder.launch(null) }) { Text(if (s.hasCloud) "Change folder" else "Choose folder") }
                if (s.hasCloud) OutlinedButton({
                    runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(s.cloudTree),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                    vm.settings.update { it.copy(cloudTree = "", cloudName = "") }; vm.rescan()
                }) { Text("Remove") }
            }
            var sub by remember(s.cloudSubfolder) { mutableStateOf(s.cloudSubfolder) }
            OutlinedTextField(sub, { sub = it; vm.settings.update { v -> v.copy(cloudSubfolder = it.trim()) } },
                label = { Text("Subfolder inside it") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Hint("Pick a folder from any app that offers folders here (OneDrive, Nextcloud, Dropbox-sync apps, an SD card…). " +
                 "Google Drive's app doesn't share folders with other apps — use “Upload / share” after a download, " +
                 "or a sync app such as Autosync pointed at Music/MusicHub.")
        }

        Section("Quick download saves to") {
            Segments(listOf("ask" to "Ask", "phone" to "Phone", "cloud" to "Cloud"), s.defaultDestination) { d ->
                vm.settings.update { it.copy(defaultDestination = d) }
            }
            Hint(if (!s.hasCloud) "No cloud folder yet, so songs are kept on the phone."
                 else "Where Quick download keeps a song: your phone's Music/MusicHub or your cloud MusicHub folder.")
        }

        Section("Download format") {
            Hint("Used for every song you play (temp folder) and keep.")
            AUDIO_FORMATS.chunked(3).forEachIndexed { i, row ->
                Column(Modifier.padding(top = if (i == 0) 0.dp else 6.dp)) {
                    Segments(row.map { it.key to it.key.uppercase() }, s.defaultFormat) { f ->
                        vm.settings.update { it.copy(defaultFormat = f) }
                    }
                }
            }
            Hint(audioFormat(s.defaultFormat).label)
            Text("Quality (kbps)", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            Segments(BITRATES.map { it to it }, s.defaultBitrate, enabled = audioFormat(s.defaultFormat).lossy) { b ->
                vm.settings.update { it.copy(defaultBitrate = b) }
            }
        }

        Section("Temp folder") {
            Text("Songs you tap (and the radio's picks) download here first, in your default format, " +
                 "then play. Tap Quick download in the player to keep one in your MusicHub folder.")
            Text("Store temp songs on", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            Segments(listOf("phone" to "Phone", "cloud" to "Cloud folder"), if (TempStore.useCloud(s)) "cloud" else "phone",
                enabled = true) { loc ->
                if (loc == "cloud" && !s.hasCloud) vm.messages.tryEmit("Choose a cloud folder above first.")
                else vm.settings.update { it.copy(tempLocation = loc) }
            }
            Hint(if (TempStore.useCloud(s)) "In “${TempStore.CLOUD_FOLDER}” next to your MusicHub folder in ${s.cloudName}."
                 else "In MusicHub's own app storage (other music apps don't list it).")
            Text("Songs downloaded ahead", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            Segments((1..5).map { "$it" to "$it" }, "${s.radioAhead}") { n ->
                vm.settings.update { it.copy(radioAhead = n.toInt()) }
                vm.radio.aheadChanged()
            }
            val mb = estimatedSongMb(s.defaultFormat, s.defaultBitrate)
            Hint("The radio keeps this many songs ready after the one playing. More means you can skip quickly " +
                 "without waiting, but uses more space: about ${mb * s.radioAhead} MB " +
                 "(~$mb MB a song in ${s.defaultFormat.uppercase()}).")
            var stats by remember { mutableStateOf(vm.tempStats()) }
            var clearing by remember { mutableStateOf(false) }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("On the phone now: ${stats.first} song${if (stats.first == 1) "" else "s"}, " +
                     "%.1f MB".format(stats.second / 1_048_576.0), Modifier.weight(1f))
                OutlinedButton({ clearing = true; vm.clearTemp { clearing = false; stats = vm.tempStats() } }, enabled = !clearing) {
                    Text("Empty now")
                }
            }
            Hint("Emptied automatically when you stop listening (MusicHub closed and nothing playing).")
        }

        Section("Appearance") {
            Segments(listOf("dark" to "Dark", "light" to "Light", "system" to "System"), s.theme) { t ->
                vm.settings.update { it.copy(theme = t) }
            }
        }

        Section("Download engine") {
            Text("yt-dlp ${engineVersion.ifEmpty { "…" }}  •  " + when (engineStatus) {
                Engine.Status.STARTING -> "starting"; Engine.Status.UPDATING -> "updating"
                Engine.Status.READY -> "ready"; Engine.Status.FAILED -> "not working"
            })
            if (engineNote.isNotEmpty()) Hint(engineNote)
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton({ updating = true; vm.updateEngine { updating = false } }, enabled = !updating) { Text("Check for updates") }
                if (updating) { Spacer(Modifier.width(12.dp)); CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
            }
            Hint("Updates automatically once a day. If downloads from a site stop working, check for updates.")
        }

        Section("About") {
            Text("MusicHub ${BuildConfigInfo.versionName(ctx)}")
            Hint("Only download music you have the right to download.")
        }
    }
}
