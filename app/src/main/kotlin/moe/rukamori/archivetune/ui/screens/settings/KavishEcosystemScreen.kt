/*
 * Sudoic (2026) | My Apps Ecosystem Hub (Apersonwithtoenail)
 * Connects OmniFetch, SystemEQ, ListenerMerge & Kavish's Linux/Android audio suite.
 * SPDX-License-Identifier: GPL-3.0
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.settings

import android.content.Intent
import android.media.audiofx.AudioEffect
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.OmniFetchServerUrlKey
import moe.rukamori.archivetune.ui.main.LocalDatabase
import moe.rukamori.archivetune.ui.menu.EqualizerDialog
import moe.rukamori.archivetune.ui.screens.settings.components.YumaSettingsScaffold
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberPreference
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private data class EcosystemAppEntry(
    val name: String,
    val tagline: String,
    val platform: String,
    val repoUrl: String,
    val icon: ImageVector,
)

private val COMPANION_DESKTOP_APPS =
    listOf(
        EcosystemAppEntry(
            name = "Lyrical",
            tagline = "Terminal live synced lyrics for any MPRIS player via LRCLIB",
            platform = "Linux • Python",
            repoUrl = "https://github.com/Apersonwithtoenail/Lyrical",
            icon = Icons.Rounded.Lyrics,
        ),
        EcosystemAppEntry(
            name = "Wallflow",
            tagline = "Music-reactive live desktop wallpaper — cava FFT drives mpv",
            platform = "Linux • Python",
            repoUrl = "https://github.com/Apersonwithtoenail/wallflow",
            icon = Icons.Rounded.Wallpaper,
        ),
        EcosystemAppEntry(
            name = "Moodkonsole",
            tagline = "Konsole background hue shifts dynamically with your music (cava → OSC 11)",
            platform = "Linux • Python",
            repoUrl = "https://github.com/Apersonwithtoenail/Moodkonsole",
            icon = Icons.Rounded.Palette,
        ),
        EcosystemAppEntry(
            name = "TermFetch",
            tagline = "Fast, styled system info for Linux — 3 variants, 10 themes & cava",
            platform = "Linux • Python",
            repoUrl = "https://github.com/Apersonwithtoenail/TermFetch",
            icon = Icons.Rounded.Terminal,
        ),
        EcosystemAppEntry(
            name = "QuillInks",
            tagline = "Modern text editor for terminal and desktop — GTK4 + Tkinter + Textual",
            platform = "Linux • Python",
            repoUrl = "https://github.com/Apersonwithtoenail/QuillInks",
            icon = Icons.Rounded.Code,
        ),
        EcosystemAppEntry(
            name = "EchoHis & FamiliarGoof",
            tagline = "Time-aware shell history search + music-reactive terminal creature",
            platform = "Linux • Python",
            repoUrl = "https://github.com/Apersonwithtoenail/linux-apps",
            icon = Icons.Rounded.AutoAwesome,
        ),
    )

@Composable
fun KavishEcosystemScreen(navController: NavController) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val database = LocalDatabase.current

    val (savedOmniFetchUrl) = rememberPreference(OmniFetchServerUrlKey, defaultValue = "")
    var showEqDialog by rememberSaveable { mutableStateOf(false) }
    var isExportingHistory by remember { mutableStateOf(false) }

    // ListenerMerge-compatible Spotify Extended Streaming History JSON exporter
    val exportHistoryLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                isExportingHistory = true
                val result =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val events = database.events().first()
                            val arr = JSONArray()
                            val isoFmt = DateTimeFormatter.ISO_INSTANT
                            for (item in events) {
                                val song = item.song.song
                                val artist = item.song.artists.joinToString(", ") { it.name }.ifBlank { "Unknown Artist" }
                                val ts = item.event.timestamp.atOffset(ZoneOffset.UTC).toInstant()
                                arr.put(
                                    JSONObject().apply {
                                        put("ts", isoFmt.format(ts))
                                        put("ms_played", item.event.playTime.coerceAtLeast(30_000L))
                                        put("master_metadata_track_name", song.title)
                                        put("master_metadata_album_artist_name", artist)
                                        put("master_metadata_album_album_name", song.albumName.orEmpty())
                                        put("sudoic_song_id", song.id)
                                    },
                                )
                            }
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(arr.toString(2).toByteArray(Charsets.UTF_8))
                            }
                            events.size
                        }
                    }
                isExportingHistory = false
                result.onSuccess { count ->
                    Toast.makeText(
                        context,
                        "Exported $count listens for ListenerMerge",
                        Toast.LENGTH_LONG,
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(
                        context,
                        "Export failed: ${err.message}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }

    if (showEqDialog) {
        EqualizerDialog(
            onDismiss = { showEqDialog = false },
            openSystemEqualizer = {
                runCatching {
                    val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
                    if (intent.resolveActivity(context.packageManager) != null) {
                        context.startActivity(intent)
                    } else {
                        Toast.makeText(context, context.getString(R.string.system_equalizer_not_found), Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    YumaSettingsScaffold(
        title = { Text("My Apps & Ecosystem") },
        onBackClick = navController::navigateUp,
        onBackLongClick = navController::backToMain,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Integrated Right Inside Sudoic",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            // 1. OmniFetch Live Card
            IntegratedAppCard(
                title = "OmniFetch",
                subtitle =
                    if (savedOmniFetchUrl.isNotBlank()) {
                        "Paired with $savedOmniFetchUrl • Stream, pull & fetch from 1,000+ sites"
                    } else {
                        "Universal media downloader & lossless extractor with 600×600 art + .lrc lyrics"
                    },
                icon = Icons.Rounded.CloudDownload,
                primaryLabel = "Open Bridge",
                onPrimaryClick = { navController.navigate("omnifetch") },
                repoUrl = "https://github.com/Apersonwithtoenail/OmniFetch",
                onOpenUrl = { uriHandler.openUri(it) },
            )

            // 2. SystemEQ Live Card
            IntegratedAppCard(
                title = "SystemEQ",
                subtitle = "PipeWire 10/15/31-band studio EQ for Linux — Sudoic natively imports & exports SystemEQ .json presets",
                icon = Icons.Rounded.Equalizer,
                primaryLabel = "Open Sudoic EQ",
                onPrimaryClick = { showEqDialog = true },
                repoUrl = "https://github.com/Apersonwithtoenail/SystemEQ",
                onOpenUrl = { uriHandler.openUri(it) },
            )

            // 3. ListenerMerge Live Card
            IntegratedAppCard(
                title = "ListenerMerge",
                subtitle = "Unify Last.fm, Spotify, YT Music & Sudoic listening history into ListenBrainz",
                icon = Icons.Rounded.History,
                primaryLabel = if (isExportingHistory) "Exporting…" else "Export History JSON",
                onPrimaryClick = {
                    if (!isExportingHistory) {
                        exportHistoryLauncher.launch("sudoic_listening_history_listenermerge.json")
                    }
                },
                repoUrl = "https://github.com/Apersonwithtoenail/ListenerMerge",
                onOpenUrl = { uriHandler.openUri(it) },
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = "More Apps by Apersonwithtoenail",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                COMPANION_DESKTOP_APPS.forEach { app ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { uriHandler.openUri(app.repoUrl) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = app.icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = app.tagline,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = app.platform,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Open GitHub",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = { uriHandler.openUri("https://github.com/Apersonwithtoenail") },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("View All Projects on GitHub (@Apersonwithtoenail)")
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun IntegratedAppCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    repoUrl: String,
    onOpenUrl: (String) -> Unit,
) {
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
                Box(
                    modifier =
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onOpenUrl(repoUrl) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Open GitHub",
                    )
                }
            }
            FilledTonalButton(
                onClick = onPrimaryClick,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(primaryLabel)
            }
        }
    }
}
