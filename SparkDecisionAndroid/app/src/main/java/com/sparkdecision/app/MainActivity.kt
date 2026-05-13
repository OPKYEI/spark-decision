package com.sparkdecision.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.sparkdecision.app.data.PendingOfferStart
import com.sparkdecision.app.ui.SparkApp

class MainActivity : ComponentActivity() {

    private var sharedImages by mutableStateOf<List<Uri>>(emptyList())
    private var pendingOffer by mutableStateOf<PendingOfferStart?>(null)

    private val requestNotifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* result ignored — auto-capture works either way; the user can re-grant from system settings */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sharedImages = extractSharedImages(intent)
        pendingOffer = intent?.let { PendingOfferStart.fromIntent(it) }
        maybeRequestNotifications()
        setContent {
            SparkApp(
                sharedImages = sharedImages,
                onSharedImagesHandled = { sharedImages = emptyList() },
                pendingOffer = pendingOffer,
                onPendingOfferHandled = { pendingOffer = null },
            )
        }
    }

    /**
     * Android 13+ gates notifications behind a runtime permission. Without it, our verdict
     * heads-up never appears no matter how clean the accessibility-service path is. Asking
     * once at first launch is cheaper than asking later when the user is already confused.
     */
    private fun maybeRequestNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val incoming = extractSharedImages(intent)
        if (incoming.isNotEmpty()) sharedImages = incoming
        val offer = PendingOfferStart.fromIntent(intent)
        if (offer != null) pendingOffer = offer
    }

    private fun extractSharedImages(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val type = intent.type ?: return emptyList()
        if (!type.startsWith("image/")) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                listOfNotNull(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                        ?.toList()
                        ?: emptyList()
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                        ?.toList()
                        ?: emptyList()
                }
            }
            else -> emptyList()
        }
    }
}
