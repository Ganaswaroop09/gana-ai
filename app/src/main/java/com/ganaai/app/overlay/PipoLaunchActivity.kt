package com.ganaai.app.overlay

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import com.ganaai.app.MainActivity

/**
 * Transparent helper Activity launched from [PipoTileService].
 * Satisfies Android 14/15 foreground & activity launch restrictions and finishes immediately.
 * - If overlay permission is missing: opens MainActivity straight to Permissions & Privacy.
 * - If granted: starts [PipoOverlayService] when hidden, or stops it when already floating.
 */
class PipoLaunchActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val action = intent?.getStringExtra(EXTRA_ACTION) ?: ACTION_TOGGLE_PIPO
        val hasOverlay = Settings.canDrawOverlays(this)

        if (!hasOverlay || action == ACTION_OPEN_PERMISSIONS) {
            PipoActivationState.isActivated = false
            PipoActivationState.requestTileUpdate(this)
            val mainIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(MainActivity.EXTRA_OPEN_PERMISSIONS, true)
            }
            startActivity(mainIntent)
        } else if (PipoActivationState.isActivated) {
            PipoOverlayService.stop(this)
        } else {
            PipoOverlayService.start(this)
        }

        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val EXTRA_ACTION = "com.ganaai.app.extra.PIPO_ACTION"
        const val ACTION_TOGGLE_PIPO = "toggle_pipo"
        const val ACTION_OPEN_PERMISSIONS = "open_permissions"
    }
}
