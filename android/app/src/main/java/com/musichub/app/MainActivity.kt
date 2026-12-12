package com.musichub.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import com.musichub.app.ui.HomeScreen
import com.musichub.app.ui.Overlay
import com.musichub.app.ui.QueueScreen
import com.musichub.app.ui.ArtistScreen
import androidx.compose.runtime.key
import com.musichub.app.ui.DownloadOptionsSheet
import com.musichub.app.ui.DownloadsBar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musichub.app.data.Engine
import com.musichub.app.data.Graph
import com.musichub.app.data.TempStore
import kotlinx.coroutines.launch
import com.musichub.app.ui.AppViewModel
import com.musichub.app.ui.LibraryScreen
import com.musichub.app.ui.MiniPlayer
import com.musichub.app.ui.PlaylistsScreen
import com.musichub.app.ui.SearchScreen
import com.musichub.app.ui.SettingsScreen
import com.musichub.app.ui.Tab
import com.musichub.app.ui.theme.LocalExtra
import com.musichub.app.ui.theme.MhIcons
import com.musichub.app.ui.theme.MusicHubTheme
import com.musichub.app.ui.theme.SunsetBrush
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class MusicHubApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        Graph.init(this, appScope)
        Engine.start(this, appScope)   // unpack / update yt-dlp + ffmpeg in the background
        // a fresh start means you'd stopped listening: empty the temp folder left from last time
        appScope.launch(Dispatchers.IO) { runCatching { TempStore.clear(this@MusicHubApplication, Graph.settings.value) } }
    }
}

object BuildConfigInfo {
    fun versionName(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
}

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            val s by vm.settings.flow.collectAsStateWithLifecycle()
            MusicHubTheme(s.theme) { AppRoot(vm) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** "Share" a link from YouTube, Spotify, a browser… to MusicHub → search it. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND || intent.type?.startsWith("text/") != true) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        if (text.isEmpty()) return
        vm.startSearch(Regex("""https?://\S+""").find(text)?.value ?: text)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: AppViewModel) {
    val tab by vm.tab.collectAsStateWithLifecycle()
    val approval by vm.approval.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var pending by remember { mutableStateOf<com.musichub.app.ui.Approval?>(null) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    // system prompt: "Allow MusicHub to modify/delete this file?"
    val approve = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val a = pending; pending = null
        if (res.resultCode == Activity.RESULT_OK) a?.onApproved?.invoke()
    }
    LaunchedEffect(approval) {
        approval?.let { a ->
            vm.approval.value = null
            pending = a
            approve.launch(IntentSenderRequest.Builder(a.sender).build())
        }
    }

    BackHandler(enabled = tab != Tab.Home) { vm.tab.value = Tab.Home }

    // held a song or the Quick download button: full download options
    val optionsReq by vm.options.collectAsStateWithLifecycle()
    optionsReq?.let { DownloadOptionsSheet(vm, it) }

    // Quick download with "Ask" as the save setting: phone or cloud?
    val keepChoice by vm.keepChoice.collectAsStateWithLifecycle()
    keepChoice?.let { req ->
        val s by vm.settings.flow.collectAsStateWithLifecycle()
        AlertDialog(
            onDismissRequest = { vm.keepChoice.value = null },
            title = { Text(if (req.favorite) "Save this favorite where?" else "Keep this song where?") },
            text = { Text("It's copied from the temp folder into your MusicHub folder, filed by category.") },
            confirmButton = { TextButton({ vm.keep(req.mediaId, cloud = true, favorite = req.favorite) }) { Text(s.cloudName.ifEmpty { "Cloud folder" }) } },
            dismissButton = { TextButton({ vm.keep(req.mediaId, cloud = false, favorite = req.favorite) }) { Text("This phone") } },
        )
    }

    // "MusicHub closed unexpectedly last time" – with details you can copy and send
    val ctx = LocalContext.current
    var crash by remember { mutableStateOf(CrashLog.read(ctx)) }
    crash?.let { report ->
        val clipboard = LocalClipboardManager.current
        AlertDialog(
            onDismissRequest = { CrashLog.clear(ctx); crash = null },
            title = { Text("MusicHub closed unexpectedly") },
            text = {
                Column {
                    Text("Sorry about that. Copy the details below and send them so it can be fixed.")
                    Text(report, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 10.dp).heightIn(max = 260.dp).verticalScroll(rememberScrollState()))
                }
            },
            confirmButton = {
                TextButton({ clipboard.setText(AnnotatedString(report)); vm.messages.tryEmit("Crash details copied") }) {
                    Text("Copy details")
                }
            },
            dismissButton = { TextButton({ CrashLog.clear(ctx); crash = null }) { Text("Close") } },
        )
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.logo), null, Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)))
                        Text("  MusicHub", style = TextStyle(brush = SunsetBrush, fontSize = 22.sp, fontWeight = FontWeight.Bold))
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            Column {
                DownloadsBar(vm)
                MiniPlayer(vm)
                NavigationBar(containerColor = LocalExtra.current.bar) {
                    val items = listOf(
                        Triple(Tab.Home, "Home", Icons.Filled.Home),
                        Triple(Tab.Search, "Search", Icons.Filled.Search),
                        Triple(Tab.Library, "Library", MhIcons.Library),
                        Triple(Tab.Playlists, "Playlists", MhIcons.Queue),
                        Triple(Tab.Settings, "Settings", Icons.Filled.Settings),
                    )
                    items.forEach { (t, label, icon) ->
                        NavigationBarItem(selected = tab == t, onClick = { vm.overlays.value = emptyList(); vm.tab.value = t },
                            icon = { Icon(icon, label) }, label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer))
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.Home -> HomeScreen(vm)
                Tab.Search -> SearchScreen(vm)
                Tab.Library -> LibraryScreen(vm)
                Tab.Playlists -> PlaylistsScreen(vm)
                Tab.Settings -> SettingsScreen(vm)
            }
            // queue / artist pages open on top of the current tab (player + tabs stay visible)
            val overlays by vm.overlays.collectAsStateWithLifecycle()
            when (val o = overlays.lastOrNull()) {
                Overlay.Queue -> QueueScreen(vm)
                is Overlay.Artist -> key(o) { ArtistScreen(vm, o.name) }
                null -> {}
            }
        }
    }
}
