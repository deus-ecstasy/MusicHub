package com.musichub.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.musichub.app.data.ArtStore
import com.musichub.app.data.LibTrack
import com.musichub.app.ui.theme.Accent
import com.musichub.app.ui.theme.LocalExtra
import com.musichub.app.ui.theme.MhIcons
import com.musichub.app.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle

fun fmtTime(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}
fun fmtMs(ms: Long) = fmtTime(ms / 1000.0)

/** Neon gradient tile with a note – shown while art loads or when a song has none. */
@Composable
fun PlaceholderArt(size: Dp, corner: Dp = 10.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(corner))
        .background(Brush.linearGradient(listOf(Color(0xFF2E1F66), Accent, Neon))),
        contentAlignment = Alignment.Center) {
        Icon(MhIcons.Note, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(size * 0.45f))
    }
}

@Composable
fun RemoteArt(url: String, size: Dp, corner: Dp = 10.dp) {
    if (url.isEmpty()) { PlaceholderArt(size, corner); return }
    SubcomposeAsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(size).clip(RoundedCornerShape(corner)),
        loading = { PlaceholderArt(size, corner) }, error = { PlaceholderArt(size, corner) })
}

@Composable
fun BytesArt(bytes: ByteArray?, size: Dp, corner: Dp = 10.dp, modifier: Modifier = Modifier) {
    val bmp = remember(bytes) { bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() } }
    if (bmp == null) Box(modifier) { PlaceholderArt(size, corner) }
    else Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(RoundedCornerShape(corner)))
}

/** Cover art of a library song – phone or cloud (see ArtStore for where it comes from). */
@Composable
fun LibArt(track: LibTrack, size: Dp, corner: Dp = 8.dp) =
    TrackArt(track.uri, track.artist, track.title, track.location == "Phone", size, corner)

@Composable
fun TrackArt(uri: String, artist: String, title: String, onPhone: Boolean, size: Dp, corner: Dp = 8.dp,
             modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    // keyed on the song, so a new song starts from its own cover (or the placeholder) instead
    // of keeping the previous song's picture (produceState alone keeps its old value)
    var bmp by remember(uri, artist, title) { mutableStateOf(ArtStore.cached(artist, title)) }
    LaunchedEffect(uri, artist, title) {
        if (bmp != null || (artist.isEmpty() && title.isEmpty())) return@LaunchedEffect
        bmp = withContext(Dispatchers.IO) { ArtStore.load(ctx, uri, artist, title, onPhone) }
    }
    val b = bmp
    if (b == null) Box(modifier) { PlaceholderArt(size, corner) }
    else Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(RoundedCornerShape(corner)))
}

/**
 * One line of text that, when it's too long to fit, slowly slides back and forth to reveal
 * the whole thing (pausing at each end). Short text just sits still.
 */
@Composable
fun BouncingText(text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current,
                 color: Color = Color.Unspecified, fontWeight: FontWeight? = null) {
    val scroll = rememberScrollState()
    val pxPerSecond = with(LocalDensity.current) { 28.dp.toPx() }      // slow, readable pace
    LaunchedEffect(text, scroll.maxValue) {
        scroll.scrollTo(0)
        val distance = scroll.maxValue
        if (distance <= 0 || distance == Int.MAX_VALUE) return@LaunchedEffect   // fits, or not measured yet
        val ms = (distance / pxPerSecond * 1000).toInt().coerceAtLeast(600)
        while (true) {
            delay(1800)
            scroll.animateScrollTo(distance, tween(ms, easing = LinearEasing))
            delay(1400)
            scroll.animateScrollTo(0, tween(ms, easing = LinearEasing))
        }
    }
    Text(text, style = style, color = color, fontWeight = fontWeight, maxLines = 1, softWrap = false,
        modifier = modifier.horizontalScroll(scroll, enabled = false))
}

@Composable
fun MhCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp), color = LocalExtra.current.card, tonalElevation = 0.dp) {
        Column(Modifier.padding(18.dp), content = content)
    }
}

val STEPS = listOf("Search", "Confirm", "Save to", "Format", "Download")

@Composable
fun StepBar(current: Int) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        STEPS.forEachIndexed { i, name ->
            val color = when {
                i == current -> MaterialTheme.colorScheme.primary
                i < current -> MaterialTheme.colorScheme.onBackground
                else -> LocalExtra.current.muted
            }
            Text("${i + 1} $name", color = color, style = MaterialTheme.typography.labelLarge,
                fontWeight = if (i == current) FontWeight.Bold else FontWeight.SemiBold)
            if (i < STEPS.lastIndex) Text("›", color = LocalExtra.current.muted)
        }
    }
}

/** Text field with a dropdown of suggestions; you can also type a new value. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuggestField(label: String, value: String, options: List<String>, onChange: (String) -> Unit,
                 modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryEditable, true))
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(o) }, onClick = { onChange(o); expanded = false })
            }
        }
    }
}

@Composable
fun EmptyState(title: String, text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        PlaceholderArt(72.dp, 20.dp)
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
        Text(text, color = LocalExtra.current.muted, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 6.dp))
    }
}
