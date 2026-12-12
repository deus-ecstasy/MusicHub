package com.musichub.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musichub.app.core.Track
import com.musichub.app.data.Engine
import com.musichub.app.ui.theme.Accent
import com.musichub.app.ui.theme.LocalExtra
import com.musichub.app.ui.theme.MhIcons
import com.musichub.app.ui.theme.Neon

@Composable
fun SearchScreen(vm: AppViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(ui.query) { if (ui.query.isNotEmpty()) text = ui.query }
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current
    fun go() { focus.clearFocus(); vm.startSearch(text) }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = text, onValueChange = { text = it }, singleLine = true,
            placeholder = { Text("Song, artist, or paste a link") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (text.isNotEmpty()) IconButton({ text = ""; vm.clearSearch() }) { Icon(Icons.Filled.Clear, "Clear") }
                else IconButton({ clipboard.getText()?.text?.trim()?.let { if (it.isNotEmpty()) { text = it; go() } } }) {
                    Icon(MhIcons.Link, "Paste link")
                }
            },
            shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { go() }),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = LocalExtra.current.card,
                focusedContainerColor = LocalExtra.current.card, unfocusedBorderColor = Color.Transparent),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        )
        Box(Modifier.weight(1f)) {
            when (val state = ui.state) {
                SearchState.Welcome -> Welcome(vm)
                is SearchState.Loading -> Scroll { MhCard {
                    Text(state.text, style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(4.dp)))
                } }
                is SearchState.Message -> Scroll { MhCard {
                    Text(state.title, style = MaterialTheme.typography.titleLarge)
                    Text(state.text, color = LocalExtra.current.muted, modifier = Modifier.padding(top = 4.dp))
                } }
                SearchState.Results -> Results(vm, ui)
            }
        }
    }
}

@Composable
private fun Scroll(content: @Composable () -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) { content() }

