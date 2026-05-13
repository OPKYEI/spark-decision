package com.sparkdecision.app.ui.components

import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * One-screen welcome dialog shown the very first time Spark Decision opens. Lists the three
 * setup steps a new tester needs, with shortcut buttons that jump to the relevant Android
 * settings screens. "Got it" marks the flag done in SharedPreferences and the dialog never
 * shows again. "Skip for now" leaves the flag unset so the dialog reappears next launch.
 */
@Composable
fun OnboardingDialog() {
    val ctx = LocalContext.current
    var visible by remember { mutableStateOf(!isOnboardingComplete(ctx)) }
    if (!visible) return

    AlertDialog(
        onDismissRequest = { visible = false /* dismiss without marking done so it reappears */ },
        title = { Text("Welcome to Spark Decision", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Three quick setup steps so the verdict notifications work properly:",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "1. Enable Accessibility for Spark Decision — lets the app read the offer card.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(
                    onClick = {
                        runCatching {
                            ctx.startActivity(
                                Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Open Accessibility settings") }

                Text(
                    "2. Allow notifications — verdicts appear as heads-up alerts.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(
                    onClick = {
                        runCatching {
                            ctx.startActivity(
                                Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Open Notification settings") }

                Text(
                    "3. Set your gas price and MPG in the Settings tab — needed for accurate " +
                        "profit math. Defaults: \$4.75/gal and 26 mpg.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                markOnboardingComplete(ctx)
                visible = false
            }) { Text("Got it") }
        },
        dismissButton = {
            TextButton(onClick = { visible = false }) { Text("Skip for now") }
        },
    )
}

private const val PREFS = "onboarding"
private const val KEY_DONE = "complete"

private fun isOnboardingComplete(ctx: Context): Boolean =
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_DONE, false)

private fun markOnboardingComplete(ctx: Context) {
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_DONE, true).apply()
}
