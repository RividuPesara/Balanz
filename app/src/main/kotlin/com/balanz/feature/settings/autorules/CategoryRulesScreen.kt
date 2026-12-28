package com.balanz.feature.settings.autorules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.formatMoney
import com.balanz.core.common.toCentsOrNull
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.CategoryRuleRepo
import com.balanz.core.designsystem.component.BalanzCard
import com.balanz.core.designsystem.component.BalanzTextField
import com.balanz.core.designsystem.component.BalanzTopBar
import com.balanz.core.designsystem.component.CircleIconButton
import com.balanz.core.designsystem.component.EmptyState
import com.balanz.core.designsystem.component.IconBadge
import com.balanz.core.designsystem.component.ListRow
import com.balanz.core.designsystem.component.PrimaryButton
import com.balanz.core.designsystem.component.RowDivider
import com.balanz.core.designsystem.component.SectionTitle
import com.balanz.core.designsystem.component.SegmentedToggle
import com.balanz.core.designsystem.component.SheetScaffold
import com.balanz.core.designsystem.component.SoftChip
import com.balanz.core.designsystem.icon.BalanzIcons
import com.balanz.core.designsystem.theme.Balanz
import com.balanz.core.designsystem.theme.parseHex
import com.balanz.core.domain.CategoryRuleMatcher
import com.balanz.core.model.Account
import com.balanz.core.model.Category
import com.balanz.core.model.CategoryKind
import com.balanz.core.model.CategoryRule
import com.balanz.core.model.RuleCondition
import com.balanz.core.model.RuleField
import com.balanz.core.model.RuleOp
import com.balanz.core.sms.AutoFiler
import com.balanz.core.ui.CategoryChip
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConditionDraft(
    val field: RuleField = RuleField.AMOUNT,
    val op: RuleOp = RuleOp.EQ,
    val first: String = "",
    val second: String = "",
    val text: String = "",
    val accountId: Long? = null,
) {
    fun toCondition(): RuleCondition = when (field) {
        RuleField.AMOUNT -> RuleCondition(field, op, first.toCentsOrNull(), second.toCentsOrNull().takeIf { op == RuleOp.BETWEEN })
        RuleField.DAY_OF_MONTH -> RuleCondition(field, op, day(first), day(second).takeIf { op == RuleOp.BETWEEN })
        RuleField.ACCOUNT -> RuleCondition(field, RuleOp.IS, accountId)
        RuleField.SMS_TEXT, RuleField.SHOP -> RuleCondition(field, RuleOp.CONTAINS, text = text.trim())
    }

    val valid: Boolean get() = CategoryRuleMatcher.isComplete(toCondition())

    companion object {
        private fun day(s: String) = s.trim().toLongOrNull()?.takeIf { it in 1..31 }

        fun of(c: RuleCondition) = ConditionDraft(
            field = c.field,
            op = c.op,
            first = when (c.field) {
                RuleField.AMOUNT -> c.number?.let { formatMoney(it) }.orEmpty()
                RuleField.DAY_OF_MONTH -> c.number?.toString().orEmpty()
                else -> ""
            },
            second = when (c.field) {
                RuleField.AMOUNT -> c.number2?.let { formatMoney(it) }.orEmpty()
                RuleField.DAY_OF_MONTH -> c.number2?.toString().orEmpty()
                else -> ""
            },
            text = c.text.orEmpty(),
            accountId = c.number.takeIf { c.field == RuleField.ACCOUNT },
        )
    }
}

