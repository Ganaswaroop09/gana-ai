package com.ganaai.app.overlay

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.ganaai.app.R

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared activation state keeping the Home screen "Floating Pipo" switch,
 * Quick Settings tile, and [PipoOverlayService] strictly in sync.
 */
object PipoActivationState {
    private val _isActivated = MutableStateFlow(false)
    val isActivatedFlow: StateFlow<Boolean> = _isActivated.asStateFlow()

    var isActivated: Boolean
        get() = _isActivated.value
        set(value) {
            _isActivated.value = value
        }

    fun requestTileUpdate(context: Context) {
        try {
            TileService.requestListeningState(
                context.applicationContext,
                ComponentName(context.applicationContext, PipoTileService::class.java),
            )
        } catch (_: Exception) {
            // Safe no-op if tile has not been added to Quick Settings yet
        }
    }
}

/**
 * Android Quick Settings tile for on-demand activation of Pipo.
 * - If overlay permission is missing: opens MainActivity straight to the Permissions screen.
 * - If overlay permission is granted: triggers PipoLaunchActivity to activate/deactivate cleanly.
 * Uses PendingIntent on Android 14+ (API 34+) as required by platform restrictions.
 */
class PipoTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val action = {
            val hasOverlay = Settings.canDrawOverlays(this)
            val launchIntent = Intent(this, PipoLaunchActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(
                    PipoLaunchActivity.EXTRA_ACTION,
                    if (hasOverlay) {
                        PipoLaunchActivity.ACTION_TOGGLE_PIPO
                    } else {
                        PipoLaunchActivity.ACTION_OPEN_PERMISSIONS
                    },
                )
            }
            launchFromTile(launchIntent)
        }

        if (isLocked) {
            unlockAndRun { action() }
        } else {
            action()
        }
    }

    private fun launchFromTile(intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                REQUEST_CODE_TILE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val hasOverlay = Settings.canDrawOverlays(this)
        if (!hasOverlay) {
            PipoActivationState.isActivated = false
            tile.state = Tile.STATE_INACTIVE
            tile.label = getString(R.string.tile_label_pipo)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = getString(R.string.tile_subtitle_permission)
            }
        } else if (PipoActivationState.isActivated) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = getString(R.string.tile_label_pipo)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = getString(R.string.tile_subtitle_active)
            }
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.label = getString(R.string.tile_label_pipo)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = getString(R.string.tile_subtitle_ready)
            }
        }
        tile.updateTile()
    }

    companion object {
        private const val REQUEST_CODE_TILE = 2001
    }
}
