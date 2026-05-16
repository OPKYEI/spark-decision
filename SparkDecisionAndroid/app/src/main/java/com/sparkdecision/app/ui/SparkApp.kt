package com.sparkdecision.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.CapturedOffer
import com.sparkdecision.app.data.PendingOfferStart
import com.sparkdecision.app.ui.batch.BatchScreen
import com.sparkdecision.app.ui.batch.BatchViewModel
import com.sparkdecision.app.ui.captures.CapturesScreen
import com.sparkdecision.app.ui.settings.SettingsScreen
import com.sparkdecision.app.ui.single.SingleOfferScreen
import com.sparkdecision.app.ui.components.OnboardingDialog
import com.sparkdecision.app.ui.components.PermissionsBanner
import com.sparkdecision.app.ui.theme.SparkDecisionTheme
import com.sparkdecision.app.ui.trip.ActiveTripBanner
import com.sparkdecision.app.ui.trip.StartTripDialog
import com.sparkdecision.app.ui.trips.TripsScreen
import com.sparkdecision.app.ui.trips.TripsViewModel

private enum class Tab(val label: String, val icon: ImageVector) {
    Single("Single", Icons.Outlined.LocalOffer),
    Batch("Batch", Icons.Outlined.Layers),
    Captures("Captures", Icons.Outlined.AutoAwesome),
    Trips("Trips", Icons.Outlined.History),
    Settings("Settings", Icons.Outlined.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SparkApp(
    sharedImages: List<Uri>,
    onSharedImagesHandled: () -> Unit,
    pendingOffer: PendingOfferStart? = null,
    onPendingOfferHandled: () -> Unit = {},
) {
    SparkDecisionTheme {
        var tab by rememberSaveable { mutableStateOf(Tab.Single) }

        val batchVm: BatchViewModel = viewModel()
        val tripsVm: TripsViewModel = viewModel()
        val activeTripState by tripsVm.active.collectAsStateWithLifecycle()
        // v3.9: in-app "start trip from this capture" path — when the user forgot to tap the
        // verdict notification at the time. Feeds the same StartTripDialog as the intent-tap
        // flow, so the codepath after the dialog is identical.
        var localPendingOffer by remember { mutableStateOf<PendingOfferStart?>(null) }
        val effectivePending = pendingOffer ?: localPendingOffer

        // Route incoming share-intent screenshots into the batch importer and switch tabs.
        LaunchedEffect(sharedImages) {
            if (sharedImages.isNotEmpty()) {
                tab = Tab.Batch
                batchVm.importScreenshots(sharedImages)
                onSharedImagesHandled()
            }
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                Column {
                    PermissionsBanner()
                    TopAppBar(
                        title = { Text("Spark Decision") },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            titleContentColor = MaterialTheme.colorScheme.onBackground,
                        ),
                    )
                }
            },
            bottomBar = {
                Column {
                    // Active trip banner is pinned above the bottom nav whenever a trip is
                    // active. Hidden otherwise. Tap → bottom sheet with phase-advance buttons.
                    ActiveTripBanner(
                        onEnd = { trip, endOdo ->
                            tripsVm.endActiveTrip(endOdo)
                            tab = Tab.Trips
                        },
                    )
                    NavigationBar {
                        Tab.values().forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                onClick = { tab = t },
                                icon = { Icon(t.icon, contentDescription = null) },
                                label = { Text(t.label) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            val onStart: (ActiveTrip) -> Unit = { trip ->
                tripsVm.startTrip(trip)
                tab = Tab.Trips
            }
            when (tab) {
                Tab.Single -> SingleOfferScreen(onStartTrip = onStart, contentPadding = padding)
                Tab.Batch -> BatchScreen(onStartTrip = onStart, contentPadding = padding, viewModel = batchVm)
                Tab.Captures -> CapturesScreen(
                    contentPadding = padding,
                    onStartTripFromCapture = { capture: CapturedOffer ->
                        localPendingOffer = PendingOfferStart(
                            pay = capture.pay,
                            miles = capture.sparkMiles,
                            minutes = capture.sparkMinutes,
                            stops = capture.stops,
                            orderType = capture.orderType,
                            decisionScore = capture.score,
                            decisionLabel = capture.decisionRaw,
                            captureId = capture.id,
                        )
                    },
                )
                Tab.Trips -> TripsScreen(contentPadding = padding, viewModel = tripsVm)
                Tab.Settings -> SettingsScreen(contentPadding = padding)
            }
        }

        // Notification-tap or in-app "start trip from a capture" → Start Trip dialog. Shown
        // over the current tab so the user keeps their context. Dismissing or starting clears
        // both sources of pending state.
        OnboardingDialog()

        if (effectivePending != null) {
            StartTripDialog(
                pending = effectivePending,
                activeAlreadyExists = activeTripState != null,
                onStart = { trip ->
                    // Dialog path = user is committing to a Spark offer. Flag the matching
                    // capture as accepted so the Captures tab can distinguish "offers I took"
                    // from "offers I just saw." Prefer direct ID match (carried through the
                    // notification intent) over content-hash fallback.
                    tripsVm.startTripAndMarkAccepted(trip, effectivePending.captureId)
                    onPendingOfferHandled()
                    localPendingOffer = null
                },
                onDismiss = {
                    onPendingOfferHandled()
                    localPendingOffer = null
                },
            )
        }
    }
}