data class RuleDraft(
    val id: Long? = null,
    val name: String = "",
    val kind: CategoryKind = CategoryKind.EXPENSE,
    val categoryId: Long? = null,
    val matchAll: Boolean = true,
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
    val conditions: List<ConditionDraft> = listOf(ConditionDraft()),
    val showErrors: Boolean = false,
    val confirmDelete: Boolean = false,
) {
    val nameError: Boolean get() = name.isBlank()
    val categoryError: Boolean get() = categoryId == null
    val valid: Boolean get() = !nameError && !categoryError && conditions.all { it.valid }

    fun toRule(): CategoryRule = CategoryRule(
        id = id ?: 0,
        name = name.trim(),
        categoryId = requireNotNull(categoryId),
        conditions = conditions.map { it.toCondition() },
        matchAll = matchAll,
        enabled = enabled,
        sortOrder = sortOrder,
    )

    companion object {
        fun of(rule: CategoryRule, kind: CategoryKind) = RuleDraft(
            id = rule.id,
            name = rule.name,
            kind = kind,
            categoryId = rule.categoryId,
            matchAll = rule.matchAll,
            enabled = rule.enabled,
            sortOrder = rule.sortOrder,
            conditions = rule.conditions.map(ConditionDraft::of),
        )
    }
}

data class CategoryRulesState(
    val loading: Boolean = true,
    val rules: List<CategoryRule> = emptyList(),
    val categories: List<Category> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val draft: RuleDraft? = null,
    val message: String? = null,
)

@HiltViewModel
class CategoryRulesViewModel @Inject constructor(
    private val rules: CategoryRuleRepo,
    private val autoFiler: AutoFiler,
    categories: CategoryRepo,
    accounts: AccountRepo,
) : ViewModel() {

    private val draft = MutableStateFlow<RuleDraft?>(null)
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<CategoryRulesState> = combine(rules.observeAll(), categories.observeAll(), accounts.observeActive(), draft, message) { r, c, a, d, m ->
        CategoryRulesState(false, r, c, a, d, m)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryRulesState())

    fun startAdd() = draft.update { RuleDraft() }

    fun open(rule: CategoryRule) {
        val kind = state.value.categories.firstOrNull { it.id == rule.categoryId }?.kind ?: CategoryKind.EXPENSE
        draft.value = RuleDraft.of(rule, kind)
    }

    fun edit(block: (RuleDraft) -> RuleDraft) = draft.update { it?.let(block) }

    fun editCondition(index: Int, block: (ConditionDraft) -> ConditionDraft) = edit { d ->
        d.copy(conditions = d.conditions.mapIndexed { i, c -> if (i == index) block(c) else c })
    }

    fun addCondition() = edit { it.copy(conditions = it.conditions + ConditionDraft()) }

    fun removeCondition(index: Int) = edit { it.copy(conditions = it.conditions.filterIndexed { i, _ -> i != index }) }

    fun cancel() = draft.update { null }

    fun save() {
        val d = draft.value ?: return
        if (!d.valid) {
            draft.update { it?.copy(showErrors = true) }
            return
        }
        draft.value = null
        viewModelScope.launch {
            val rule = d.toRule()
            val filed = if (d.id == null) autoFiler.addRule(rule) else autoFiler.updateRule(rule)
            if (filed > 0) message.value = "Saved. It also filed ${waiting(filed)}."
        }
    }

    fun setEnabled(rule: CategoryRule, on: Boolean) {
        viewModelScope.launch {
            if (!on) {
                rules.setEnabled(rule.id, false)
                return@launch
            }
            val filed = autoFiler.updateRule(rule.copy(enabled = true))
            if (filed > 0) message.value = "Turned on. It filed ${waiting(filed)}."
        }
    }

    fun askDelete() = edit { it.copy(confirmDelete = true) }

    fun cancelDelete() = edit { it.copy(confirmDelete = false) }

    fun delete() {
        val id = draft.value?.id ?: return
        draft.value = null
        viewModelScope.launch { rules.delete(id) }
    }

    fun dismissMessage() = message.update { null }

    private fun waiting(n: Int) = if (n == 1) "1 waiting payment" else "$n waiting payments"
}

