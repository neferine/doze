package com.doze.app.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.Coil
import coil.ImageLoader
import com.doze.app.BuildConfig
import com.doze.app.data.AppContainer
import com.doze.app.playback.StreamResolver
import com.doze.app.ui.components.BackButton
import com.doze.app.ui.components.ConfirmDialog
import com.doze.app.ui.components.FilterPill
import com.doze.app.ui.components.PressableIconButton
import com.doze.app.ui.components.screenInsets
import com.doze.core.AudioQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Settings (QA-17): every row is actionable or clearly informational.
 *
 * Actions are icons, not words (design system principle 4): a bell opens the
 * notification settings, a bin clears the cache or the listening history -
 * after a short yes/no confirmation. Sections are separated by spacing alone,
 * one title/body rhythm throughout.
 */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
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
    var showClearCache by remember { mutableStateOf(false) }
    var showClearHistory by remember { mutableStateOf(false) }
    var notificationsGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
        )
    }

    suspend fun loadCacheSize(): Long = withContext(Dispatchers.IO) {
        // Disk cache on disk (memory cache is process-bound and not counted here).
        val dirs = listOf(File(context.cacheDir, "coil_disk_cache"), File(context.cacheDir, "image_cache"))
        dirs.filter { it.exists() }.sumOf { dir -> dir.walkTopDown().sumOf { it.length() } }
    }

    LaunchedEffect(Unit) {
        quality = container.audioQuality()
        cacheBytes = loadCacheSize()
        notificationsGranted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
    }

    Column(
        modifier = Modifier.fillMaxSize()
            .screenInsets()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Text("Settings", style = MaterialTheme.typography.headlineLarge)
        }

        SectionGap()

        // ---- Notifications (QA-05): state + path back to system settings.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionTitle("Notifications")
                SectionBody(
                    if (notificationsGranted) {
                        "On. Playback controls appear in the notification shade and on the lock screen."
                    } else {
                        "Off. Allow notifications to control playback from the shade and lock screen."
                    }
                )
            }
            if (!notificationsGranted) {
                Spacer(Modifier.width(12.dp))
                PressableIconButton(
                    icon = Icons.Filled.Notifications,
                    contentDescription = "Open notification settings",
                    tint = MaterialTheme.colorScheme.primary,
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                    iconSize = 22.dp,
                    buttonSize = 44.dp,
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    },
                )
            }
        }

        SectionGap()

        // ---- Audio quality
        SectionTitle("Audio quality")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AudioQuality.entries.forEach { option ->
                FilterPill(
                    text = option.name.lowercase().replaceFirstChar { it.uppercase() },
                    selected = quality == option,
                    onClick = {
                        quality = option
                        scope.launch { container.setAudioQuality(option) }
                    },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        SectionBody(
            "Auto picks the best stream for the network. High keeps the highest bitrate, " +
                "Low saves data. Applies from the next song."
        )

        SectionGap()

        // ---- Cache: the size is the information, the bin is the action.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionTitle("Cache")
                SectionBody(
                    if (cacheBytes < 0) "Calculating..." else "Artwork and streams: ${formatBytes(cacheBytes)}"
                )
            }
            Spacer(Modifier.width(12.dp))
            PressableIconButton(
                icon = Icons.Filled.Delete,
                contentDescription = "Clear cache",
                tint = MaterialTheme.colorScheme.onSurface,
                backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                iconSize = 22.dp,
                buttonSize = 44.dp,
                onClick = { showClearCache = true },
            )
        }

        SectionGap()

        // ---- Listening history (QA-17 §5): resets stats/history/Most played.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionTitle("Listening history")
                SectionBody("Clears play history, most-played stats and the favourites built from them.")
            }
            Spacer(Modifier.width(12.dp))
            PressableIconButton(
                icon = Icons.Filled.Delete,
                contentDescription = "Clear listening history",
                tint = MaterialTheme.colorScheme.onSurface,
                backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                iconSize = 22.dp,
                buttonSize = 44.dp,
                onClick = { showClearHistory = true },
            )
        }

        SectionGap()

        // ---- Updates: current version + a manual check (a check also runs on launch).
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionTitle("Updates")
                SectionBody(
                    "Doze ${BuildConfig.VERSION_NAME}. New releases are checked on launch and offered here as an install prompt."
                )
            }
            Spacer(Modifier.width(12.dp))
            TextButton(onClick = onCheckForUpdates) { Text("Check") }
        }

        SectionGap()

        // ---- About (informational, no action)
        SectionTitle("About")
        SectionBody(
            "Doze ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                "Guest mode, no sign-in needed\n" +
                "Plays via YouTube Music streams"
        )

        Spacer(Modifier.height(20.dp))
        Text(
            text = "Appearance: Dark (fixed). No light/dark choice.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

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
                    scope.launch { runCatching { container.playEventDao.clearAllHistory() } }
                },
            )
        }
    }
}

/** One consistent gap between Settings sections. */
@Composable
private fun SectionGap() {
    Spacer(Modifier.height(28.dp))
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun SectionBody(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
