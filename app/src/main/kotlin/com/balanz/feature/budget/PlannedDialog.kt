package com.balanz.feature.budget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.SegmentedToggle
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.ui.CategoryChip

@Composable
internal fun PlannedDialog(e: PlannedEdit, state: UpcomingState, vm: UpcomingViewModel) {
    if (e.original != null && e.confirmDelete) {
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            containerColor = Color.White,
            title = { Text("Delete ${e.original.name}?") },
            text = { Text("You will not be reminded about it anymore. Your payments stay in your history.") },
            confirmButton = { TextButton(vm::delete) { Text("Delete", color = Balanz.colors.expense) } },
            dismissButton = { TextButton(vm::cancelDelete) { Text("Cancel") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = vm::cancelEdit,
        containerColor = Color.White,
        title = { Text(if (e.original == null) "Add payment" else "Edit payment") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.cards.isNotEmpty()) SegmentedToggle(listOf("Payment", "Card bill"), if (e.isCard) 1 else 0, { i -> vm.change { it.copy(isCard = i == 1, showErrors = false) } })
                if (e.isCard) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.cards, key = { it.id }) { c -> SoftChip(c.name, selected = e.cardId == c.id, onClick = { vm.change { it.copy(cardId = c.id) } }) }
                    }
                    if (e.showErrors && e.cardId == null) Text("Pick a card", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.expense)
                } else {
                    BalanzTextField(
                        e.name, { t -> vm.change { it.copy(name = t) } }, "Name",
                        placeholder = "Rent",
                        isError = e.showErrors && e.name.isBlank(),
                    )
                }
                BalanzTextField(
                    e.amount, { t -> vm.change { it.copy(amount = t) } }, if (e.isCard) "Amount, if it is always the same" else "Amount",
                    prefix = "LKR ",
                    keyboardType = KeyboardType.Decimal,
                    isError = e.showErrors && e.amountError,
                )
                BalanzTextField(
                    e.day, { t -> vm.change { it.copy(day = t) } }, "Day of the month it is due",
                    placeholder = "1 to 31",
                    keyboardType = KeyboardType.Number,
                    isError = e.showErrors && e.dayOfMonth == null,
                    supporting = if (e.showErrors && e.dayOfMonth == null) "Enter a day from 1 to 31" else null,
                )
                if (!e.isCard) {
                    Column {
                        Text("Category", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted, modifier = Modifier.padding(start = 4.dp))
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(state.pickable, key = { it.id }) { c ->
                                CategoryChip(c, { vm.change { it.copy(categoryId = if (it.categoryId == c.id) null else c.id) } }, selected = e.categoryId == c.id)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(vm::save) { Text("Save") } },
        dismissButton = {
            Row {
                if (e.original != null) TextButton(vm::askDelete) { Text("Delete", color = Balanz.colors.expense) }
                TextButton(vm::cancelEdit) { Text("Cancel") }
            }
        },
    )
}
