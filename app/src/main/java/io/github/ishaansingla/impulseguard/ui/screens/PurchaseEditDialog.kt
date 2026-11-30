package io.github.ishaansingla.impulseguard.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ishaansingla.impulseguard.model.PurchaseLogEntry
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.model.formatRupees
import io.github.ishaansingla.impulseguard.model.tagLabel
import io.github.ishaansingla.impulseguard.ui.components.PrimaryButton
import io.github.ishaansingla.impulseguard.ui.components.SecondaryButton
import io.github.ishaansingla.impulseguard.ui.theme.ColorText
import io.github.ishaansingla.impulseguard.ui.theme.FigtreeFamily

/** Retag or delete a logged purchase. Deleting asks once more, since it can't be undone. */
@Composable
fun PurchaseEditDialog(
    entry: PurchaseLogEntry,
    onRetag: (PurchaseTag) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmDelete by remember(entry.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("₹${formatRupees(entry.amount)} at ${entry.appName}") },
        text = {
            if (confirmDelete) {
                Text(
                    "Delete this purchase? Your totals and streak will be recalculated without it.",
                    fontFamily = FigtreeFamily, fontSize = 14.sp,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Currently tagged ${tagLabel(entry.tag).lowercase()}. Change it to:",
                        fontFamily = FigtreeFamily, fontSize = 13.sp, color = ColorText.copy(alpha = 0.7f),
                    )
                    PurchaseTag.entries.filter { it != entry.tag }.forEachIndexed { i, tag ->
                        val label = tagLabel(tag)
                        if (i == 0) {
                            PrimaryButton(text = label, onClick = { onRetag(tag) }, modifier = Modifier.fillMaxWidth())
                        } else {
                            SecondaryButton(text = label, onClick = { onRetag(tag) }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (confirmDelete) {
                TextButton(onClick = onDelete) { Text("Delete") }
            } else {
                TextButton(onClick = onDismiss) { Text("Done") }
            }
        },
        dismissButton = {
            if (confirmDelete) {
                TextButton(onClick = { confirmDelete = false }) { Text("Keep") }
            } else {
                TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
            }
        },
    )
}
