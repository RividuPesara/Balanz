package com.balanz.feature.settings.categories

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.common.formatLkr
import com.balanz.core.designsystem.component.ArchivedRow
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.CardShape
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.QuietButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SegmentedToggle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.ToggleRow
import com.balanz.core.designsystem.component.bleed
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.designsystem.theme.parseHex
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun CategoriesRoute(onBack: () -> Unit, viewModel: CategoriesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CategoriesScreen(
        state = state,
        onBack = onBack,
        onKind = viewModel::setKind,
        onReorder = viewModel::reorder,
        onNew = viewModel::startNew,
        onEdit = viewModel::edit,
    )
    state.editing?.let { draft ->
        CategorySheet(
            draft = draft,
            nameTaken = state.nameTaken,
            onChange = viewModel::onDraft,
            onDismiss = viewModel::dismissEdit,
            onSave = viewModel::saveDraft,
            onArchive = viewModel::setArchived,
            onDelete = viewModel::requestDelete,
        )
    }
    state.deleting?.let { req ->
        if (req.used == 0) DeleteCategoryDialog(req, { viewModel.confirmDelete(null) }, viewModel::cancelDelete)
        else MoveTransactionsDialog(req, viewModel::confirmDelete, viewModel::cancelDelete)
    }
    state.onlyOne?.let { OnlyCategoryDialog(it, viewModel::dismissOnlyOne) }
}

@Composable
fun CategoriesScreen(
    state: CategoriesState,
    onBack: () -> Unit,
    onKind: (CategoryKind) -> Unit,
    onReorder: (List<Long>) -> Unit,
    onNew: () -> Unit,
    onEdit: (Category) -> Unit,
    startShowingArchived: Boolean = false,
) {
    // local copy so rows move instantly while dragging and the database is written once on drop
    var rows by remember { mutableStateOf(state.active) }
    LaunchedEffect(state.active) { rows = state.active }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIndex = rows.indexOfFirst { it.id == from.key }
        val toIndex = rows.indexOfFirst { it.id == to.key }
        if (fromIndex >= 0 && toIndex >= 0) rows = rows.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
    }

    var showArchived by rememberSaveable { mutableStateOf(startShowingArchived) }
    SheetScaffold(header = { BalanzTopBar("Categories", onBack = onBack) }) {
        Column(Modifier.fillMaxSize()) {
            SegmentedToggle(
                listOf("Expense", "Income"),
                if (state.kind == CategoryKind.EXPENSE) 0 else 1,
                { onKind(if (it == 0) CategoryKind.EXPENSE else CategoryKind.INCOME) },
                Modifier.padding(horizontal = 16.dp),
            )
            Text(
                "Drag to change the order of chips in the inbox.",
                style = MaterialTheme.typography.bodySmall,
                color = Balanz.colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            ) {
                itemsIndexed(rows, key = { _, c -> c.id }) { index, category ->
                    ReorderableItem(reorderState, key = category.id) { dragging ->
                        // rows join into one card and only a dragged row lifts out as its own card
                        val shape = when {
                            dragging -> CardShape
                            rows.size == 1 -> CardShape
                            index == 0 -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
                            index == rows.lastIndex -> RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
                            else -> RectangleShape
                        }
                        Surface(
                            shape = shape,
                            color = Color.White,
                            modifier = Modifier.shadow(if (dragging) 10.dp else 0.dp, shape),
                        ) {
                          Column {
                            if (index > 0 && !dragging) RowDivider()
                            ListRow(
                                title = category.name,
                                subtitle = budgetLine(category),
                                leading = { CategoryBadge(category) },
                                trailing = {
                                    Icon(
                                        Icons.Rounded.DragHandle,
                                        "Drag to reorder",
                                        tint = Balanz.colors.muted,
                                        modifier = Modifier.draggableHandle(onDragStopped = { onReorder(rows.map { it.id }) }),
                                    )
                                },
                                onClick = { onEdit(category) },
                            )
                          }
                        }
                    }
                }
                if (state.archived.isNotEmpty()) {
                    item(key = "archived-title") { ArchivedRow(state.archived.size, showArchived) { showArchived = !showArchived } }
                }
                if (showArchived && state.archived.isNotEmpty()) {
                    item(key = "archived") {
                        BalanzCard(contentPadding = PaddingValues(0.dp), modifier = Modifier.alpha(0.6f)) {
                            state.archived.forEachIndexed { i, category ->
                                if (i > 0) RowDivider()
                                ListRow(category.name, subtitle = "Hidden from the inbox", leading = { CategoryBadge(category) }, onClick = { onEdit(category) })
                            }
                        }
                    }
                }
            }
            PrimaryButton("Add category", onNew, icon = Icons.Rounded.Add, modifier = Modifier.padding(16.dp).navigationBarsPadding())
        }
    }
}

private fun budgetLine(c: Category): String? = when {
    c.kind == CategoryKind.INCOME -> null
    c.monthlyBudgetCents != null -> (if (c.isFixed) "Fixed bill, " else "Budget ") + "${formatLkr(c.monthlyBudgetCents)} a month"
    c.isFixed -> "Fixed bill, no amount set"
    else -> "No budget set"
}

