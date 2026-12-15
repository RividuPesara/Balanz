package com.balanz.feature.rules

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.CardShape
import com.balanz.core.designsystem.component.CircleIconButton
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.model.SmsRule
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun RulesRoute(onBack: () -> Unit, onOpen: (Long?) -> Unit, onTester: () -> Unit, viewModel: RulesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RulesScreen(state, onBack, onOpen, onTester, viewModel::setEnabled, viewModel::reorder)
}

private sealed interface RulesRow {
    val key: Any
    data class Header(val sender: String) : RulesRow { override val key: Any = "h-$sender" }
    data class Item(val rule: SmsRule, val first: Boolean, val last: Boolean) : RulesRow { override val key: Any = rule.id }
}

private fun rows(groups: List<RuleGroup>): List<RulesRow> = groups.flatMap { g ->
    listOf(RulesRow.Header(g.sender)) + g.rules.mapIndexed { i, r -> RulesRow.Item(r, i == 0, i == g.rules.lastIndex) }
}

@Composable
fun RulesScreen(
    state: RulesState,
    onBack: () -> Unit,
    onOpen: (Long?) -> Unit,
    onTester: () -> Unit,
    onEnabled: (Long, Boolean) -> Unit,
    onReorder: (List<Long>) -> Unit,
) {
    // local copy so rows move while dragging and priorities are written once on drop
    var groups by remember { mutableStateOf(state.groups) }
    LaunchedEffect(state.groups) { groups = state.groups }
    val list = rows(groups)
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val a = groups.firstOrNull { g -> g.rules.any { it.id == from.key } } ?: return@rememberReorderableLazyListState
        // a rule only ever competes with rules from its own sender so it can't be dragged into another group
        if (a.rules.none { it.id == to.key }) return@rememberReorderableLazyListState
        val moved = a.rules.toMutableList().apply {
            add(indexOfFirst { it.id == to.key }, removeAt(indexOfFirst { it.id == from.key }))
        }
        groups = groups.map { if (it.sender == a.sender) it.copy(rules = moved) else it }
    }

    SheetScaffold(
        header = {
            BalanzTopBar("SMS rules", onBack = onBack, actions = { CircleIconButton(Icons.Outlined.Science, "Rule tester", onTester) })
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            if (!state.loading && groups.isEmpty()) {
                Spacer(Modifier.height(48.dp))
                EmptyState(
                    "No rules yet",
                    "Rules turn a bank's SMS into transactions. Add a rule by pasting one of its messages.",
                    icon = Icons.Rounded.Sms,
                    modifier = Modifier.weight(1f),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
                ) {
                    items(list, key = { it.key }) { row ->
                        when (row) {
                            is RulesRow.Header -> SectionTitle(row.sender, trailing = {
                                Text(
                                    "Checked top to bottom",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Balanz.colors.muted,
                                )
                            })
                            is RulesRow.Item -> ReorderableItem(reorderState, key = row.rule.id) { dragging ->
                                val shape = when {
                                    dragging || (row.first && row.last) -> CardShape
                                    row.first -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
                                    row.last -> RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
                                    else -> RectangleShape
                                }
                                Surface(shape = shape, color = Color.White, modifier = Modifier.shadow(if (dragging) 10.dp else 0.dp, shape)) {
                                    Column {
                                        if (!row.first && !dragging) RowDivider()
                                        RuleRow(
                                            rule = row.rule,
                                            subtitle = subtitle(row.rule, state.categoryNames),
                                            onClick = { onOpen(row.rule.id) },
                                            onEnabled = { onEnabled(row.rule.id, it) },
                                            handle = Modifier.draggableHandle(onDragStopped = {
                                                groups.firstOrNull { g -> g.rules.any { it.id == row.rule.id } }?.let { g -> onReorder(g.rules.map { it.id }) }
                                            }),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            PrimaryButton("New rule", { onOpen(null) }, icon = Icons.Rounded.Add, modifier = Modifier.padding(16.dp).navigationBarsPadding())
        }
    }
}

private fun subtitle(rule: SmsRule, categories: Map<Long, String>): String = buildList {
    add(rule.direction.label())
    rule.defaultCategoryId?.let { categories[it] }?.let(::add)
    if (rule.autoConfirm && !rule.askTransfer) add("auto-confirm")
    if (rule.askTransfer) add("asks if transfer")
}.joinToString(" · ")

@Composable
private fun RuleRow(rule: SmsRule, subtitle: String, onClick: () -> Unit, onEnabled: (Boolean) -> Unit, handle: Modifier) {
    val tint = rule.direction.tint()
    ListRow(
        title = rule.name,
        subtitle = subtitle,
        leading = { IconBadge(rule.direction.icon(), tint = tint, container = tint.copy(alpha = 0.12f)) },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = rule.isEnabled,
                    onCheckedChange = onEnabled,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = Balanz.colors.primary,
                        uncheckedTrackColor = Balanz.colors.surfaceMuted,
                        uncheckedBorderColor = Balanz.colors.outline,
                        uncheckedThumbColor = Balanz.colors.muted,
                    ),
                )
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Rounded.DragHandle, "Drag to reorder", tint = Balanz.colors.muted, modifier = handle)
            }
        },
        onClick = onClick,
    )
}
