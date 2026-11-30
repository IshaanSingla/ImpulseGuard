package io.github.ishaansingla.impulseguard.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ishaansingla.impulseguard.permissions.PermissionsHelper
import io.github.ishaansingla.impulseguard.viewmodel.ImpulseViewModel
import io.github.ishaansingla.impulseguard.ui.components.PrimaryButton
import io.github.ishaansingla.impulseguard.ui.components.GhostButton
import io.github.ishaansingla.impulseguard.ui.icons.ClockIcon
import io.github.ishaansingla.impulseguard.ui.icons.PhoneIcon
import io.github.ishaansingla.impulseguard.ui.icons.PauseScreenIcon
import io.github.ishaansingla.impulseguard.ui.theme.Accent2_200
import io.github.ishaansingla.impulseguard.ui.theme.Accent2_700
import io.github.ishaansingla.impulseguard.ui.theme.Accent200
import io.github.ishaansingla.impulseguard.ui.theme.Accent700
import io.github.ishaansingla.impulseguard.ui.theme.ColorAccent
import io.github.ishaansingla.impulseguard.ui.theme.ColorSurface
import io.github.ishaansingla.impulseguard.ui.theme.ColorText
import io.github.ishaansingla.impulseguard.ui.theme.FigtreeFamily
import io.github.ishaansingla.impulseguard.ui.theme.HeadingLg
import io.github.ishaansingla.impulseguard.ui.theme.HeadingSm
import io.github.ishaansingla.impulseguard.ui.theme.Radius

@Composable
fun OnboardingScreen(state: ImpulseViewModel) {
    val context = LocalContext.current
    val step = state.onboardStep
    // Re-read on every resume, so coming back from system Settings flips the button.
    fun granted(id: String) = state.permissions.firstOrNull { it.id == id }?.granted == true
    val permissionId = when (step) {
        1 -> "usage"
        2 -> "overlay"
        3 -> "battery"
        else -> null
    }
    val isGranted = permissionId != null && granted(permissionId)
    val isLast = step >= LAST_STEP

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 32.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            when (step) {
                0 -> OnboardStepContent(
                    iconBg = Accent200,
                    icon = { ClockIcon(Accent700) },
                    title = "A pause, not a lecture.",
                    titleStyle = HeadingLg.copy(fontSize = 34.sp),
                    body = "ImpulseGuard notices when you open a shopping or delivery app you've chosen to watch — " +
                        "and shows you your real spending pattern before you scroll on. No guilt. Just a moment to notice.",
                )
                1 -> OnboardStepContent(
                    iconBg = Accent2_200,
                    icon = { PhoneIcon(Accent2_700) },
                    title = "App awareness",
                    titleStyle = HeadingSm.copy(fontSize = 30.sp),
                    body = "Android needs to tell ImpulseGuard which app is in front — that's all this permission does. " +
                        "It never reads what's on your screen, only the app's name.",
                    note = "Used for: noticing when a watched app opens.\nNever used for: reading messages, screens, or contacts.",
                    granted = isGranted,
                )
                2 -> OnboardStepContent(
                    iconBg = Accent200,
                    icon = { PauseScreenIcon(Accent700) },
                    title = "The pause screen",
                    titleStyle = HeadingSm.copy(fontSize = 30.sp),
                    body = "This lets the pause screen appear over a watched app. You can always close the app straight away; " +
                        "continuing into it waits 5–30 seconds, longer the more you reopen it.",
                    note = "Used for: showing your stats before you continue.\nNever used for: reading or blocking anything else.",
                    granted = isGranted,
                )
                else -> OnboardStepContent(
                    iconBg = Accent2_200,
                    icon = { PhoneIcon(Accent2_700) },
                    title = "Keep it running",
                    titleStyle = HeadingSm.copy(fontSize = 30.sp),
                    body = "Battery saver and phone-maker cleaners stop background apps. Allow ImpulseGuard to run " +
                        "unrestricted so tracking doesn't silently stop and your numbers stay right.",
                    note = "It only checks which app is open while your screen is on — the battery cost is tiny.",
                    granted = isGranted,
                )
            }
        }

        Column {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
            ) {
                repeat(LAST_STEP + 1) { i ->
                    Box(
                        modifier = Modifier
                            .size(width = 22.dp, height = 6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(ColorAccent.copy(alpha = if (i <= step) 1f else 0.35f)),
                    )
                }
            }
            PrimaryButton(
                text = when {
                    step == 0 -> "Get started"
                    isGranted -> if (isLast) "Finish" else "Continue"
                    step == 1 -> "Allow app awareness"
                    step == 2 -> "Allow the pause screen"
                    else -> "Allow unrestricted battery"
                },
                onClick = {
                    when {
                        step == 0 -> state.advanceOnboarding()
                        isGranted -> if (isLast) state.completeOnboarding() else state.advanceOnboarding()
                        else -> {
                            // Stay on this step: the button turns into "Continue" once the
                            // user comes back with the permission granted.
                            val intents = when (step) {
                                1 -> PermissionsHelper.usageAccessIntents(context)
                                2 -> PermissionsHelper.overlayIntents(context)
                                else -> PermissionsHelper.batteryOptimizationIntents(context)
                            }
                            if (!PermissionsHelper.launchFirstAvailable(context, intents)) state.onboardSkip()
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
            )
            if (step > 0 && !isGranted) {
                GhostButton(
                    text = "Not now",
                    onClick = { state.onboardSkip() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private const val LAST_STEP = 3

@Composable
private fun OnboardStepContent(
    iconBg: Color,
    icon: @Composable () -> Unit,
    title: String,
    titleStyle: androidx.compose.ui.text.TextStyle,
    body: String,
    note: String? = null,
    granted: Boolean = false,
) {
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(iconBg)
            .padding(bottom = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        icon()
    }
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Text(title, style = titleStyle, color = ColorText)
        Text(
            body,
            fontFamily = FigtreeFamily,
            fontSize = 15.sp,
            color = ColorText.copy(alpha = 0.75f),
            modifier = Modifier.padding(top = 4.dp, bottom = if (note != null) 10.dp else 0.dp),
        )
        if (granted) {
            Text(
                "✓ Allowed",
                fontFamily = FigtreeFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Accent2_700,
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        if (note != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.md))
                    .background(ColorSurface)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Text(note, fontFamily = FigtreeFamily, fontSize = 13.sp, color = ColorText.copy(alpha = 0.8f))
            }
        }
    }
}
