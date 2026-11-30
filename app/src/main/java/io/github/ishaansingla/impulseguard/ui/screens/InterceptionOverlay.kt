package io.github.ishaansingla.impulseguard.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ishaansingla.impulseguard.domain.daysAgoLabel
import io.github.ishaansingla.impulseguard.model.OverlayDecision
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.model.formatRupees
import io.github.ishaansingla.impulseguard.ui.components.IconBadge
import io.github.ishaansingla.impulseguard.ui.components.PrimaryButton
import io.github.ishaansingla.impulseguard.ui.components.SecondaryButton
import io.github.ishaansingla.impulseguard.ui.theme.Accent100
import io.github.ishaansingla.impulseguard.ui.theme.Accent2_100
import io.github.ishaansingla.impulseguard.ui.theme.Accent2_800
import io.github.ishaansingla.impulseguard.ui.theme.Accent300
import io.github.ishaansingla.impulseguard.ui.theme.Accent800
import io.github.ishaansingla.impulseguard.ui.theme.ColorAccent
import io.github.ishaansingla.impulseguard.ui.theme.ColorBg
import io.github.ishaansingla.impulseguard.ui.theme.ColorText
import io.github.ishaansingla.impulseguard.ui.theme.FigtreeFamily
import io.github.ishaansingla.impulseguard.ui.theme.Neutral900
import io.github.ishaansingla.impulseguard.ui.theme.Radius
import kotlinx.coroutines.delay

const val PAUSE_SECONDS = 3

/**
 * The pause screen. Stateless apart from its own countdown, so it's hosted both
 * in-app (preview) and inside the real system overlay window.
 *
 * Leaving is offered immediately; the two ways *into* the app only appear once the
 * countdown ends. That asymmetry is the point: the easy path is the good one.
 */
@Composable
fun InterceptionOverlayContent(
    decision: OverlayDecision,
    streakCurrentRun: Int,
    onContinuePlanned: () -> Unit,
    onContinueBrowsing: () -> Unit,
    pauseSeconds: Int = PAUSE_SECONDS,
    onLeave: (() -> Unit)? = null,
) {
    val (iconBg, iconFg) = roleColors(decision.colorRole)
    var countdown by remember { mutableIntStateOf(pauseSeconds) }
    LaunchedEffect(Unit) {
        while (countdown > 0) {
            delay(1000)
            countdown -= 1
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(Neutral900.copy(alpha = 0.78f)).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.lg))
                .background(ColorBg)
                .padding(horizontal = 24.dp, vertical = 26.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconBadge(decision.initial, iconBg, iconFg, size = 36.dp, fontSize = 13.sp)
                Text("${decision.appName} — just a moment", fontFamily = FigtreeFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = ColorText)
            }

            Text(
                overlayHeadline(decision),
                fontFamily = FigtreeFamily, fontSize = 14.5.sp, color = ColorText, lineHeight = 21.sp,
            )

            decision.lastImpulse?.let { lp ->
                val tagNote = if (lp.tag == PurchaseTag.REGRET) "you later said you regretted it" else "tagged impulse"
                Text(
                    "Last impulse buy here: ₹${formatRupees(lp.amount)}, ${daysAgoLabel(lp.daysAgo)} — $tagNote.",
                    fontFamily = FigtreeFamily, fontSize = 13.sp, color = ColorText.copy(alpha = 0.7f),
                )
            }

            decision.limitWarning?.let { warning ->
                Callout(text = warning, background = Accent100, color = Accent800)
            }

            Callout(
                text = if (streakCurrentRun > 0) {
                    "$streakCurrentRun of your last 10 opens ended with no purchase — nice run."
                } else {
                    "Leaving without buying starts a new streak."
                },
                background = Accent2_100,
                color = Accent2_800,
            )

            if (onLeave != null) {
                PrimaryButton(
                    text = "Close ${decision.appName}",
                    onClick = onLeave,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("pause_leave"),
                )
            }

            if (countdown > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("pause_countdown"),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(34.dp), color = ColorAccent, trackColor = Accent300, strokeWidth = 3.dp)
                    Text("Just breathe for ${countdown}s…", fontFamily = FigtreeFamily, fontSize = 13.sp, color = ColorText.copy(alpha = 0.65f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    if (onLeave == null) {
                        PrimaryButton(text = "I'm here to buy something planned", onClick = onContinuePlanned, modifier = Modifier.fillMaxWidth())
                    } else {
                        SecondaryButton(text = "I'm here to buy something planned", onClick = onContinuePlanned, modifier = Modifier.fillMaxWidth())
                    }
                    SecondaryButton(text = "Just browsing, let me through", onClick = onContinueBrowsing, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** "You've opened Zomato 14 times this month, spent ₹6,200 — mostly after 10pm." */
fun overlayHeadline(d: OverlayDecision): String {
    if (d.opensThisMonth == 0) return "You haven't opened ${d.appName} yet this month."
    val times = if (d.opensThisMonth == 1) "once" else "${d.opensThisMonth} times"
    val pattern = d.pattern?.let { " — $it" } ?: ""
    return "You've opened ${d.appName} $times this month, spent ₹${formatRupees(d.spentThisMonth)}$pattern."
}

@Composable
private fun Callout(text: String, background: androidx.compose.ui.graphics.Color, color: androidx.compose.ui.graphics.Color) {
    Text(
        text,
        fontFamily = FigtreeFamily, fontSize = 12.5.sp, color = color,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.md))
            .background(background)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}
