package com.balanz.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.balanz.core.designsystem.theme.Balanz

@Composable
fun SegmentedToggle(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val active = index == selected
            val bg by animateColorAsState(if (active) Balanz.colors.ink else Color.Transparent, label = "segment")
            Surface(
                onClick = { onSelect(index) },
                shape = RoundedCornerShape(10.dp),
                color = bg,
                modifier = Modifier.weight(1f).heightIn(min = 38.dp),
            ) {
                Box(Modifier.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                    val style = MaterialTheme.typography.bodyMedium
                    // the largest text size only fits a third of the screen when it shrinks a little
                    Text(
                        label, style = style, color = if (active) Color.White else Balanz.colors.ink, maxLines = 1,
                        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize),
                    )
                }
            }
        }
    }
}

@Composable
fun SoftChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    accent: Color = Balanz.colors.primary,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) accent else Balanz.colors.primaryContainer,
        // a narrower chip is padded out to the touch size and looks out of line
        modifier = modifier.widthIn(min = 48.dp),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            val content = if (selected) Color.White else accent
            if (icon != null) {
                Icon(icon, null, tint = content, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = content)
        }
    }
}

@Composable
fun BalanzTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supporting: String? = null,
    isError: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    minLines: Int = 1,
    prefix: String? = null,
) {
    val text = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp)
    Column(modifier.fillMaxWidth()) {
        if (label.isNotEmpty()) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        }
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder?.let { { Text(it, style = text) } },
            prefix = prefix?.let { { Text(it, style = text, color = Balanz.colors.muted) } },
            isError = isError,
            singleLine = singleLine,
            minLines = minLines,
            textStyle = text,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                errorContainerColor = Color.White,
                unfocusedBorderColor = Balanz.colors.outline,
                focusedBorderColor = Balanz.colors.ink,
                unfocusedPlaceholderColor = Balanz.colors.muted,
                focusedPlaceholderColor = Balanz.colors.muted,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        if (supporting != null) {
            Text(
                supporting,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = if (isError) Balanz.colors.expense else Balanz.colors.muted,
                modifier = Modifier.padding(start = 4.dp, top = 6.dp),
            )
        }
    }
}

@Composable
fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, subtitle: String? = null) {
    ListRow(
        title = title,
        subtitle = subtitle,
        // it explains what the switch does, so it is never cut short
        subtitleLines = Int.MAX_VALUE,
        // the row is the switch, so a screen reader says its name and not just on or off
        modifier = modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange),
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = Balanz.colors.primary,
                    uncheckedTrackColor = Balanz.colors.surfaceMuted,
                    uncheckedBorderColor = Balanz.colors.outline,
                    uncheckedThumbColor = Balanz.colors.muted,
                ),
            )
        },
    )
}

// lets a scrolling row run under its parent's side padding so items slide out at the edge instead of stopping short
fun Modifier.bleed(inset: Dp) = layout { measurable, constraints ->
    val extra = inset.roundToPx() * 2
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + extra, maxWidth = constraints.maxWidth + extra))
    layout(placeable.width - extra, placeable.height) { placeable.place(-extra / 2, 0) }
}
