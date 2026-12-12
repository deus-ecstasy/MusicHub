package com.musichub.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.musichub.app.core.Categorize
import com.musichub.app.data.LibTrack
import com.musichub.app.ui.theme.Danger
import com.musichub.app.ui.theme.LocalExtra
import com.musichub.app.ui.theme.MhIcons

/** Move songs to a different Category › Subcategory (same as the desktop dialog). */
@Composable
fun RecategorizeDialog(tracks: List<LibTrack>, library: List<LibTrack>, onDismiss: () -> Unit,
                       onApply: (String, String) -> Unit) {
    val cats = remember(library) {
        Categorize.allCategories().also { m -> library.forEach { m.getOrPut(it.category) { sortedSetOf() }.add(it.subcategory) } }
    }
    val first = tracks.first()
    val same = tracks.all { it.category == first.category && it.subcategory == first.subcategory }
    var cat by remember { mutableStateOf(if (same) first.category else "") }
    var sub by remember { mutableStateOf(if (same) first.subcategory else "") }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recategorize") },
        text = {
            Column {
                Text(if (tracks.size == 1) (if (first.artist.isNotEmpty()) "${first.artist} - ${first.title}" else first.title)
                     else "${tracks.size} songs", style = MaterialTheme.typography.titleMedium)
                Text("Currently in: " + if (same) "${first.category} › ${first.subcategory}" else "several categories",
                    color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall)
                SuggestField("Category", cat, cats.keys.toList(), {
                    if (it != cat && cats.containsKey(it)) sub = cats[it]?.firstOrNull() ?: "General"
                    cat = it; error = ""
                }, Modifier.padding(top = 12.dp))
                SuggestField("Subcategory", sub, cats[cat]?.toList() ?: listOf("General"), { sub = it; error = "" },
                    Modifier.padding(top = 8.dp))
                Text("Pick from the list or type a new name. The file(s) are moved to the matching folder; playlists update automatically.",
                    color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
                if (error.isNotEmpty()) Text(error, color = Danger, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button({
                if (cat.isBlank() || sub.isBlank()) error = "Please choose both a category and a subcategory."
                else { onDismiss(); onApply(cat.trim(), sub.trim()) }
            }) { Text("Move") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun AddToPlaylistDialog(names: List<String>, onDismiss: () -> Unit, onPick: (String) -> Unit, onCreate: (String) -> Unit) {
    var creating by remember { mutableStateOf(names.isEmpty()) }
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                names.forEach { n ->
                    Row(Modifier.fillMaxWidth().clickable { onDismiss(); onPick(n) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(MhIcons.Queue, null); Text(n, Modifier.padding(start = 12.dp))
                    }
                    HorizontalDivider()
                }
                if (creating) OutlinedTextField(newName, { newName = it }, label = { Text("New playlist name") },
                    singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                else TextButton({ creating = true }) { Icon(Icons.Filled.Add, null); Text("New playlist…") }
            }
        },
        confirmButton = {
            if (creating) Button({ if (newName.isNotBlank()) { onDismiss(); onCreate(newName.trim()) } }) { Text("Create & add") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun TextInputDialog(title: String, label: String, initial: String, confirm: String,
                    onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { Button({ if (text.isNotBlank()) { onDismiss(); onConfirm(text.trim()) } }) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(confirm, color = Danger) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
