package io.github.ishaansingla.impulseguard.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.model.WatchedApp
import io.github.ishaansingla.impulseguard.ui.components.GhostButton
import io.github.ishaansingla.impulseguard.ui.components.PrimaryButton
import io.github.ishaansingla.impulseguard.ui.theme.Accent700
import io.github.ishaansingla.impulseguard.ui.theme.ColorAccent
import io.github.ishaansingla.impulseguard.ui.theme.ColorBg
import io.github.ishaansingla.impulseguard.ui.theme.ColorDivider
import io.github.ishaansingla.impulseguard.ui.theme.ColorSurface
import io.github.ishaansingla.impulseguard.ui.theme.ColorText
import io.github.ishaansingla.impulseguard.ui.theme.FigtreeFamily
import io.github.ishaansingla.impulseguard.ui.theme.HeadingSm
import io.github.ishaansingla.impulseguard.ui.theme.Radius
import io.github.ishaansingla.impulseguard.viewmodel.LogSheetState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PurchaseLogSheet(
    sheet: LogSheetState,
    apps: List<WatchedApp>,
    sheetState: SheetState,
    onChange: ((LogSheetState) -> LogSheetState) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = ColorBg, dragHandle = null) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 22.dp, vertical = 16.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(ColorDivider),
            )
            Text("Planned, or impulse?", style = HeadingSm.copy(fontSize = 19.sp), color = ColorText)

            Label("Where")
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                apps.forEach { app ->
                    Chip(
                        text = app.name,
                        selected = sheet.appId == app.id,
                        onClick = { onChange { it.copy(appId = app.id) } },
                    )
                }
            }

            Label("Amount (₹)")
            OutlinedTextField(
                value = sheet.amountText,
                onValueChange = { text -> onChange { it.copy(amountText = text.filter(Char::isDigit).take(8)) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(Radius.pill),
                isError = sheet.error != null,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ColorSurface,
                    unfocusedContainerColor = ColorSurface,
                    focusedBorderColor = ColorAccent,
                    unfocusedBorderColor = ColorDivider,
                ),
                modifier = Modifier.fillMaxWidth().testTag("amount_field"),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.pill))
                    .border(1.dp, ColorDivider, RoundedCornerShape(Radius.pill)),
            ) {
                SegOption("Planned", sheet.tag == PurchaseTag.PLANNED, Modifier.weight(1f)) {
                    onChange { it.copy(tag = PurchaseTag.PLANNED) }
                }
                SegOption("Impulse", sheet.tag == PurchaseTag.IMPULSE, Modifier.weight(1f)) {
                    onChange { it.copy(tag = PurchaseTag.IMPULSE) }
                }
            }

            sheet.error?.let {
                Text(it, fontFamily = FigtreeFamily, fontSize = 12.5.sp, color = Accent700, modifier = Modifier.testTag("log_error"))
            }

            PrimaryButton(
                text = if (sheet.submitting) "Saving…" else "Log it",
                onClick = onSubmit,
                modifier = Modifier.fillMaxWidth().testTag("log_submit"),
            )
            GhostButton(text = "Cancel", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, fontFamily = FigtreeFamily, fontSize = 12.sp, color = ColorText.copy(alpha = 0.7f))
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        fontFamily = FigtreeFamily, fontSize = 13.sp,
        color = if (selected) ColorBg else ColorText,
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(if (selected) ColorAccent else ColorSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun SegOption(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clickable(onClick = onClick)
            .background(if (selected) ColorAccent else androidx.compose.ui.graphics.Color.Transparent)
            .padding(vertical = 10.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontFamily = FigtreeFamily, fontSize = 13.sp, color = if (selected) ColorBg else ColorText)
    }
}
