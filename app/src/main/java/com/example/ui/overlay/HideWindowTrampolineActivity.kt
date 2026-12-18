package com.example.ui.overlay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * Brief zero-animation fullscreen trampoline activity used ONLY when the user manually taps
 * Hide (-) or Close (X) on Floating Ken's bar. Entering a fullscreen task guarantees Android's
 * WindowManager pushes any visible Freeform tasks behind before immediately revealing the
 * underlying app or Home launcher.
 */
class HideWindowTrampolineActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        disableTransitions()
    }

    override fun onResume() {
        super.onResume()
        disableTransitions()
        val targetPkg = intent.getStringExtra(EXTRA_UNDERLYING_PKG)
        Handler(Looper.getMainLooper()).postDelayed({
            val targetIntent = if (!targetPkg.isNullOrBlank()) {
                packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION,
                    )
                }
            } else {
                null
            } ?: Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION,
                )
            }

            val options = com.example.floating.FloatingWindowLauncher.buildFullscreenOptionsBundle(this)
            runCatching { startActivity(targetIntent, options) }
            finishAndRemoveTask()
            disableTransitions()
        }, 60L)
    }

    @Suppress("DEPRECATION")
    private fun disableTransitions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        private const val EXTRA_UNDERLYING_PKG = "extra_underlying_pkg"

        fun createIntent(context: Context, underlyingPackage: String?): Intent {
            return Intent(context, HideWindowTrampolineActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
                )
                if (!underlyingPackage.isNullOrBlank()) {
                    putExtra(EXTRA_UNDERLYING_PKG, underlyingPackage)
                }
            }
        }
    }
}
