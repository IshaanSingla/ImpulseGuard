package com.example.impulseguard.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.impulseguard.model.formatRupees
import com.example.impulseguard.permissions.PermissionsHelper
import com.example.impulseguard.ui.components.OrganicCard
import com.example.impulseguard.ui.components.OrganicSwitch
import com.example.impulseguard.ui.components.OrganicTag
import com.example.impulseguard.ui.components.SecondaryButton
import com.example.impulseguard.ui.components.TagStyle
import com.example.impulseguard.ui.icons.ChevronRightIcon
import com.example.impulseguard.ui.theme.Accent700
import com.example.impulseguard.ui.theme.ColorAccent
import com.example.impulseguard.ui.theme.ColorText
import com.example.impulseguard.ui.theme.FigtreeFamily
import com.example.impulseguard.ui.theme.HeadingSm
import com.example.impulseguard.ui.theme.Neutral300
import com.example.impulseguard.viewmodel.ImpulseViewModel

@Composable
private fun sliderColors() = SliderDefaults.colors(
    thumbColor = ColorAccent,
    activeTrackColor = ColorAccent,
    inactiveTrackColor = Neutral300,
    activeTickColor = androidx.compose.ui.graphics.Color.Transparent,
    inactiveTickColor = androidx.compose.ui.graphics.Color.Transparent,
)

@Composable
fun SettingsTab(state: ImpulseViewModel) {
    val context = LocalContext.current
    val settings = state.settings
    val notifGranted = state.permissions.firstOrNull { it.id == "notif" }?.granted == true

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Text("Settings", style = HeadingSm.copy(fontSize = 26.sp), color = ColorText, modifier = Modifier.padding(bottom = 4.dp))
        Text(
            "You set the thresholds — nothing here is hardcoded against you.",
            fontFamily = FigtreeFamily, fontSize = 13.5.sp, color = ColorText.copy(alpha = 0.7f),
            modifier = Modifier.padding(bottom = 18.dp),
        )

        CommittedSlider(
            label = "Pause after",
            value = settings.escalationThreshold,
            format = { "$it opens/day" },
            range = 1f..6f,
            steps = 4,
            step = 1,
            footnote = { v -> if (v <= 1) "Every open of a watched app pauses." else "First ${v - 1} opens each day pass through with no pause." },
            onCommit = state::setEscalationThreshold,
        )
        CommittedSlider(
            label = "Food delivery weekly limit",
            value = settings.foodLimit,
            format = { "₹${formatRupees(it)}" },
            range = 500f..6000f,
            step = 100,
            footnote = { "Past this, every food-delivery open pauses." },
            onCommit = state::setFoodLimit,
        )
        CommittedSlider(
            label = "Shopping weekly limit",
            value = settings.shopLimit,
            format = { "₹${formatRupees(it)}" },
            range = 500f..8000f,
            step = 100,
            footnote = { "Past this, every shopping open pauses." },
            onCommit = state::setShopLimit,
        )

        OrganicCard(modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Smarter tracking", fontFamily = FigtreeFamily, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = ColorText)
                    Text(
                        when {
                            settings.smarterTracking && !notifGranted -> "Waiting for notification access — tap the permission below."
                            else -> "Auto-detect payment confirmations instead of manual logging."
                        },
                        fontFamily = FigtreeFamily, fontSize = 12.sp, color = ColorText.copy(alpha = 0.65f),
                    )
                }
                // Shown as on only when it can actually work: preference set AND permission granted.
                OrganicSwitch(
                    checked = settings.smarterTracking && notifGranted,
                    onToggle = {
                        val turningOn = !(settings.smarterTracking && notifGranted)
                        state.setSmarterTracking(turningOn)
                        // Check the live grant, not the snapshot from the last resume — the user
                        // may have granted it from the notification shade while we were open.
                        if (turningOn && !PermissionsHelper.hasNotificationListenerAccess(context)) {
                            PermissionsHelper.launchFirstAvailable(context, PermissionsHelper.notificationListenerIntents(context))
                        } else {
                            state.refreshPermissions()
                        }
                    },
                )
            }
        }

        Text("Permissions", style = HeadingSm.copy(fontSize = 15.sp), color = ColorText, modifier = Modifier.padding(vertical = 10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 20.dp)) {
            state.permissions.forEach { perm ->
                OrganicCard(padding = PaddingValues(0.dp), modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (!perm.granted) {
                                        val intents = when (perm.id) {
                                            "usage" -> PermissionsHelper.usageAccessIntents(context)
                                            "overlay" -> PermissionsHelper.overlayIntents(context)
                                            "battery" -> PermissionsHelper.batteryOptimizationIntents(context)
                                            else -> PermissionsHelper.notificationListenerIntents(context)
                                        }
                                        PermissionsHelper.launchFirstAvailable(context, intents)
                                    }
                                    state.togglePermissionWhy(perm.id)
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            OrganicTag(if (perm.granted) "On" else "Off", if (perm.granted) TagStyle.Accent2 else TagStyle.Neutral)
                            Text(perm.name, fontFamily = FigtreeFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = ColorText, modifier = Modifier.weight(1f))
                            ChevronRightIcon(ColorText.copy(alpha = 0.5f), size = 16.dp)
                        }
                        if (perm.whyOpen) {
                            Text(
                                perm.why,
                                fontFamily = FigtreeFamily, fontSize = 12.5.sp, color = ColorText.copy(alpha = 0.7f),
                                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                            )
                        }
                    }
                }
            }
        }

        SecondaryButton(
            text = if (state.isPaused) "Resume monitoring" else "Pause all monitoring today",
            onClick = state::togglePause,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.isPaused) {
            Text(
                "Paused until midnight — it turns back on by itself.",
                fontFamily = FigtreeFamily, fontSize = 12.sp, color = ColorText.copy(alpha = 0.6f),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/**
 * Drags update a local draft; the value is written once, on release. Writing on
 * every drag frame floods DataStore, and stale emissions coming back would make
 * the thumb jump.
 */
@Composable
private fun CommittedSlider(
    label: String,
    value: Int,
    format: (Int) -> String,
    range: ClosedFloatingPointRange<Float>,
    step: Int,
    footnote: (Int) -> String,
    onCommit: (Int) -> Unit,
    steps: Int = 0,
) {
    // Re-keyed on the stored value, so an external change (or the committed write) resets the draft.
    var draft by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val shown = (draft / step).toInt() * step

    OrganicCard(modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        Column {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            ) {
                Text(label, fontFamily = FigtreeFamily, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = ColorText)
                Text(format(shown), fontFamily = FigtreeFamily, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = Accent700)
            }
            Slider(
                value = draft,
                onValueChange = { draft = it },
                onValueChangeFinished = { if (shown != value) onCommit(shown) },
                valueRange = range,
                steps = steps,
                colors = sliderColors(),
            )
            Text(footnote(shown), fontFamily = FigtreeFamily, fontSize = 12.sp, color = ColorText.copy(alpha = 0.6f))
        }
    }
}
