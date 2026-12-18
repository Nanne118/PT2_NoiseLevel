package io.github.nanne118.noise_android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val viewModel: MeterViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            var allowed by remember { mutableStateOf(micAllowed()) }
            var refused by rememberSaveable { mutableStateOf(false) }
            val askPermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                allowed = granted
                refused = !granted
            }

            // Measure only while the app is on screen.
            LifecycleStartEffect(allowed) {
                allowed = micAllowed() // may have changed in the system settings
                if (allowed) viewModel.start()
                onStopOrDispose { viewModel.stop() }
            }

            val state by viewModel.state.collectAsStateWithLifecycle()
            val watch by viewModel.watch.collectAsStateWithLifecycle()
            var tab by rememberSaveable { mutableStateOf(Tab.METER) }
            NoiseTheme {
                if (allowed) {
                    BackHandler(tab != Tab.METER) { tab = Tab.METER }
                    Tabs(tab, { tab = it }) {
                        when (tab) {
                            Tab.METER -> MeterScreen(
                                state, watch,
                                onResetPeak = viewModel::resetPeak,
                                onRetry = viewModel::start,
                                onOpenWatch = viewModel::openWatchApp,
                            )
                            Tab.GRAPH -> {
                                // Collected only here, so the database is not read for a hidden graph.
                                val chart by viewModel.chart.collectAsStateWithLifecycle()
                                val exposure by viewModel.exposure.collectAsStateWithLifecycle()
                                GraphScreen(chart, exposure, state.limitDb, viewModel::setRange)
                            }
                            Tab.SETTINGS -> SettingsScreen(
                                state.limitDb, watch,
                                onLimit = viewModel::setLimit,
                                onOpenWatch = viewModel::openWatchApp,
                                onAdjustWatch = viewModel::adjustWatch,
                                onMatchWatch = { viewModel.matchWatchToPhone() },
                                onResetWatch = viewModel::resetWatchCalibration,
                            )
                        }
                    }
                } else {
                    PermissionScreen(
                        refused = refused,
                        onAllow = { askPermission.launch(Manifest.permission.RECORD_AUDIO) },
                        onOpenSettings = ::openAppSettings,
                    )
                }
            }
        }
    }

    private fun micAllowed() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun openAppSettings() = startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
    )
}
