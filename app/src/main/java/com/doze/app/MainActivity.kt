package com.doze.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.doze.app.data.AppContainer
import com.doze.app.ui.ConnectivityMonitor
import com.doze.app.playback.PlayerConnection
import com.doze.app.ui.DozeApp
import com.doze.app.ui.components.LocalNowPlayingInfo
import com.doze.app.ui.components.NowPlayingInfo
import com.doze.app.ui.theme.DozeTheme

class MainActivity : ComponentActivity() {

    private lateinit var playerConnection: PlayerConnection
    private lateinit var connectivity: ConnectivityMonitor

    private lateinit var container: AppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // No cold-start permission dialog. The notification permission is asked once, at first playback (when
        // its purpose is obvious), and the Settings row is the path back after a denial.
        container = AppContainer(applicationContext)
        connectivity = ConnectivityMonitor(applicationContext).also { it.start() }
        playerConnection = PlayerConnection().also { connection ->
            connection.onFirstPlayRequest = { requestNotificationPermissionOnce() }
            connection.connect(this)
        }
        setContent {
            DozeTheme {
                // One now-playing info for every SongRow (highlight + toggle).
                CompositionLocalProvider(
                    LocalNowPlayingInfo provides NowPlayingInfo(
                        songId = playerConnection.currentSongId,
                        isPlaying = playerConnection.isPlaying,
                        onTogglePlay = { playerConnection.togglePlay() },
                    )
                ) {
                    DozeApp(container = container, connection = playerConnection, connectivity = connectivity)
                }
            }
        }
    }

    override fun onDestroy() {
        if (::connectivity.isInitialized) connectivity.stop()
        if (::playerConnection.isInitialized) playerConnection.release()
        super.onDestroy()
    }

    /**
     * Ask once ever (persisted), only from the first-play hook.
     */
    private fun requestNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        lifecycleScope.launch {
            if (!container.notificationPermissionAsked() && !isFinishing) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 42)
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 42) {
            // Asked once: never nag on later launches; Settings row is the way back.
            lifecycleScope.launch { container.setNotificationPermissionAsked() }
        }
    }
}
