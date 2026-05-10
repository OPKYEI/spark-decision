package com.sparkdecision.app.service

import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One-tap diagnostic log capture.
 *
 * Reads our own app's logcat (any app on Android can read its own process's logs without
 * special permission) and assembles a human-readable text bundle the user can share via the
 * standard Android share sheet — no ADB, no developer mode required.
 *
 * Filters to the tags that actually matter for verdict / nudge debugging:
 *   - SparkA11yService — accessibility events, parser results, engine commands
 *   - SparkNudgeListener — Spark FCM observation and nudge suppression decisions
 *   - OfferNotifier — notification post lifecycle and silent-failure surface
 */
object LogCapture {

    private val TAGS = listOf(
        "SparkA11yService",
        "SparkNudgeListener",
        "OfferNotifier",
    )

    /**
     * Capture the most recent logs (default: last 600 lines) for our diagnostic tags.
     * Runs `logcat -d -t N <tag>:V *:S` under the hood — `-d` exits immediately, `-t N`
     * limits to last N lines, `*:S` silences everything except our explicit tags.
     */
    fun capture(maxLines: Int = 600): String {
        val cmd = mutableListOf("logcat", "-d", "-t", maxLines.toString())
        TAGS.forEach { cmd += "$it:V" }
        cmd += "*:S"

        return try {
            val process = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
            process.waitFor()
            output.ifBlank {
                "(no log lines in the last $maxLines events for tags: ${TAGS.joinToString(", ")})\n" +
                    "If this is empty, the AccessibilityService may not be running. " +
                    "Check Settings → Accessibility → Spark Decision is enabled."
            }
        } catch (t: Throwable) {
            "Failed to capture log: ${t.javaClass.simpleName}: ${t.message ?: "unknown"}\n" +
                "This usually means the device blocked the logcat process. " +
                "Try toggling auto-capture off and back on, then retry."
        }
    }

    /**
     * Build a report header (device + app context) followed by the captured log lines, and
     * fire ACTION_SEND so the user can pick where to send it (Phone Link, Gmail, etc.).
     */
    fun shareLog(context: Context, log: String) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val header = buildString {
            appendLine("Spark Decision diagnostic log")
            appendLine("Captured: $timestamp")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine("App: ${context.packageName}")
            appendLine("--- log start ---")
        }
        val body = header + "\n" + log + "\n--- log end ---\n"

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Spark Decision diagnostic log $timestamp")
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Share Spark Decision log").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
