package com.example.impulseguard.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.impulseguard.model.Stage
import com.example.impulseguard.model.Tab
import com.example.impulseguard.ui.screens.AppsTab
import com.example.impulseguard.ui.screens.BottomNavBar
import com.example.impulseguard.ui.screens.HomeTab
import com.example.impulseguard.ui.screens.InterceptionOverlayContent
import com.example.impulseguard.ui.screens.OnboardingScreen
import com.example.impulseguard.ui.screens.PurchaseLogSheet
import com.example.impulseguard.ui.screens.SettingsTab
import com.example.impulseguard.ui.screens.StreakTab
import com.example.impulseguard.ui.theme.ColorBg
import com.example.impulseguard.ui.theme.ImpulseGuardTheme
import com.example.impulseguard.viewmodel.ImpulseViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImpulseGuardApp() {
    val state = viewModel<ImpulseViewModel>()

    // Usage-access, overlay and notification-listener grants all happen in the
    // system Settings app — re-check real state whenever we come back to the fore.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) state.refreshPermissions()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ImpulseGuardTheme {
        Box(modifier = Modifier.fillMaxSize().background(ColorBg)) {
            when (state.stage) {
                Stage.LOADING -> Unit
                Stage.ONBOARDING -> OnboardingScreen(state)
                Stage.APP -> {
                    Scaffold(
                        containerColor = ColorBg,
                        bottomBar = { BottomNavBar(currentTab = state.tab, onTabSelected = { state.tab = it }) },
                    ) { padding ->
                        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                            when (state.tab) {
                                Tab.HOME -> HomeTab(state)
                                Tab.STREAK -> StreakTab(state)
                                Tab.APPS -> AppsTab(state)
                                Tab.SETTINGS -> SettingsTab(state)
                            }
                        }
                    }

                    state.logSheet?.let { sheet ->
                        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                        PurchaseLogSheet(
                            sheet = sheet,
                            apps = state.watchedApps,
                            sheetState = sheetState,
                            onChange = state::updateLogSheet,
                            onSubmit = state::submitLog,
                            onDismiss = state::closeLogSheet,
                        )
                    }

                    state.preview?.let { decision ->
                        BackHandler(onBack = state::dismissPreview)
                        InterceptionOverlayContent(
                            decision = decision,
                            streakCurrentRun = state.streakCurrentRun,
                            onContinuePlanned = state::dismissPreview,
                            onContinueBrowsing = state::dismissPreview,
                            pauseSeconds = decision.pauseSeconds,
                            onLeave = state::dismissPreview,
                        )
                    }
                }
            }
        }
    }
}
