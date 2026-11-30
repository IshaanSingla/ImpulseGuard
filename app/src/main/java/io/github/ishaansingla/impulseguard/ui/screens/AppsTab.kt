package io.github.ishaansingla.impulseguard.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.WatchedApp
import io.github.ishaansingla.impulseguard.model.formatRupees
import io.github.ishaansingla.impulseguard.ui.components.IconBadge
import io.github.ishaansingla.impulseguard.ui.components.OrganicCard
import io.github.ishaansingla.impulseguard.ui.components.OrganicSwitch
import io.github.ishaansingla.impulseguard.ui.components.SecondaryButton
import io.github.ishaansingla.impulseguard.ui.theme.Accent700
import io.github.ishaansingla.impulseguard.ui.theme.ColorAccent
import io.github.ishaansingla.impulseguard.ui.theme.ColorBg
import io.github.ishaansingla.impulseguard.ui.theme.ColorSurface
import io.github.ishaansingla.impulseguard.ui.theme.ColorText
import io.github.ishaansingla.impulseguard.ui.theme.FigtreeFamily
import io.github.ishaansingla.impulseguard.ui.theme.HeadingSm
import io.github.ishaansingla.impulseguard.ui.theme.Neutral300
import io.github.ishaansingla.impulseguard.ui.theme.Radius
import io.github.ishaansingla.impulseguard.util.InstalledApp
import io.github.ishaansingla.impulseguard.util.getInstalledLaunchableApps
import io.github.ishaansingla.impulseguard.viewmodel.ImpulseViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val LIMIT_SLIDER_MIN = 100f
private const val LIMIT_SLIDER_MAX = 20_000f

@Composable
fun AppsTab(state: ImpulseViewModel) {
    var showPicker by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<WatchedApp?>(null) }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Text("Watched apps", style = HeadingSm.copy(fontSize = 26.sp), color = ColorText, modifier = Modifier.padding(bottom = 4.dp))
        Text(
            "Only these apps trigger a pause. Tap one to change its weekly limit or remove it.",
            fontFamily = FigtreeFamily, fontSize = 13.5.sp, color = ColorText.copy(alpha = 0.7f),
            modifier = Modifier.padding(bottom = 18.dp),
        )

        if (state.watchedApps.isEmpty()) {
            Text(
                "No apps watched. Add one below to start.",
                fontFamily = FigtreeFamily, fontSize = 13.sp, color = ColorText.copy(alpha = 0.6f),
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            state.watchedApps.forEach { app ->
                val (bg, fg) = roleColors(app.colorRole)
                val installed = app.id in state.installedPackages
                OrganicCard(onClick = { editing = app }, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconBadge(app.initial, bg, fg)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.name, fontFamily = FigtreeFamily, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = ColorText)
                            Text(
                                "${app.category.label} · ₹${formatRupees(app.weeklyLimit)}/wk limit" +
                                    if (installed) "" else " · not installed",
                                fontFamily = FigtreeFamily, fontSize = 12.sp, color = ColorText.copy(alpha = 0.6f),
                            )
                        }
                        OrganicSwitch(checked = app.enabled, onToggle = { state.toggleAppEnabled(app.id) })
                    }
                }
            }
        }

        SecondaryButton(
            text = "+ Add another app",
            onClick = { showPicker = true },
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        )
    }

    if (showPicker) {
        AddAppDialog(
            watchedIds = state.watchedApps.map { it.id }.toSet(),
            onAdd = { app, category ->
                state.addWatchedApp(app.packageName, app.name, category)
                showPicker = false
            },
            onDismiss = { showPicker = false },
        )
    }

    editing?.let { app ->
        EditAppDialog(
            app = app,
            onSave = { limit ->
                state.setWeeklyLimit(app.id, limit)
                editing = null
            },
            onRemove = {
                state.removeWatchedApp(app.id)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun AddAppDialog(
    watchedIds: Set<String>,
    onAdd: (InstalledApp, AppCategory) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var category by remember { mutableStateOf(AppCategory.SHOPPING) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { getInstalledLaunchableApps(context) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add an app to watch") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Category", fontFamily = FigtreeFamily, fontSize = 12.sp, color = ColorText.copy(alpha = 0.7f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppCategory.entries.forEach { c ->
                        Text(
                            c.label,
                            fontFamily = FigtreeFamily, fontSize = 12.sp,
                            color = if (c == category) ColorBg else ColorText,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(if (c == category) ColorAccent else ColorSurface)
                                .clickable { category = c }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search apps") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val list = apps
                if (list == null) {
                    Text("Loading apps…", fontFamily = FigtreeFamily, fontSize = 13.sp)
                } else {
                    val q = query.trim()
                    val available = list.filter {
                        it.packageName !in watchedIds &&
                            (q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true))
                    }
                    if (available.isEmpty()) {
                        Text(
                            if (q.isEmpty()) "Every installed app is already watched." else "No app matches \"$q\".",
                            fontFamily = FigtreeFamily, fontSize = 13.sp,
                        )
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(available, key = { it.packageName }) { app ->
                            Text(
                                app.name,
                                modifier = Modifier.fillMaxWidth().clickable { onAdd(app, category) }.padding(vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun EditAppDialog(
    app: WatchedApp,
    onSave: (Int) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var limit by remember(app.id) {
        mutableFloatStateOf(app.weeklyLimit.toFloat().coerceIn(LIMIT_SLIDER_MIN, LIMIT_SLIDER_MAX))
    }
    var confirmRemove by remember(app.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(app.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (confirmRemove) {
                    Text(
                        "Stop watching ${app.name}? Its sessions and logged purchases are deleted too.",
                        fontFamily = FigtreeFamily, fontSize = 14.sp,
                    )
                } else {
                    Text("Weekly limit: ₹${formatRupees(limit.toInt())}", fontFamily = FigtreeFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Accent700)
                    Slider(
                        value = limit,
                        onValueChange = { limit = (it / 100).toInt() * 100f },
                        valueRange = LIMIT_SLIDER_MIN..LIMIT_SLIDER_MAX,
                        colors = SliderDefaults.colors(
                            thumbColor = ColorAccent,
                            activeTrackColor = ColorAccent,
                            inactiveTrackColor = Neutral300,
                            activeTickColor = androidx.compose.ui.graphics.Color.Transparent,
                            inactiveTickColor = androidx.compose.ui.graphics.Color.Transparent,
                        ),
                    )
                    Text(
                        "Crossing it makes the pause screen appear on every open, whatever your daily threshold.",
                        fontFamily = FigtreeFamily, fontSize = 12.sp, color = ColorText.copy(alpha = 0.6f),
                    )
                }
            }
        },
        confirmButton = {
            if (confirmRemove) {
                TextButton(onClick = onRemove) { Text("Remove") }
            } else {
                TextButton(onClick = { onSave(limit.toInt()) }) { Text("Save") }
            }
        },
        dismissButton = {
            if (confirmRemove) {
                TextButton(onClick = { confirmRemove = false }) { Text("Keep") }
            } else {
                TextButton(onClick = { confirmRemove = true }) { Text("Remove app") }
            }
        },
    )
}