@Composable
private fun CategoryBadge(category: Category) {
    val tint = parseHex(category.colorHex)
    IconBadge(BalanzIcons.category(category.iconKey), tint = tint, container = tint.copy(alpha = 0.14f))
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CategorySheet(
    draft: CategoryDraft,
    nameTaken: String?,
    onChange: (CategoryDraft) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onArchive: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    ModalBottomSheet(onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)), containerColor = Balanz.colors.sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp).imePadding()) {
            Text(if (draft.id == 0L) "New category" else "Edit category", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            BalanzTextField(draft.name, { onChange(draft.copy(name = it)) }, "Name", isError = draft.name.isBlank() || nameTaken != null, supporting = nameTaken)
            if (draft.kind == CategoryKind.EXPENSE) {
                Spacer(Modifier.height(12.dp))
                BalanzTextField(
                    draft.budget, { onChange(draft.copy(budget = it)) }, "Monthly budget",
                    placeholder = "Optional",
                    prefix = "LKR ",
                    keyboardType = KeyboardType.Decimal,
                    isError = draft.budgetError != null,
                    supporting = draft.budgetError ?: "Leave empty to track without a limit",
                )
                Spacer(Modifier.height(4.dp))
                ToggleRow(
                    "Fixed bill",
                    draft.isFixed,
                    { onChange(draft.copy(isFixed = it)) },
                    subtitle = "Paid once a month, like rent. Left out of the daily amount",
                    modifier = Modifier.bleed(12.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text("Icon", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.muted)
            Spacer(Modifier.height(8.dp))
            val tint = parseHex(draft.colorHex)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BalanzIcons.categories.forEach { (key, icon) ->
                    val active = key == draft.iconKey
                    Surface(onClick = { onChange(draft.copy(iconKey = key)) }, shape = CircleShape, color = Color.Transparent) {
                        IconBadge(icon, size = 44.dp, tint = if (active) Color.White else tint, container = if (active) tint else Color.White)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Colour", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.muted)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CATEGORY_COLORS.forEach { hex ->
                    val active = hex.equals(draft.colorHex, ignoreCase = true)
                    Surface(
                        onClick = { onChange(draft.copy(colorHex = hex)) },
                        shape = CircleShape,
                        color = parseHex(hex),
                        modifier = Modifier.size(36.dp),
                    ) {
                        if (active) Box(Modifier.padding(3.dp).border(3.dp, Color.White, CircleShape))
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            PrimaryButton("Save", onSave, enabled = draft.isValid && nameTaken == null)
            if (draft.id != 0L) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    QuietButton(if (draft.isArchived) "Restore" else "Archive", { onArchive(!draft.isArchived) }, color = Balanz.colors.ink)
                    QuietButton("Delete", onDelete, color = Balanz.colors.expense)
                }
            }
        }
    }
}

@Composable
private fun DeleteCategoryDialog(req: DeleteRequest, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Delete ${req.category.name}?") },
        text = {
            Text(
                listOfNotNull(
                    "No payments use it yet.",
                    req.category.monthlyBudgetCents?.let { "Its budget of ${formatLkr(it)} a month is deleted with it." },
                    req.rules.category.takeIf { it.isNotEmpty() }?.let { "These category rules are deleted with it: ${it.joinToString()}." },
                    req.rules.bank.takeIf { it.isNotEmpty() }?.let { "These bank rules ask you for a category again: ${it.joinToString()}." },
                ).joinToString("\n\n"),
            )
        },
        confirmButton = { TextButton(onConfirm) { Text("Delete", color = Balanz.colors.expense) } },
        dismissButton = { TextButton(onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun OnlyCategoryDialog(category: Category, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Keep ${category.name} for now") },
        text = { Text("It's your only ${if (category.kind == CategoryKind.EXPENSE) "expense" else "income"} category. Add another one first, so payments have somewhere to go.") },
        confirmButton = { TextButton(onDismiss) { Text("OK") } },
    )
}

@Composable
private fun MoveTransactionsDialog(req: DeleteRequest, onConfirm: (Long) -> Unit, onCancel: () -> Unit) {
    // a move cannot be undone, so turning the phone must not change where it goes
    var target by rememberSaveable(req.category.id) { mutableStateOf(req.targets.firstOrNull()?.id) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Move ${req.used} ${if (req.used == 1) "transaction" else "transactions"}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("${req.category.name} has transactions. Pick where they should go.", color = Balanz.colors.muted)
                req.category.monthlyBudgetCents?.let {
                    Spacer(Modifier.height(8.dp))
                    Text("Its budget of ${formatLkr(it)} a month is deleted and not added to the other one.", color = Balanz.colors.muted)
                }
                Spacer(Modifier.height(8.dp))
                req.targets.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(target == c.id, role = Role.RadioButton) { target = c.id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = target == c.id, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
                        Text(c.name)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { target?.let(onConfirm) }, enabled = target != null) { Text("Move and delete") } },
        dismissButton = { TextButton(onCancel) { Text("Cancel") } },
    )
}
