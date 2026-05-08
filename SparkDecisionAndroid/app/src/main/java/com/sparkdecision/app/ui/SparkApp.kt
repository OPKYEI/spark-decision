package com.sparkdecision.app.ui

import android.net.Uri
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.ui.batch.BatchScreen
import com.sparkdecision.app.ui.batch.BatchViewModel
import com.sparkdecision.app.ui.captures.CapturesScreen
import com.sparkdecision.app.ui.settings.SettingsScreen
import com.sparkdecision.app.ui.single.SingleOfferScreen
import com.sparkdecision.app.ui.theme.SparkDecisionTheme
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
fun SparkApp(sharedImages: List<Uri>, onSharedImagesHandled: () -> Unit) {
    SparkDecisionTheme {
        var tab by rememberSaveable { mutableStateOf(Tab.Single) }

        val batchVm: BatchViewModel = viewModel()
        val tripsVm: TripsViewModel = viewModel()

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
                TopAppBar(
                    title = { Text("Spark Decision") },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )
            },
            bottomBar = {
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
            },
        ) { padding ->
            val onStart: (ActiveTrip) -> Unit = { trip ->
                tripsVm.startTrip(trip)
                tab = Tab.Trips
            }
            when (tab) {
                Tab.Single -> SingleOfferScreen(onStartTrip = onStart, contentPadding = padding)
                Tab.Batch -> BatchScreen(onStartTrip = onStart, contentPadding = padding, viewModel = batchVm)
                Tab.Captures -> CapturesScreen(contentPadding = padding)
                Tab.Trips -> TripsScreen(contentPadding = padding, viewModel = tripsVm)
                Tab.Settings -> SettingsScreen(contentPadding = padding)
            }
        }
    }
}
