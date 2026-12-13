/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package moe.rukamori.archivetune.ui.menu.equalizer

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.playback.EqProfile

@Composable
internal fun AutoEqSearchDialog(
    isVisible: Boolean,
    onApplyProfile: (EqProfile) -> Unit,
    onImportFileClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!isVisible) return

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var query by rememberSaveable { mutableStateOf("") }
    var onlineEntries by remember { mutableStateOf<List<AutoEqCatalogEntry>>(emptyList()) }
    var isLoadingIndex by remember { mutableStateOf(true) }
    var loadingEntryId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        isLoadingIndex = true
        onlineEntries = AutoEqRepository.loadOnlineIndex(context)
        isLoadingIndex = false
    }

    val combinedCatalog =
        remember(onlineEntries) {
            if (onlineEntries.isEmpty()) {
                AutoEqRepository.builtInCatalog
            } else {
                val builtInNames = AutoEqRepository.builtInCatalog.map { it.name.lowercase() }.toSet()
                AutoEqRepository.builtInCatalog + onlineEntries.filterNot { it.name.lowercase() in builtInNames }
            }
        }

    val filteredEntries =
        remember(query, combinedCatalog) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                combinedCatalog.take(80)
            } else {
                val tokens = trimmed.lowercase().split(Regex("""\s+""")).filter { it.isNotBlank() }
                combinedCatalog
                    .asSequence()
                    .filter { entry ->
                        val haystack = "${entry.name} ${entry.source} ${entry.formFactor}".lowercase()
                        tokens.all { token -> haystack.contains(token) }
                    }.take(120)
                    .toList()
            }
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.eq_autoeq_title),
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                painter = painterResource(R.drawable.close),
                                contentDescription = null,
                            )
                        }
                    },
                    actions = {
                        TextButton(onClick = onImportFileClick) {
                            Text(text = stringResource(R.string.eq_import))
                        }
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            scrolledContainerColor = MaterialTheme.colorScheme.surface,
                        ),
                )

                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        placeholder = { Text(text = stringResource(R.string.eq_autoeq_search_hint)) },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(R.drawable.search),
                                contentDescription = null,
                            )
                        },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(
                                        painter = painterResource(R.drawable.close),
                                        contentDescription = null,
                                    )
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(Modifier.height(10.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text =
                                if (isLoadingIndex) {
                                    stringResource(R.string.eq_autoeq_loading_catalog, AutoEqRepository.builtInCatalog.size)
                                } else {
                                    stringResource(R.string.eq_autoeq_catalog_count, combinedCatalog.size)
                                },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (isLoadingIndex) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(
                        items = filteredEntries,
                        key = { it.id },
                    ) { entry ->
                        val isResolving = loadingEntryId == entry.id
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(20.dp),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = loadingEntryId == null) {
                                        coroutineScope.launch {
                                            loadingEntryId = entry.id
                                            val profile = AutoEqRepository.resolveProfile(context, entry)
                                            loadingEntryId = null
                                            if (profile != null) {
                                                onApplyProfile(profile)
                                                Toast
                                                    .makeText(
                                                        context,
                                                        context.getString(R.string.eq_autoeq_applied, entry.name),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                onDismiss()
                                            } else {
                                                Toast
                                                    .makeText(
                                                        context,
                                                        context.getString(R.string.eq_autoeq_load_failed),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                            }
                                        }
                                    },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text =
                                            buildString {
                                                append(entry.source)
                                                append(" • ")
                                                append(entry.formFactor)
                                                if (entry.isBuiltIn) {
                                                    append(" • Offline")
                                                }
                                            },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (isResolving) {
                                    Spacer(Modifier.width(12.dp))
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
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
}
