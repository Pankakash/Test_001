package com.adfree.music.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.adfree.music.data.SourceMode
import com.adfree.music.data.Track
import com.adfree.music.data.extractVideoId

class MainActivity : ComponentActivity() {
    private val vm: PlayerViewModel by viewModels()

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (savedInstanceState == null) handleShare(intent)
        setContent { AppTheme { MusicApp(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        extractVideoId(text)?.let(vm::playById)
    }
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val accent = Color(0xFFE53935)
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = accent, secondary = accent)
    } else {
        lightColorScheme(primary = accent, secondary = accent)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MusicApp(vm: PlayerViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showSettings by remember { mutableStateOf(false) }
    var showPlayer by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it, withDismissAction = true) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AdFree Music", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        bottomBar = {
            state.nowPlaying?.let { np ->
                MiniPlayer(np, onClick = { showPlayer = true }, onToggle = vm::togglePlay, onNext = vm::next)
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SearchBox(state.query, vm::onQueryChange, vm::search)
            if (state.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.results.isEmpty() && !state.searching) {
                EmptyHint()
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(state.results, key = { it.videoId }) { track ->
                        TrackRow(track, onClick = { vm.play(track) }, onQueue = { vm.enqueue(track) })
                    }
                }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            mode = state.sourceMode,
            sponsorBlock = state.sponsorBlock,
            onMode = vm::setSourceMode,
            onSponsorBlock = vm::setSponsorBlock,
            onDismiss = { showSettings = false },
        )
    }

    val np = state.nowPlaying
    if (showPlayer && np != null) {
        ModalBottomSheet(onDismissRequest = { showPlayer = false }) {
            FullPlayer(np, vm)
        }
    }
}

@Composable
private fun SearchBox(query: String, onChange: (String) -> Unit, onSearch: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        placeholder = { Text("Search songs or paste a YouTube link") },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) { Icon(Icons.Default.Clear, "Clear") }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            keyboard?.hide()
            onSearch()
        }),
    )
}

@Composable
private fun EmptyHint() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Default.MusicNote, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text("Search YouTube Music", style = MaterialTheme.typography.titleMedium)
        Text(
            "Audio streams play directly, with no ads. Sponsor segments are skipped.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TrackRow(track: Track, onClick: () -> Unit, onQueue: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(track.thumbnailUrl, 52)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(
                listOf(track.artist, formatDuration(track.durationSec * 1000)).filter { it.isNotEmpty() }
                    .joinToString(" • "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onQueue) {
            Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Add to queue")
        }
    }
}

@Composable
private fun Artwork(url: String?, sizeDp: Int) {
    Box(
        Modifier.size(sizeDp.dp).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (url != null) {
            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
private fun MiniPlayer(np: NowPlaying, onClick: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit) {
    Surface(tonalElevation = 6.dp) {
        Column(Modifier.navigationBarsPadding()) {
            LinearProgressIndicator(
                progress = { if (np.durationMs > 0) np.positionMs.toFloat() / np.durationMs else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(np.artworkUrl, 44)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(np.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text(np.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                PlayPauseButton(np, onToggle)
                IconButton(onClick = onNext, enabled = np.hasNext) { Icon(Icons.Default.SkipNext, "Next") }
            }
        }
    }
}

@Composable
private fun PlayPauseButton(np: NowPlaying, onToggle: () -> Unit, size: Int = 40) {
    if (np.isBuffering) {
        CircularProgressIndicator(Modifier.padding(8.dp).size((size - 16).dp), strokeWidth = 2.dp)
    } else {
        IconButton(onClick = onToggle, modifier = Modifier.size(size.dp)) {
            Icon(
                if (np.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (np.isPlaying) "Pause" else "Play",
                modifier = Modifier.size((size * 0.7).dp),
            )
        }
    }
}

@Composable
private fun FullPlayer(np: NowPlaying, vm: PlayerViewModel) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.MusicNote, null, Modifier.size(96.dp))
                np.artworkUrl?.let {
                    AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(np.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(np.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Spacer(Modifier.height(12.dp))
        val fraction = dragging ?: if (np.durationMs > 0) np.positionMs.toFloat() / np.durationMs else 0f
        Slider(
            value = fraction.coerceIn(0f, 1f),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { vm.seekTo((it * np.durationMs).toLong()) }
                dragging = null
            },
            enabled = np.durationMs > 0,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDuration((fraction * np.durationMs).toLong()), style = MaterialTheme.typography.bodySmall)
            Text(formatDuration(np.durationMs), style = MaterialTheme.typography.bodySmall)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.previous() }) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(36.dp)) }
            PlayPauseButton(np, vm::togglePlay, size = 72)
            IconButton(onClick = { vm.next() }, enabled = np.hasNext) {
                Icon(Icons.Default.SkipNext, "Next", Modifier.size(36.dp))
            }
        }
    }
}

@Composable
private fun SettingsDialog(
    mode: SourceMode,
    sponsorBlock: Boolean,
    onMode: (SourceMode) -> Unit,
    onSponsorBlock: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Settings") },
        text = {
            Column {
                Text("Stream source", style = MaterialTheme.typography.labelLarge)
                SourceMode.entries.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = m == mode, onClick = { onMode(m) })
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = m == mode, onClick = { onMode(m) })
                        Text(m.label)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Skip sponsor segments")
                        Text(
                            "Uses SponsorBlock to skip in-video promos and non-music parts",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = sponsorBlock, onCheckedChange = onSponsorBlock)
                }
            }
        },
    )
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0) return ""
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
