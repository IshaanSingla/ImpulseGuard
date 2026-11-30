package io.github.ishaansingla.impulseguard.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ishaansingla.impulseguard.viewmodel.ImpulseViewModel
import io.github.ishaansingla.impulseguard.model.formatRupees
import io.github.ishaansingla.impulseguard.ui.components.OrganicCard
import io.github.ishaansingla.impulseguard.ui.icons.CheckIcon
import io.github.ishaansingla.impulseguard.ui.icons.CloseIcon
import io.github.ishaansingla.impulseguard.ui.icons.SavedIcon
import io.github.ishaansingla.impulseguard.ui.theme.Accent2_500
import io.github.ishaansingla.impulseguard.ui.theme.Accent2_200
import io.github.ishaansingla.impulseguard.ui.theme.Accent2_800
import io.github.ishaansingla.impulseguard.ui.theme.Accent200
import io.github.ishaansingla.impulseguard.ui.theme.Accent700
import io.github.ishaansingla.impulseguard.ui.theme.Accent800
import io.github.ishaansingla.impulseguard.ui.theme.CaprasimoFamily
import io.github.ishaansingla.impulseguard.ui.theme.Neutral300
import io.github.ishaansingla.impulseguard.ui.theme.ColorText
import io.github.ishaansingla.impulseguard.ui.theme.FigtreeFamily
import io.github.ishaansingla.impulseguard.ui.theme.HeadingSm
import io.github.ishaansingla.impulseguard.ui.theme.Radius

@Composable
fun StreakTab(state: ImpulseViewModel) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Text("Your restraint streak", style = HeadingSm.copy(fontSize = 26.sp), color = ColorText, modifier = Modifier.padding(bottom = 4.dp))
        Text("The number that matters most — not the warnings.", fontFamily = FigtreeFamily, fontSize = 13.5.sp, color = ColorText.copy(alpha = 0.7f), modifier = Modifier.padding(bottom = 20.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.lg))
                .background(Accent2_500)
                .padding(vertical = 26.dp, horizontal = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${state.streakCurrentRun}/10", fontFamily = CaprasimoFamily, fontSize = 52.sp, color = androidx.compose.ui.graphics.Color(0xFFFDFAF3))
                Text("opens with no purchase after", fontFamily = FigtreeFamily, fontSize = 13.5.sp, color = androidx.compose.ui.graphics.Color(0xFFFDFAF3).copy(alpha = 0.92f), modifier = Modifier.padding(top = 6.dp))
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 22.dp),
        ) {
            state.last10.forEach { won ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            when (won) {
                                true -> Accent2_200
                                false -> Accent200
                                null -> Neutral300
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    when (won) {
                        true -> CheckIcon(Accent2_800)
                        false -> CloseIcon(Accent800)
                        null -> Unit
                    }
                }
            }
        }

        OpensTrendCard(state.last7Days)

        OrganicCard(modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                    SavedIcon(Accent700)
                    Text("Estimated saved this month", fontFamily = FigtreeFamily, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 14.5.sp, color = ColorText)
                }
                Text("₹${formatRupees(state.savedThisMonth)}", fontFamily = CaprasimoFamily, fontSize = 24.sp, color = Accent700)
                Text(
                    "Each time the pause screen appeared and you didn't buy, counted at your average impulse buy.",
                    fontFamily = FigtreeFamily, fontSize = 12.sp, color = ColorText.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        Text(
            "Every win here counts more than any warning does — dopamine-seeking brains respond to reward, not guilt.",
            fontFamily = FigtreeFamily, fontSize = 12.5.sp, color = ColorText.copy(alpha = 0.6f),
        )
    }
}

/** Spec: "open-count trends" — opens of watched apps per day, last 7 days. */
@Composable
private fun OpensTrendCard(days: List<io.github.ishaansingla.impulseguard.model.DayCount>) {
    if (days.isEmpty()) return
    val max = days.maxOf { it.count }.coerceAtLeast(1)
    val dayFormat = java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault())
    OrganicCard(modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        Column {
            Text(
                "Opens, last 7 days",
                fontFamily = FigtreeFamily, fontSize = 14.5.sp, color = ColorText,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.fillMaxWidth().height(110.dp),
            ) {
                days.forEach { day ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) {
                        Text("${day.count}", fontFamily = FigtreeFamily, fontSize = 10.5.sp, color = ColorText.copy(alpha = 0.6f))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(0.7f * day.count / max + 0.02f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (day.count == 0) Neutral300 else Accent200),
                        )
                        Text(
                            dayFormat.format(java.util.Date(day.dayStart)).take(2),
                            fontFamily = FigtreeFamily, fontSize = 10.5.sp, color = ColorText.copy(alpha = 0.6f),
                        )
                    }
                }
            }
        }
    }
}
