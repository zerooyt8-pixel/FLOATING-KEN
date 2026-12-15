package com.example.ui.overlay

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.example.FloatingKenApp
import com.example.R
import com.example.data.AppFloatingCompatibility
import com.example.data.InstalledAppInfo
import com.example.floating.FloatingLaunchOutcome
import com.example.floating.FloatingWindowLauncher
import com.example.service.FloatingSidebarService
import com.example.ui.theme.ColorTokens
import com.example.ui.theme.FloatingKenTheme

class CompatibilityPromptActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val pkg = intent.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()
        val appName = intent.getStringExtra(EXTRA_APP_NAME).orEmpty()
        val activityName = intent.getStringExtra(EXTRA_ACTIVITY_NAME).orEmpty()
        val reason = intent.getStringExtra(EXTRA_REASON).orEmpty()
        val left = intent.getIntExtra(EXTRA_LEFT, 80)
        val top = intent.getIntExtra(EXTRA_TOP, 180)
        val right = intent.getIntExtra(EXTRA_RIGHT, 820)
        val bottom = intent.getIntExtra(EXTRA_BOTTOM, 1120)
        val isResizeable = intent.getBooleanExtra(EXTRA_RESIZEABLE, true)

        if (pkg.isBlank()) {
            finish()
            return
        }

        val appInfo = InstalledAppInfo(
            packageName = pkg,
            appName = appName.ifBlank { pkg },
            activityName = activityName,
            categoryLabel = "",
            isSystemApp = false,
            isResizeable = isResizeable,
            compatibility = AppFloatingCompatibility.RESIZEABLE_DEVICE_LIMITED,
        )
        val proposedBounds = Rect(left, top, right, bottom)
        val appObj = application as FloatingKenApp
        val iconBitmap: Bitmap? = appObj.installedAppsRepository.getAppIconBitmap(pkg)

        setContent {
            val coroutineScope = rememberCoroutineScope()
            FloatingKenTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xA6050302))
                        .safeDrawingPadding()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { finish() }
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Card(
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {},
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                        border = BorderStroke(1.dp, ColorTokens.CopperBorderBright),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (iconBitmap != null) {
                                        Image(
                                            bitmap = iconBitmap.asImageBitmap(),
                                            contentDescription = appInfo.appName,
                                            modifier = Modifier.size(36.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = ColorTokens.WarningGold,
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.compat_warning_title),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.secondary,
                                    )
                                    Text(
                                        text = appInfo.appName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            Text(
                                text = reason,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )

                            Button(
                                onClick = {
                                    val result = FloatingWindowLauncher.launchWithFreeformBounds(
                                        context = this@CompatibilityPromptActivity,
                                        app = appInfo,
                                        bounds = proposedBounds,
                                    )
                                    if (result is FloatingLaunchOutcome.LaunchedInFloatingBounds) {
                                        FloatingSidebarService.showController(
                                            context = this@CompatibilityPromptActivity,
                                            packageName = appInfo.packageName,
                                            appName = appInfo.appName,
                                            activityName = appInfo.activityName,
                                        )
                                    }
                                    finish()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("compat_try_bounds_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.compat_warning_try_bounds),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    coroutineScope.launch {
                                        appObj.preferencesRepository.updateDeveloperFreeformConfirmed(true)
                                    }
                                    val result = FloatingWindowLauncher.launchWithFreeformBounds(
                                        context = this@CompatibilityPromptActivity,
                                        app = appInfo,
                                        bounds = proposedBounds,
                                    )
                                    if (result is FloatingLaunchOutcome.LaunchedInFloatingBounds) {
                                        FloatingSidebarService.showController(
                                            context = this@CompatibilityPromptActivity,
                                            packageName = appInfo.packageName,
                                            appName = appInfo.appName,
                                            activityName = appInfo.activityName,
                                        )
                                    }
                                    finish()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("compat_confirm_dev_freeform_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, ColorTokens.CopperBorderBright),
                            ) {
                                Text(
                                    text = "Already Enabled in Dev Options",
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        startActivity(
                                            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                    finish()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("compat_dev_options_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeveloperMode,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Open Developer Options")
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(
                                    onClick = { finish() },
                                    modifier = Modifier.testTag("compat_cancel_button"),
                                ) {
                                    Text(
                                        text = stringResource(R.string.compat_warning_cancel),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        FloatingWindowLauncher.launchNormalFullscreen(
                                            context = this@CompatibilityPromptActivity,
                                            app = appInfo,
                                        )
                                        finish()
                                    },
                                    modifier = Modifier.testTag("compat_fullscreen_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Fullscreen,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.compat_warning_launch_normal))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_PACKAGE_NAME = "extra_pkg"
        private const val EXTRA_APP_NAME = "extra_app_name"
        private const val EXTRA_ACTIVITY_NAME = "extra_activity_name"
        private const val EXTRA_REASON = "extra_reason"
        private const val EXTRA_LEFT = "extra_left"
        private const val EXTRA_TOP = "extra_top"
        private const val EXTRA_RIGHT = "extra_right"
        private const val EXTRA_BOTTOM = "extra_bottom"
        private const val EXTRA_RESIZEABLE = "extra_resizeable"

        fun createIntent(
            context: Context,
            app: InstalledAppInfo,
            bounds: Rect,
            reason: String,
        ): Intent = Intent(context, CompatibilityPromptActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_PACKAGE_NAME, app.packageName)
            putExtra(EXTRA_APP_NAME, app.appName)
            putExtra(EXTRA_ACTIVITY_NAME, app.activityName)
            putExtra(EXTRA_REASON, reason)
            putExtra(EXTRA_LEFT, bounds.left)
            putExtra(EXTRA_TOP, bounds.top)
            putExtra(EXTRA_RIGHT, bounds.right)
            putExtra(EXTRA_BOTTOM, bounds.bottom)
            putExtra(EXTRA_RESIZEABLE, app.isResizeable)
        }
    }
}