@Composable
fun CategoryRulesRoute(onBack: () -> Unit, viewModel: CategoryRulesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val d = state.draft
    if (d == null) {
        CategoryRulesScreen(state, onBack, viewModel::startAdd, viewModel::open, viewModel::setEnabled)
    } else {
        BackHandler(onBack = viewModel::cancel)
        RuleEditor(
            d, state.categories, state.accounts,
            RuleEditorActions(viewModel::edit, viewModel::editCondition, viewModel::addCondition, viewModel::removeCondition, viewModel::save, viewModel::cancel, viewModel::askDelete),
        )
        if (d.confirmDelete) {
            AlertDialog(
                onDismissRequest = viewModel::cancelDelete,
                containerColor = Color.White,
                title = { Text("Delete this rule?") },
                text = { Text("Payments it already filed stay where they are. New ones it would have filed will wait in the inbox.") },
                confirmButton = { TextButton(viewModel::delete) { Text("Delete", color = Balanz.colors.expense) } },
                dismissButton = { TextButton(viewModel::cancelDelete) { Text("Cancel") } },
            )
        }
    }
    state.message?.let { msg ->
        AlertDialog(
            onDismissRequest = viewModel::dismissMessage,
            containerColor = Color.White,
            text = { Text(msg) },
            confirmButton = { TextButton(viewModel::dismissMessage) { Text("OK") } },
        )
    }
}

private fun opSymbol(op: RuleOp) = when (op) {
    RuleOp.EQ, RuleOp.IS -> "="
    RuleOp.GT -> ">"
    RuleOp.GTE -> "≥"
    RuleOp.LT -> "<"
    RuleOp.LTE -> "≤"
    RuleOp.BETWEEN -> "between"
    RuleOp.CONTAINS -> "contains"
}

fun describe(c: RuleCondition, accountNames: Map<Long, String>): String = when (c.field) {
    RuleField.AMOUNT -> if (c.op == RuleOp.BETWEEN) "amount ${formatMoney(c.number ?: 0)} to ${formatMoney(c.number2 ?: 0)}" else "amount ${opSymbol(c.op)} ${formatMoney(c.number ?: 0)}"
    RuleField.DAY_OF_MONTH -> if (c.op == RuleOp.BETWEEN) "day ${c.number} to ${c.number2}" else "day ${opSymbol(c.op)} ${c.number}"
    RuleField.ACCOUNT -> "account is ${c.number?.let(accountNames::get) ?: "a removed account"}"
    RuleField.SMS_TEXT -> "SMS has \"${c.text}\""
    RuleField.SHOP -> "shop has \"${c.text}\""
}

fun describe(rule: CategoryRule, accountNames: Map<Long, String>): String =
    if (rule.conditions.isEmpty()) {
        "Every payment"
    } else {
        rule.conditions.joinToString(if (rule.matchAll) " and " else " or ") { describe(it, accountNames) }.replaceFirstChar { it.uppercase() }
    }

@Composable
fun CategoryRulesScreen(
    state: CategoryRulesState,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (CategoryRule) -> Unit,
    onEnabled: (CategoryRule, Boolean) -> Unit,
) {
    val categoryById = state.categories.associateBy { it.id }
    val accountNames = state.accounts.associate { it.id to it.name }
    SheetScaffold(header = { BalanzTopBar("Category rules", onBack = onBack) }) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                Text(
                    "Rules file payments into a category and confirm them. They run top to bottom and the first that fits wins. A bank rule's own category always comes first.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Balanz.colors.muted,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 12.dp),
                )
                if (!state.loading && state.rules.isEmpty()) {
                    EmptyState("No category rules yet", "Add one here, or pick the same category for the same amount twice in the Inbox.", icon = Icons.Outlined.AutoAwesome)
                } else if (state.rules.isNotEmpty()) {
                    BalanzCard(contentPadding = PaddingValues(0.dp)) {
                        state.rules.forEachIndexed { i, rule ->
                            if (i > 0) RowDivider()
                            val category = categoryById[rule.categoryId]
                            val tint = category?.let { parseHex(it.colorHex) } ?: Balanz.colors.muted
                            ListRow(
                                rule.name,
                                subtitle = describe(rule, accountNames) + " → " + (category?.name ?: "deleted category"),
                                leading = { IconBadge(BalanzIcons.category(category?.iconKey), tint = tint, container = tint.copy(alpha = 0.12f)) },
                                trailing = { Switch(rule.enabled, { onEnabled(rule, it) }, Modifier.semantics { contentDescription = "Use ${rule.name}" }) },
                                onClick = { onOpen(rule) },
                            )
                        }
                    }
                }
            }
            PrimaryButton("New rule", onAdd, icon = Icons.Rounded.Add, modifier = Modifier.padding(16.dp).navigationBarsPadding())
        }
    }
}

