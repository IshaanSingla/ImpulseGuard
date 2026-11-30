package io.github.ishaansingla.impulseguard.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ishaansingla.impulseguard.model.ColorRole
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.model.Tab
import io.github.ishaansingla.impulseguard.model.formatRupees
import io.github.ishaansingla.impulseguard.model.tagLabel
import io.github.ishaansingla.impulseguard.model.timeAgoLabel
import io.github.ishaansingla.impulseguard.ui.components.CardKicker
import io.github.ishaansingla.impulseguard.ui.components.IconBadge
import io.github.ishaansingla.impulseguard.ui.components.OrganicCard
import io.github.ishaansingla.impulseguard.ui.components.OrganicTag
import io.github.ishaansingla.impulseguard.ui.components.PrimaryButton
import io.github.ishaansingla.impulseguard.ui.components.TagStyle
import io.github.ishaansingla.impulseguard.ui.icons.ChevronRightIcon
import io.github.ishaansingla.impulseguard.ui.icons.StreakIcon
import io.github.ishaansingla.impulseguard.ui.theme.Accent200
import io.github.ishaansingla.impulseguard.ui.theme.Accent2_200
import io.github.ishaansingla.impulseguard.ui.theme.Accent2_700
import io.github.ishaansingla.impulseguard.ui.theme.Accent2_800
import io.github.ishaansingla.impulseguard.ui.theme.Accent700
import io.github.ishaansingla.impulseguard.ui.theme.Accent800
import io.github.ishaansingla.impulseguard.ui.theme.CaprasimoFamily
import io.github.ishaansingla.impulseguard.ui.theme.ColorAccent
import io.github.ishaansingla.impulseguard.ui.theme.ColorBg
import io.github.ishaansingla.impulseguard.ui.theme.ColorSurface
import io.github.ishaansingla.impulseguard.ui.theme.ColorText
import io.github.ishaansingla.impulseguard.ui.theme.FigtreeFamily
import io.github.ishaansingla.impulseguard.ui.theme.HeadingSm
import io.github.ishaansingla.impulseguard.ui.theme.Neutral200
import io.github.ishaansingla.impulseguard.ui.theme.Radius
import io.github.ishaansingla.impulseguard.viewmodel.ImpulseViewModel

internal fun roleColors(role: ColorRole) = when (role) {
    ColorRole.ACCENT -> Accent200 to Accent800
    ColorRole.ACCENT2 -> Accent2_200 to Accent2_800
}

internal fun tagStyle(tag: PurchaseTag) = when (tag) {
    PurchaseTag.IMPULSE -> TagStyle.Accent
    PurchaseTag.PLANNED -> TagStyle.Accent2
    PurchaseTag.REGRET -> TagStyle.Neutral
}

