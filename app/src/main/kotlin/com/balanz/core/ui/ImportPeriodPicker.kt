package com.balanz.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.component.ToggleRow
import com.balanz.core.domain.CycleCalculator
import com.balanz.core.domain.ImportPeriod
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val pickedDay = DateTimeFormatter.ofPattern("d MMM yyyy")
private val shortDay = DateTimeFormatter.ofPattern("d MMM")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportPeriodPicker(selected: ImportPeriod, from: LocalDate?, monthStartDay: Int, onSelect: (ImportPeriod, LocalDate?) -> Unit, modifier: Modifier = Modifier) {
    var pickDate by remember { mutableStateOf(false) }
    // the month starts on payday so the chip names the real day instead of a word to decode
    val monthStart = remember(monthStartDay) { CycleCalculator(monthStartDay, ZoneId.systemDefault()).cycleAt(System.currentTimeMillis()).start }
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ImportPeriod.entries.filter { it != ImportPeriod.DATE }.forEach { p ->
            val label = if (p == ImportPeriod.CYCLE) "Since ${monthStart.format(shortDay)}" else p.label
            SoftChip(label, { onSelect(p, null) }, selected = p == selected)
        }
        val picked = selected == ImportPeriod.DATE && from != null
        SoftChip(if (picked) "From ${from?.format(pickedDay)}" else ImportPeriod.DATE.label, { pickDate = true }, selected = picked)
    }
    if (pickDate) ImportDateDialog(from ?: LocalDate.now(), { onSelect(ImportPeriod.DATE, it); pickDate = false }, { pickDate = false })
}

// years of old payments would bury the ones that still matter, so by default only this month asks for a category
@Composable
fun ReviewThisMonthRow(period: ImportPeriod, reviewOlder: Boolean, onReviewOlder: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    if (!period.reachesOlder) return
    ToggleRow(
        "Only review this month", !reviewOlder, { onReviewOlder(!it) }, modifier,
        subtitle = "Older payments go straight to History",
    )
}

// the material picker works in utc midnight so the date is converted at the edges, and nothing after today can be picked
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportDateDialog(current: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val today = remember { LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = current.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({ picker.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss() }) { Text("OK") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    ) { DatePicker(picker) }
}
