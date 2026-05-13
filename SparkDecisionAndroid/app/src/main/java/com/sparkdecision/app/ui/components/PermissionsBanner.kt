package com.sparkdecision.app.ui.components

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/**
 * Persistent banner shown at the top of the app whenever a required permission is missing.
 *
 * Android occasionally disables the accessibility service silently — after an OS update,
 * after toggling battery saver, or after the user clears app cache. The user then loses an
 * entire shift before realising the verdicts stopped firing. This banner catches that:
 *
 *  - Re-checks on every ON_RESUME, so reopening the app refreshes the status immediately
 *    after the user toggles things in the Android settings.
 *  - Tap → routes the user straight to the relevant settings screen.
 *  - Hidden entirely when both permissions are good.
 */
@Composable
fun PermissionsBanner() {
    val ctx = LocalContext.current
    var a11yEnabled by remember { mutableStateOf(PermissionsState.isAccessibilityEnabled(ctx)) }
    var notifGranted by remember { mutableStateOf(PermissionsState.isNotificationsGranted(ctx)) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                a11yEnabled = PermissionsState.isAccessibilityEnabled(ctx)
                notifGranted = PermissionsState.isNotificationsGranted(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (a11yEnabled && notifGranted) return

    val message = when {
        !a11yEnabled && !notifGranted ->
            "Accessibility AND notifications are OFF — verdicts won't fire. Tap to fix."
        !a11yEnabled ->
            "Accessibility is OFF — verdicts won't fire. Tap to re-enable."
        else ->
            "Notifications are OFF — you won't see verdicts. Tap to allow."
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFFB42318))
            .clickable {
                val intent = if (!a11yEnabled) {
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                } else {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                    }
                }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { ctx.startActivity(intent) }
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.WarningAmber,
            contentDescription = null,
            tint = Color.White,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                message,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

object PermissionsState {

    /**
     * True iff our SparkAccessibilityService appears in the system's
     * `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` list.
     */
    fun isAccessibilityEnabled(context: Context): Boolean {
        val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
        val enabled = manager.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_GENERIC,
        ) ?: return false
        val ourPackage = context.packageName
        return enabled.any { it.resolveInfo?.serviceInfo?.packageName == ourPackage }
    }

    /** Notifications permission state — automatic-true on Android &lt; 13 (no runtime gate). */
    fun isNotificationsGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }
}
