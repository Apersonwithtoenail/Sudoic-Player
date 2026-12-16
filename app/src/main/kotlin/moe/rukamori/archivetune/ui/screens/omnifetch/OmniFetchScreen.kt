/*
 * Sudoic (2026) | OmniFetch Companion Bridge Screen
 * Stream, pull & send downloads between Sudoic and Apersonwithtoenail/OmniFetch on PC.
 * SPDX-License-Identifier: GPL-3.0
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.omnifetch

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.constants.OmniFetchAudioFormatKey
import moe.rukamori.archivetune.constants.OmniFetchServerUrlKey
import moe.rukamori.archivetune.omnifetch.OmniFetchClient
import moe.rukamori.archivetune.omnifetch.OmniFetchHealth
import moe.rukamori.archivetune.omnifetch.OmniFetchLibraryItem
import moe.rukamori.archivetune.omnifetch.OmniFetchSearchResult
import moe.rukamori.archivetune.omnifetch.OmniFetchTaskStatus
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.ui.main.LocalDatabase
import moe.rukamori.archivetune.ui.main.LocalPlayerConnection
import moe.rukamori.archivetune.ui.screens.settings.components.YumaSettingsScaffold
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberPreference

private val OMNIFETCH_FORMATS =
    listOf(
        "original" to "Original",
        "flac" to "FLAC",
        "mp3" to "MP3",
        "m4a" to "M4A",
    )

@Composable
fun OmniFetchScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playerConnection = LocalPlayerConnection.current
    val database = LocalDatabase.current

    val (savedUrl, setSavedUrl) = rememberPreference(OmniFetchServerUrlKey, defaultValue = "")
    val (selectedFormat, setSelectedFormat) = rememberPreference(OmniFetchAudioFormatKey, defaultValue = "original")

    var urlInput by rememberSaveable { mutableStateOf(savedUrl) }
    LaunchedEffect(savedUrl) {
        if (urlInput.isBlank() && savedUrl.isNotBlank()) urlInput = savedUrl
    }

    var health by remember { mutableStateOf<OmniFetchHealth?>(null) }
    var isChecking by remember { mutableStateOf(false) }
    var isScanningLan by remember { mutableStateOf(false) }
    var connectionError by remember { mutableStateOf<String?>(null) }

    var libraryItems by remember { mutableStateOf<List<OmniFetchLibraryItem>>(emptyList()) }
    var isLoadingLibrary by remember { mutableStateOf(false) }

    var queryOrUrl by rememberSaveable { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<OmniFetchSearchResult>>(emptyList()) }
    var activeTask by remember { mutableStateOf<OmniFetchTaskStatus?>(null) }
    var pullingFilename by remember { mutableStateOf<String?>(null) }

    fun connectAndRefresh(targetUrl: String) {
        val normalized = OmniFetchClient.normalizeBaseUrl(targetUrl)
        if (normalized.isBlank()) {
            connectionError = "Enter your PC's OmniFetch IP (e.g. 192.168.1.10:8080) or tap Auto-Scan"
            return
        }
        urlInput = normalized
        setSavedUrl(normalized)
        scope.launch {
            isChecking = true
            connectionError = null
            val h = OmniFetchClient.checkHealth(normalized)
            health = h
            isChecking = false
            if (h == null) {
                connectionError = "Could not reach OmniFetch at $normalized — make sure OmniFetch is running on PC (without --local-only)."
                libraryItems = emptyList()
            } else {
                isLoadingLibrary = true
                libraryItems = OmniFetchClient.fetchLibrary(normalized)
                isLoadingLibrary = false
            }
        }
    }

    fun triggerPcDownload(
        url: String,
        title: String? = null,
        artist: String? = null,
        thumbnail: String? = null,
        durationSec: Int = 0,
    ) {
        val base = OmniFetchClient.normalizeBaseUrl(urlInput.ifBlank { savedUrl })
        if (base.isBlank()) {
            Toast.makeText(context, "Connect to OmniFetch server first", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val startRes =
                OmniFetchClient.startDownload(
                    baseUrl = base,
                    url = url,
                    audioFormat = selectedFormat,
                    title = title,
                    artist = artist,
                    thumbnailUrl = thumbnail,
                    durationSec = durationSec,
                )
            startRes.onFailure { err ->
                Toast.makeText(context, "OmniFetch: ${err.message}", Toast.LENGTH_SHORT).show()
            }.onSuccess { taskId ->
                activeTask = OmniFetchTaskStatus(taskId, "running", 5, "Queued on PC…", "")
                while (true) {
                    delay(1_100L)
                    val st = OmniFetchClient.pollTask(base, taskId) ?: break
                    activeTask = st
                    if (st.status == "done" || st.status == "completed" || st.status == "error") {
                        if (st.status != "error") {
                            Toast.makeText(context, "Saved on OmniFetch PC: ${st.filename.ifBlank { title.orEmpty() }}", Toast.LENGTH_SHORT).show()
                            libraryItems = OmniFetchClient.fetchLibrary(base)
                        } else {
                            Toast.makeText(context, "OmniFetch error: ${st.error ?: st.stage}", Toast.LENGTH_LONG).show()
                        }
                        break
                    }
                }
            }
        }
    }

    LaunchedEffect(savedUrl) {
        if (savedUrl.isNotBlank() && health == null && !isChecking) {
            connectAndRefresh(savedUrl)
        }
    }

    YumaSettingsScaffold(
        title = { Text("OmniFetch Companion") },
        onBackClick = navController::navigateUp,
        onBackLongClick = navController::backToMain,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Server Connection Card
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "PC OmniFetch Server",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text =
                                    health?.let {
                                        "Connected • OmniFetch v${it.version} (yt-dlp + FFmpeg)"
                                    } ?: "Connect over Wi-Fi or Tailscale to stream, pull & download from 1,000+ sites",
                                style = MaterialTheme.typography.bodySmall,
                                color =
                                    if (health != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                            )
                        }
                        if (isChecking || isScanningLan) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        }
                    }

                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        label = { Text("Server URL (Wi-Fi or Tailscale)") },
                        placeholder = { Text("http://192.168.1.10:8080") },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        FilledTonalButton(
                            onClick = { connectAndRefresh(urlInput) },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (health != null) "Refresh" else "Connect")
                        }
                        OutlinedButton(
                            onClick = {
                                if (isScanningLan) return@OutlinedButton
                                scope.launch {
                                    isScanningLan = true
                                    connectionError = null
                                    val found = OmniFetchClient.autoDiscoverOnLan()
                                    isScanningLan = false
                                    if (found != null) {
                                        Toast.makeText(context, "Found OmniFetch at $found", Toast.LENGTH_SHORT).show()
                                        connectAndRefresh(found)
                                    } else {
                                        connectionError = "No OmniFetch server found on local Wi-Fi :8080. Start OmniFetch on PC or type its Tailscale/LAN IP."
                                    }
                                }
                            },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Auto-Scan")
                        }
                    }

                    connectionError?.let { err ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
            }

            // 2. Fetch Any URL or Search via OmniFetch (1,000+ sites)
            if (health != null) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Fetch Any URL or Song on PC",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Paste a YouTube, SoundCloud, Bandcamp, or Instagram link — or search a song to download with 600×600 cover art & synced .lrc",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        OutlinedTextField(
                            value = queryOrUrl,
                            onValueChange = { queryOrUrl = it },
                            singleLine = true,
                            placeholder = { Text("Song name or https://…") },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OMNIFETCH_FORMATS.forEach { (key, label) ->
                                FilterChip(
                                    selected = selectedFormat == key,
                                    onClick = { setSelectedFormat(key) },
                                    label = { Text(label) },
                                    colors =
                                        FilterChipDefaults.filterChipColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        ),
                                    border = null,
                                )
                            }
                        }

                        val isDirectUrl =
                            queryOrUrl.trim().startsWith("http://", ignoreCase = true) ||
                                queryOrUrl.trim().startsWith("https://", ignoreCase = true)

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (isDirectUrl) {
                                FilledTonalButton(
                                    onClick = { triggerPcDownload(queryOrUrl.trim()) },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Fetch Link on PC")
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = {
                                        val q = queryOrUrl.trim()
                                        if (q.isBlank()) return@FilledTonalButton
                                        val base = OmniFetchClient.normalizeBaseUrl(urlInput)
                                        scope.launch {
                                            isSearching = true
                                            val res = OmniFetchClient.search(base, q)
                                            isSearching = false
                                            res.onSuccess { searchResults = it }
                                                .onFailure { Toast.makeText(context, it.message ?: "Search failed", Toast.LENGTH_SHORT).show() }
                                        }
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (isSearching) {
                                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                    } else {
                                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("Search Masters")
                                }
                            }
                        }

                        // Active download job progress
                        activeTask?.let { task ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = task.stage,
                                            style = MaterialTheme.typography.labelLarge,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${task.progress.coerceIn(0, 100)}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { (task.progress / 100f).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().clip(CircleShape),
                                    )
                                }
                            }
                        }

                        // Ranked Search Results
                        if (searchResults.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                searchResults.take(6).forEach { result ->
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            AsyncImage(
                                                model = result.thumbnail.takeIf { it.isNotBlank() },
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier =
                                                    Modifier
                                                        .size(44.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = result.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text =
                                                        buildString {
                                                            append(result.uploader)
                                                            if (result.duration.isNotBlank()) append(" • ${result.duration}")
                                                            if (result.badge.isNotBlank()) append(" • ${result.badge}")
                                                        },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color =
                                                        if (result.isOfficial) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    triggerPcDownload(
                                                        url = result.url,
                                                        title = result.title,
                                                        artist = result.uploader,
                                                        thumbnail = result.thumbnail,
                                                        durationSec = result.durationSec,
                                                    )
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CloudDownload,
                                                    contentDescription = "Download on PC",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. OmniFetch PC Library (Stream in Sudoic or Pull to Moto G13)
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "OmniFetch PC Library (${libraryItems.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Tap a track to stream with Sudoic's DSP & Living Blur, or pull to Music/Sudoic/OmniFetch/",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (isLoadingLibrary) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            }
                        }

                        if (libraryItems.isEmpty() && !isLoadingLibrary) {
                            Text(
                                text = "No audio files in your PC OmniFetch folder yet. Search or fetch a link above!",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val base = OmniFetchClient.normalizeBaseUrl(urlInput)
                            val mediaItems = remember(libraryItems, base) { libraryItems.map { it.toMediaItem(base) } }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                libraryItems.forEachIndexed { idx, item ->
                                    val isPulling = pullingFilename == item.filename
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(16.dp))
                                                .clickable {
                                                    if (playerConnection == null) {
                                                        Toast.makeText(context, "Player not ready yet", Toast.LENGTH_SHORT).show()
                                                        return@clickable
                                                    }
                                                    // Pre-load synced .lrc from OmniFetch into Room so Glowing Lyrics appear immediately
                                                    if (item.hasLyrics) {
                                                        scope.launch(Dispatchers.IO) {
                                                            val lrc = OmniFetchClient.fetchLyricsText(base, item)
                                                            if (!lrc.isNullOrBlank()) {
                                                                database.query {
                                                                    insertLyricsIfAbsent(
                                                                        id = item.mediaId,
                                                                        lyrics = lrc,
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                    playerConnection.playQueue(
                                                        ListQueue(
                                                            title = "OmniFetch Library",
                                                            items = mediaItems,
                                                            startIndex = idx,
                                                        ),
                                                    )
                                                },
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .size(48.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                val cover = item.resolvedCoverUrl(base)
                                                if (cover != null) {
                                                    AsyncImage(
                                                        model = cover,
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.size(48.dp),
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Rounded.MusicNote,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = item.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text =
                                                        buildString {
                                                            append(item.artist)
                                                            append(" • ")
                                                            append(item.ext)
                                                            if (item.sizeText.isNotBlank()) append(" (${item.sizeText})")
                                                            if (item.hasLyrics) append(" • LRC")
                                                        },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    if (isPulling) return@IconButton
                                                    scope.launch {
                                                        pullingFilename = item.filename
                                                        val res = OmniFetchClient.pullTrackToPhone(context, base, item)
                                                        pullingFilename = null
                                                        res.onSuccess { savedName ->
                                                            Toast.makeText(
                                                                context,
                                                                "Saved to Music/Sudoic/OmniFetch/$savedName",
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        }.onFailure { err ->
                                                            Toast.makeText(
                                                                context,
                                                                "Pull failed: ${err.message}",
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        }
                                                    }
                                                },
                                            ) {
                                                if (isPulling) {
                                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Download,
                                                        contentDescription = "Save to phone",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                    )
                                                }
                                            }
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = "Stream",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}