@Composable
fun HomeTab(state: ImpulseViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            ) {
                Column {
                    Text("IMPULSEGUARD", fontFamily = FigtreeFamily, fontSize = 12.sp, letterSpacing = 1.sp, color = Accent700)
                    Text("This month", style = HeadingSm.copy(fontSize = 26.sp), color = ColorText)
                }
                Box(modifier = Modifier.clip(CircleShape).background(ColorAccent).padding(9.dp)) {
                    Text("IG", fontFamily = CaprasimoFamily, fontSize = 15.sp, color = ColorBg)
                }
            }
        }

        val issues = state.setupIssues
        if (issues.isNotEmpty()) {
            item {
                Banner(
                    text = "Tracking isn't fully working — missing: " +
                        issues.joinToString(", ") { it.name.lowercase() } + ".",
                    action = "Fix",
                    background = Accent200,
                    onAction = { state.tab = Tab.SETTINGS },
                )
            }
        }

        if (state.isPaused) {
            item {
                Banner(
                    text = "Monitoring is paused until midnight.",
                    action = "Resume",
                    background = Neutral200,
                    onAction = state::togglePause,
                )
            }
        }

        state.reinforceMsg?.let { msg ->
            item { Banner(text = msg, background = Accent2_200.copy(alpha = 0.6f), action = "OK", onAction = state::dismissMessage) }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                StatCard("Opens", "${state.opensThisMonth}", Modifier.weight(1f))
                StatCard("Spent", "₹${formatRupees(state.spentThisMonth)}", Modifier.weight(1f))
            }
        }

        item {
            OrganicCard(onClick = { state.tab = Tab.STREAK }, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(modifier = Modifier.clip(CircleShape).background(Accent2_200).padding(11.dp)) {
                        StreakIcon(Accent2_700)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${state.streakCurrentRun} of your last 10 opens — no purchase",
                            fontFamily = FigtreeFamily, fontSize = 14.5.sp, color = ColorText, fontWeight = FontWeight.Bold,
                        )
                        Text("Tap to see your streak", fontFamily = FigtreeFamily, fontSize = 12.5.sp, color = ColorText.copy(alpha = 0.65f))
                    }
                    ChevronRightIcon(ColorText.copy(alpha = 0.4f))
                }
            }
        }

        item {
            PrimaryButton(
                text = "Log a purchase",
                onClick = { state.openLogSheet() },
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            )
        }

        item { SectionHeader("Recent purchases", "Tap one to change its tag or delete it.") }

        if (state.purchaseLog.isEmpty()) {
            item {
                Text(
                    "Nothing logged yet. Log a purchase above, or turn on Smarter tracking in Settings to catch payments automatically.",
                    fontFamily = FigtreeFamily, fontSize = 13.sp, color = ColorText.copy(alpha = 0.6f),
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
        }

        items(state.purchaseLog, key = { it.id }) { entry ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.md))
                    .background(ColorSurface)
                    .clickable { state.openPurchase(entry) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                IconBadge(entry.initial, Accent200, Accent800, size = 30.dp, fontSize = 12.sp)
                Column(modifier = Modifier.weight(1f)) {
                    Text("${entry.appName} · ₹${formatRupees(entry.amount)}", fontFamily = FigtreeFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = ColorText)
                    Text(timeAgoLabel(entry.timestamp, state.now), fontFamily = FigtreeFamily, fontSize = 11.5.sp, color = ColorText.copy(alpha = 0.6f))
                }
                OrganicTag(tagLabel(entry.tag), tagStyle(entry.tag))
            }
        }

        val enabledApps = state.watchedApps.filter { it.enabled }
        if (enabledApps.isNotEmpty()) {
            item {
                SectionHeader(
                    "Today",
                    "Opens of each watched app since midnight.",
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
        }

        items(enabledApps, key = { it.id }) { app ->
            val (bg, fg) = roleColors(app.colorRole)
            val today = state.opensToday[app.id] ?: 0
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.md))
                    .background(ColorSurface)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                IconBadge(app.initial, bg, fg, size = 34.dp, fontSize = 13.sp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(app.name, fontFamily = FigtreeFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = ColorText)
                    val threshold = state.settings.escalationThreshold
                    Text(
                        if (today >= threshold) "Pausing on every open now" else "Pauses from open $threshold",
                        fontFamily = FigtreeFamily, fontSize = 11.5.sp, color = ColorText.copy(alpha = 0.6f),
                    )
                }
                Text("$today", fontFamily = CaprasimoFamily, fontSize = 18.sp, color = Accent700)
            }
        }
    }
}

@Composable
private fun StatCard(kicker: String, value: String, modifier: Modifier) {
    OrganicCard(modifier = modifier) {
        Column {
            CardKicker(kicker)
            Text(value, fontFamily = CaprasimoFamily, fontSize = 26.sp, color = ColorText)
        }
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(bottom = 2.dp)) {
        Text(title, style = HeadingSm.copy(fontSize = 16.sp), color = ColorText, modifier = Modifier.padding(bottom = 4.dp))
        Text(subtitle, fontFamily = FigtreeFamily, fontSize = 12.5.sp, color = ColorText.copy(alpha = 0.6f))
    }
}

@Composable
private fun Banner(
    text: String,
    background: androidx.compose.ui.graphics.Color,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.md))
            .background(background)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(text, fontFamily = FigtreeFamily, fontSize = 13.5.sp, color = Accent2_800, modifier = Modifier.weight(1f))
        if (action != null) {
            Text(
                action,
                fontFamily = FigtreeFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Accent700,
                modifier = Modifier.clickable(onClick = onAction).padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
            )
        }
    }
}