@Composable
private fun Welcome(vm: AppViewModel) = Scroll {
    val status by Engine.status.collectAsStateWithLifecycle()
    val recent by vm.history.searches.collectAsStateWithLifecycle()
    if (recent.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Recent searches", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            androidx.compose.material3.TextButton(vm.history::clearSearches) { Text("Clear all") }
        }
        recent.take(10).forEach { q ->
            Row(Modifier.fillMaxWidth().clickable { vm.startSearch(q) }.padding(start = 20.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(MhIcons.History, null, tint = LocalExtra.current.muted, modifier = Modifier.size(20.dp))
                Text(q, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
                IconButton({ vm.history.removeSearch(q) }) { Icon(Icons.Filled.Clear, "Remove “$q”", tint = LocalExtra.current.muted) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    MhCard {
        Text("How it works", style = MaterialTheme.typography.titleLarge)
        listOf("Search by name, or paste or share a link from YouTube, Spotify, SoundCloud…",
            "Tap a song and it starts playing – no extra steps.",
            "More songs in the same mood keep coming, picked from what you play and skip.",
            "Like one? Tap Quick download in the player to keep it in your MusicHub folder.",
            "Kept songs are filed automatically, e.g. Pop › K-Pop.").forEachIndexed { i, s ->
            Row(Modifier.padding(top = 10.dp)) {
                Box(Modifier.size(24.dp).clip(RoundedCornerShape(12.dp)).background(Accent), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Text(s, color = LocalExtra.current.muted, modifier = Modifier.padding(start = 12.dp))
            }
        }
        Text("Only download music you have the right to download.", style = MaterialTheme.typography.bodySmall,
            color = LocalExtra.current.muted, modifier = Modifier.padding(top = 16.dp))
    }
    if (status == Engine.Status.STARTING || status == Engine.Status.UPDATING) MhCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(if (status == Engine.Status.STARTING) "Setting up the download engine (first launch takes a moment)…"
                 else "Updating the download engine…", color = LocalExtra.current.muted, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
fun ExplicitBadge() {
    Box(Modifier.padding(start = 6.dp).clip(RoundedCornerShape(3.dp)).background(LocalExtra.current.muted)
        .padding(horizontal = 4.dp)) {
        Text("E", color = MaterialTheme.colorScheme.background, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Results(vm: AppViewModel, ui: SearchUi) {
    val radio by vm.radio.ui.collectAsStateWithLifecycle()
    val player by vm.player.state.collectAsStateWithLifecycle()
    val results = ui.results
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("Results for “${ui.query}”", style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text("  ${results.size} songs", color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall)
                }
                Text("Tap a song to play it · hold it for download options.", color = LocalExtra.current.muted,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        itemsIndexed(results.take(ui.shown)) { i, t ->
            val status = vm.rowStatus(t, radio.loading, player.mediaId)
            val from = "Search › “${ui.query}”"
            if (i == 0 && ui.topMatch) TopResult(t, status, { vm.playTrack(t, from) }, { vm.openOptions(t) })
            else ResultRow(i, t, status, onPlay = { vm.playTrack(t, from) }, onLongPress = { vm.openOptions(t) })
        }
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val remaining = results.size - ui.shown
                if (remaining > 0) OutlinedButton(vm::showMore) { Text("Show more ($remaining)") }
                if (results.none { it.source == "YouTube" }) OutlinedButton(vm::addYoutube) { Text("Also search YouTube") }
            }
            if (ui.ytStatus.isNotEmpty()) Text(ui.ytStatus, color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** An exact match for what you typed: shown big, first. */
@Composable
private fun TopResult(t: Track, status: RowStatus, onPlay: () -> Unit, onLongPress: () -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), color = LocalExtra.current.card,
        border = BorderStroke(1.dp, Accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp)).tapOrHold(onPlay, onLongPress)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            RemoteArt(t.artworkUrl.ifEmpty { t.thumbUrl }, 84.dp, 12.dp)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text("TOP RESULT", color = Neon, style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    if (t.hasExplicitLyrics) ExplicitBadge()
                }
                Text(listOf(t.artist, t.album, t.year).filter { it.isNotEmpty() }.joinToString("  •  "),
                    color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            PlayStatus(status, onPlay, big = true)
        }
    }
}

@Composable
private fun PlayStatus(status: RowStatus, onPlay: () -> Unit, big: Boolean = false) {
    when (status) {
        RowStatus.Loading -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
        RowStatus.Playing -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(MhIcons.Volume, "Playing", tint = Accent)
        }
        RowStatus.Idle -> if (big) Button(onPlay, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) {
            Icon(MhIcons.Play, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Play")
        } else FilledTonalIconButton(onClick = onPlay) { Icon(MhIcons.Play, "Play") }
    }
}

/** Tap → [onClick]; hold → [onLongPress] with a little vibration. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.tapOrHold(onClick: () -> Unit, onLongPress: (() -> Unit)?): Modifier {
    val haptics = LocalHapticFeedback.current
    return combinedClickable(onClick = onClick,
        onLongClick = onLongPress?.let { { haptics.performHapticFeedback(HapticFeedbackType.LongPress); it() } })
}

/** A song row on Search and Home: tap to play it right away, hold for download options. */
@Composable
fun ResultRow(i: Int, t: Track, status: RowStatus, onPlay: () -> Unit, showNumber: Boolean = true,
              onLongPress: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().tapOrHold(onPlay, onLongPress).padding(horizontal = if (showNumber) 12.dp else 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (showNumber) Text("${i + 1}", color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.width(28.dp), maxLines = 1)
        RemoteArt(t.thumbUrl.ifEmpty { t.artworkUrl }, 52.dp, 8.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                    color = if (status == RowStatus.Playing) Accent else MaterialTheme.colorScheme.onSurface)
                if (t.hasExplicitLyrics) ExplicitBadge()
            }
            val sub = listOf(t.artist, t.album, t.year, if (t.duration > 0) fmtTime(t.duration) else "",
                if (t.source == "YouTube") "YouTube" else "").filter { it.isNotEmpty() }.joinToString("  •  ")
            Text(sub, color = LocalExtra.current.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        PlayStatus(status, onPlay)
    }
}