class RuleEditorActions(
    val edit: ((RuleDraft) -> RuleDraft) -> Unit = {},
    val condition: (Int, (ConditionDraft) -> ConditionDraft) -> Unit = { _, _ -> },
    val addCondition: () -> Unit = {},
    val removeCondition: (Int) -> Unit = {},
    val save: () -> Unit = {},
    val cancel: () -> Unit = {},
    val delete: () -> Unit = {},
)

private val fieldLabels = listOf(
    RuleField.AMOUNT to "Amount",
    RuleField.ACCOUNT to "Account",
    RuleField.DAY_OF_MONTH to "Day of month",
    RuleField.SMS_TEXT to "SMS text",
    RuleField.SHOP to "Shop name",
)

private val compareOps = listOf(RuleOp.EQ, RuleOp.GT, RuleOp.GTE, RuleOp.LT, RuleOp.LTE, RuleOp.BETWEEN)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuleEditor(d: RuleDraft, categories: List<Category>, accounts: List<Account>, actions: RuleEditorActions) {
    SheetScaffold(
        header = {
            BalanzTopBar(
                if (d.id == null) "New rule" else "Edit rule",
                onBack = actions.cancel,
                actions = { if (d.id != null) CircleIconButton(Icons.Outlined.DeleteOutline, "Delete rule", actions.delete, tint = Balanz.colors.expense) },
            )
        },
    ) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                BalanzTextField(
                    d.name, { t -> actions.edit { it.copy(name = t) } }, "Rule name",
                    placeholder = "Rent at the start of the month",
                    isError = d.showErrors && d.nameError,
                    supporting = if (d.showErrors && d.nameError) "Give the rule a name" else null,
                )
                Spacer(Modifier.height(14.dp))
                // a category only fits one side so switching sides drops it
                SegmentedToggle(listOf("Money out", "Money in"), if (d.kind == CategoryKind.EXPENSE) 0 else 1, { i ->
                    actions.edit { it.copy(kind = if (i == 0) CategoryKind.EXPENSE else CategoryKind.INCOME, categoryId = null) }
                })

                SectionTitle("When")
                SegmentedToggle(listOf("All of these", "Any of these"), if (d.matchAll) 0 else 1, { i -> actions.edit { it.copy(matchAll = i == 0) } })
                d.conditions.forEachIndexed { i, c ->
                    Spacer(Modifier.height(10.dp))
                    ConditionCard(c, accounts, d.showErrors, { block -> actions.condition(i, block) }, { actions.removeCondition(i) })
                }
                Spacer(Modifier.height(10.dp))
                SoftChip("Add condition", actions.addCondition, icon = Icons.Rounded.Add)
                if (d.conditions.isEmpty()) {
                    Text(
                        "With no conditions every ${if (d.kind == CategoryKind.EXPENSE) "payment out" else "payment in"} goes to this category.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Balanz.colors.warning,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                    )
                }

                SectionTitle(if (d.showErrors && d.categoryError) "File as (pick one)" else "File as")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.filter { it.kind == d.kind && (!it.isArchived || it.id == d.categoryId) }.forEach { c ->
                        CategoryChip(c, { actions.edit { it.copy(categoryId = c.id) } }, selected = d.categoryId == c.id)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            PrimaryButton("Save rule", actions.save, modifier = Modifier.padding(16.dp).navigationBarsPadding())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConditionCard(
    c: ConditionDraft,
    accounts: List<Account>,
    showErrors: Boolean,
    edit: ((ConditionDraft) -> ConditionDraft) -> Unit,
    onRemove: () -> Unit,
) {
    val error = showErrors && !c.valid
    BalanzCard(contentPadding = PaddingValues(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("If", style = MaterialTheme.typography.titleSmall, color = Balanz.colors.ink, modifier = Modifier.weight(1f))
            CircleIconButton(Icons.Rounded.Close, "Remove condition", onRemove, container = Balanz.colors.surfaceMuted, tint = Balanz.colors.inkSecondary)
        }
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            fieldLabels.forEach { (field, label) ->
                SoftChip(label, {
                    edit {
                        ConditionDraft(
                            field = field,
                            op = when (field) {
                                RuleField.ACCOUNT -> RuleOp.IS
                                RuleField.SMS_TEXT, RuleField.SHOP -> RuleOp.CONTAINS
                                else -> RuleOp.EQ
                            },
                        )
                    }
                }, selected = c.field == field, accent = Balanz.colors.ink)
            }
        }
        Spacer(Modifier.height(10.dp))
        when (c.field) {
            RuleField.AMOUNT, RuleField.DAY_OF_MONTH -> {
                val money = c.field == RuleField.AMOUNT
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    compareOps.forEach { op -> SoftChip(opSymbol(op), { edit { it.copy(op = op) } }, selected = c.op == op) }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BalanzTextField(
                        c.first, { t -> edit { it.copy(first = t) } }, if (money) "Amount" else "Day",
                        modifier = Modifier.weight(1f),
                        prefix = if (money) "LKR " else null,
                        placeholder = if (money) null else "1 to 31",
                        keyboardType = if (money) KeyboardType.Decimal else KeyboardType.Number,
                        isError = error,
                    )
                    if (c.op == RuleOp.BETWEEN) {
                        Text("and", style = MaterialTheme.typography.bodyMedium, color = Balanz.colors.muted, modifier = Modifier.padding(horizontal = 8.dp))
                        BalanzTextField(
                            c.second, { t -> edit { it.copy(second = t) } }, if (money) "Amount" else "Day",
                            modifier = Modifier.weight(1f),
                            prefix = if (money) "LKR " else null,
                            keyboardType = if (money) KeyboardType.Decimal else KeyboardType.Number,
                            isError = error,
                        )
                    }
                }
                if (error) {
                    Text(
                        if (money) "Enter an amount" else "Use a day from 1 to 31",
                        style = MaterialTheme.typography.bodySmall,
                        color = Balanz.colors.expense,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                    )
                }
            }
            RuleField.ACCOUNT -> {
                Text(if (error) "Pick an account" else "Is", style = MaterialTheme.typography.bodySmall, color = if (error) Balanz.colors.expense else Balanz.colors.muted)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    accounts.forEach { a -> SoftChip(a.name, { edit { it.copy(accountId = a.id) } }, icon = BalanzIcons.account(a.iconKey), selected = c.accountId == a.id) }
                }
            }
            RuleField.SMS_TEXT, RuleField.SHOP -> {
                BalanzTextField(
                    c.text, { t -> edit { it.copy(text = t) } }, "Contains",
                    modifier = Modifier.padding(end = 6.dp),
                    placeholder = if (c.field == RuleField.SMS_TEXT) "POS/ATM" else "KEELLS",
                    isError = error,
                    supporting = if (error) "Use at least ${CategoryRuleMatcher.MIN_TEXT_CHARS} letters" else null,
                )
            }
        }
    }
}
