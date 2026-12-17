package com.doze.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.ImageLoader
import com.doze.app.BuildConfig
import com.doze.app.data.AppContainer
import com.doze.app.playback.StreamResolver
import com.doze.app.ui.components.BackButton
import com.doze.app.ui.components.ConfirmDialog
import com.doze.app.ui.components.screenInsets
import com.doze.core.AudioQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Settings, grouped-row style: uppercase section labels, plain rows with a
 * title + subtitle, segmented option rows, real toggles, and icon-only actions.
 *
 * Every row is actionable or clearly informational - no fake toggles. Sections
 * the app cannot back (appearance, notifications, downloads, language) are not
 * shown; the fixed dark theme is a design decision, not a setting.
 */
@OptIn(coil.annotation.ExperimentalCoilApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onCheckForUpdates: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var quality by remember { mutableStateOf(AudioQuality.AUTO) }
    var cacheBytes by remember { mutableLongStateOf(-1L) }
    var keepPlaying by remember { mutableStateOf(false) }
    var checkUpdates by remember { mutableStateOf(true) }
    var showClearCache by remember { mutableStateOf(false) }
    var showClearHistory by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    val qualitySheetState = androidx.compose.material3.rememberModalBottomSheetState(
        skipPartiallyExpanded = true
    )

    suspend fun loadCacheSize(): Long = withContext(Dispatchers.IO) {
        // Disk cache on disk (memory cache is process-bound and not counted here).
        val dirs = listOf(File(context.cacheDir, "coil_disk_cache"), File(context.cacheDir, "image_cache"))
        dirs.filter { it.exists() }.sumOf { dir -> dir.walkTopDown().sumOf { it.length() } }
    }

    LaunchedEffect(Unit) {
        quality = container.audioQuality()
        cacheBytes = loadCacheSize()
        keepPlaying = container.keepPlayingAfterClose()
        checkUpdates = container.checkUpdatesAtLaunch()
    }

    Column(
        modifier = Modifier.fillMaxSize().screenInsets()
    ) {
        // Fixed header: stays put while the settings list scrolls under it.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            BackButton(onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Text("Settings", style = MaterialTheme.typography.headlineLarge)
        }
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {

        // ---- Playback
        SectionLabel("Playback")
        NavRow(
            title = "Audio quality",
            subtitle = "${qualityLabel(quality)} - ${qualityDescription(quality)}",
            onClick = { showQualitySheet = true },
        )
        RowDivider()
        ToggleRow(
            title = "Keep playing after closing the app",
            subtitle = "When off, swiping Doze from recent apps stops the music",
            checked = keepPlaying,
            onCheckedChange = {
                keepPlaying = it
                scope.launch { container.setKeepPlayingAfterClose(it) }
            },
        )

        // ---- Storage
        SectionLabel("Storage")
        ActionRow(
            title = "Cache",
            subtitle = if (cacheBytes < 0) "Calculating..."
            else "Artwork and streams: ${formatBytes(cacheBytes)}",
        ) {
            IconButton(onClick = { showClearCache = true }) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "Clear cache",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        // ---- Listening history
        SectionLabel("Listening history")
        ActionRow(
            title = "Listening history",
            subtitle = "Clears play history, most-played stats and the favourites built from them.",
        ) {
            IconButton(onClick = { showClearHistory = true }) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "Clear listening history",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        // ---- App
        SectionLabel("App")
        ToggleRow(
            title = "Check for updates at launch",
            subtitle = "Off: no check when the app starts. The manual check below still works.",
            checked = checkUpdates,
            onCheckedChange = {
                checkUpdates = it
                scope.launch { container.setCheckUpdatesAtLaunch(it) }
            },
        )
        RowDivider()
        NavRow(
            title = "Check for updates now",
            subtitle = "Looks for a newer version and offers to install it",
            onClick = onCheckForUpdates,
        )

        // ---- About
        SectionLabel("About")
        InfoRow("Doze ${BuildConfig.VERSION_NAME}")
        InfoRow("by neferine")

        Spacer(Modifier.height(96.dp))
        }
    }

    if (showQualitySheet) {
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { showQualitySheet = false },
            sheetState = qualitySheetState,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
            ) {
                Text("Audio quality", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                AudioQuality.entries.forEach { option ->
                    OptionRow(
                        title = qualityLabel(option),
                        subtitle = qualityDescription(option),
                        selected = quality == option,
                        onClick = {
                            quality = option
                            showQualitySheet = false
                            scope.launch { container.setAudioQuality(option) }
                        },
                    )
                }
            }
        }
    }

    if (showClearCache) {
        ConfirmDialog(
            title = "Clear cache?",
            message = "Downloaded artwork and stream files are removed. They come back as you play.",
            onDismiss = { showClearCache = false },
            onConfirm = {
                showClearCache = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val loader: ImageLoader = Coil.imageLoader(context)
                            loader.memoryCache?.clear()
                            loader.diskCache?.clear()
                        }
                        StreamResolver.clearCaches()
                        com.doze.app.playback.PlayerCacheHolder.evictAll()
                    }
                    cacheBytes = loadCacheSize()
                }
            },
        )
    }
    if (showClearHistory) {
        ConfirmDialog(
            title = "Clear listening history?",
            message = "Play history, most-played stats and the favourites built from them are reset.",
            onDismiss = { showClearHistory = false },
            onConfirm = {
                showClearHistory = false
                scope.launch {
                    runCatching {
                        container.playEventDao.clearAllHistory()
                        // Taste inputs are derived from these: clear them together so the
                        // recommender actually forgets (otherwise sessions keep scoring).
                        container.listeningSessionDao.clearAll()
                        container.recommendationImpressionDao.clearAll()
                    }
                }
            },
        )
    }
}

/** Uppercase group label, the only separator between sections. */
@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 24.dp, bottom = 4.dp),
    )
}

/** Selectable option row (audio quality): check mark on the right when selected. */
@Composable
private fun OptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            )
            RowSubtitle(subtitle)
        }
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Row with a switch (a real persisted setting). */
@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            RowSubtitle(subtitle)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Row that navigates or triggers something, with a trailing chevron. */
@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            RowSubtitle(subtitle)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Row with an icon-only trailing action (clear cache / history). */
@Composable
private fun ActionRow(
    title: String,
    subtitle: String,
    action: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            RowSubtitle(subtitle)
        }
        Spacer(Modifier.width(12.dp))
        action()
    }
}

/** Informational line (About). */
@Composable
private fun InfoRow(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

@Composable
private fun RowSubtitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp),
    )
}

/** Thin divider between rows of the same group. */
@Composable
private fun RowDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
    )
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

private fun qualityLabel(quality: AudioQuality): String = when (quality) {
    AudioQuality.AUTO -> "Automatic"
    AudioQuality.HIGH -> "High"
    AudioQuality.LOW -> "Low"
}

private fun qualityDescription(quality: AudioQuality): String = when (quality) {
    AudioQuality.AUTO -> "Adapts to your connection"
    AudioQuality.HIGH -> "Best available bitrate"
    AudioQuality.LOW -> "Saves data"
}
