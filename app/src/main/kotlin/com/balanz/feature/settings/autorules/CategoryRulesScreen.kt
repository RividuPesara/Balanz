package com.balanz.feature.settings.autorules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.balanz.core.common.formatLkr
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
import com.balanz.core.model.CategoryRuleType
import com.balanz.core.model.Direction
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

data class RuleDraft(
    val type: CategoryRuleType = CategoryRuleType.MERCHANT,
    val direction: Direction = Direction.OUT,
    val text: String = "",
    val amount: String = "",
    val accountId: Long? = null,
    val categoryId: Long? = null,
    val showErrors: Boolean = false,
) {
    val amountCents: Long? get() = amount.toCentsOrNull()?.takeIf { it > 0 }
    val textError: Boolean get() = type == CategoryRuleType.MERCHANT && text.trim().length < CategoryRuleMatcher.MIN_MERCHANT_CHARS
    val amountError: Boolean get() = type == CategoryRuleType.AMOUNT && amountCents == null
    val categoryError: Boolean get() = categoryId == null
    val valid: Boolean get() = !textError && !amountError && !categoryError

    fun toRule(): CategoryRule = CategoryRule(
        type = type,
        direction = direction,
        categoryId = requireNotNull(categoryId),
        accountId = accountId.takeIf { type == CategoryRuleType.AMOUNT },
        amountCents = amountCents.takeIf { type == CategoryRuleType.AMOUNT },
        merchantText = text.trim().takeIf { type == CategoryRuleType.MERCHANT },
    )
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

    fun edit(block: (RuleDraft) -> RuleDraft) = draft.update { it?.let(block) }

    fun cancel() = draft.update { null }

    fun save() {
        val d = draft.value ?: return
        if (!d.valid) {
            draft.update { it?.copy(showErrors = true) }
            return
        }
        draft.value = null
        viewModelScope.launch {
            val filed = autoFiler.addRule(d.toRule())
            if (filed > 0) message.value = "Rule added. It also filed ${if (filed == 1) "1 waiting payment" else "$filed waiting payments"}."
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch { rules.delete(id) }
    }

    fun dismissMessage() = message.update { null }
}

@Composable
fun CategoryRulesRoute(onBack: () -> Unit, viewModel: CategoryRulesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CategoryRulesScreen(state, onBack, viewModel::startAdd, viewModel::delete)
    state.draft?.let { d -> AddRuleDialog(d, state.categories, state.accounts, viewModel::edit, viewModel::save, viewModel::cancel) }
    state.message?.let { msg ->
        AlertDialog(
            onDismissRequest = viewModel::dismissMessage,
            containerColor = Color.White,
            text = { Text(msg) },
            confirmButton = { TextButton(viewModel::dismissMessage) { Text("OK") } },
        )
    }
}

fun describe(rule: CategoryRule, accountNames: Map<Long, String>): String = when (rule.type) {
    CategoryRuleType.MERCHANT -> "Shop name contains \"${rule.merchantText}\""
    CategoryRuleType.AMOUNT -> buildString {
        append(if (rule.direction == Direction.OUT) "Exactly ${formatLkr(rule.amountCents ?: 0)} out" else "Exactly ${formatLkr(rule.amountCents ?: 0)} in")
        rule.accountId?.let(accountNames::get)?.let { append(if (rule.direction == Direction.OUT) " of $it" else " to $it") }
    }
}

@Composable
fun CategoryRulesScreen(state: CategoryRulesState, onBack: () -> Unit, onAdd: () -> Unit, onDelete: (Long) -> Unit) {
    val categoryById = state.categories.associateBy { it.id }
    val accountNames = state.accounts.associate { it.id to it.name }
    SheetScaffold(header = { BalanzTopBar("Category rules", onBack = onBack) }) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                Text(
                    "Payments that match a rule get their category and are confirmed straight away. A bank rule's own default category always wins.",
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
                                category?.name ?: "Deleted category",
                                subtitle = describe(rule, accountNames),
                                leading = { IconBadge(BalanzIcons.category(category?.iconKey), tint = tint, container = tint.copy(alpha = 0.12f)) },
                                trailing = { CircleIconButton(Icons.Outlined.DeleteOutline, "Delete rule", { onDelete(rule.id) }, tint = Balanz.colors.expense) },
                            )
                        }
                    }
                }
            }
            PrimaryButton("New rule", onAdd, icon = Icons.Rounded.Add, modifier = Modifier.padding(16.dp).navigationBarsPadding())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddRuleDialog(
    d: RuleDraft,
    categories: List<Category>,
    accounts: List<Account>,
    edit: ((RuleDraft) -> RuleDraft) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val kind = if (d.direction == Direction.OUT) CategoryKind.EXPENSE else CategoryKind.INCOME
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Color.White,
        title = { Text("New category rule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SegmentedToggle(listOf("Shop name", "Exact amount"), d.type.ordinal, { i -> edit { it.copy(type = CategoryRuleType.entries[i]) } })
                Spacer(Modifier.height(10.dp))
                // a category only fits one side so switching sides drops it
                SegmentedToggle(listOf("Money out", "Money in"), if (d.direction == Direction.OUT) 0 else 1, { i ->
                    edit { it.copy(direction = if (i == 0) Direction.OUT else Direction.IN, categoryId = null) }
                })
                Spacer(Modifier.height(12.dp))
                if (d.type == CategoryRuleType.MERCHANT) {
                    BalanzTextField(
                        d.text, { t -> edit { it.copy(text = t) } }, "Shop name contains",
                        placeholder = "KEELLS",
                        isError = d.showErrors && d.textError,
                        supporting = if (d.showErrors && d.textError) "Use at least ${CategoryRuleMatcher.MIN_MERCHANT_CHARS} letters" else null,
                    )
                } else {
                    BalanzTextField(
                        d.amount, { t -> edit { it.copy(amount = t) } }, "Exact amount",
                        prefix = "LKR ",
                        keyboardType = KeyboardType.Decimal,
                        isError = d.showErrors && d.amountError,
                        supporting = if (d.showErrors && d.amountError) "Enter an amount above zero" else null,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Account", style = MaterialTheme.typography.bodySmall, color = Balanz.colors.muted)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SoftChip("Any", { edit { it.copy(accountId = null) } }, selected = d.accountId == null, accent = Balanz.colors.inkSecondary)
                        accounts.forEach { a -> SoftChip(a.name, { edit { it.copy(accountId = a.id) } }, selected = d.accountId == a.id) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    if (d.showErrors && d.categoryError) "Pick a category" else "Category",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (d.showErrors && d.categoryError) Balanz.colors.expense else Balanz.colors.muted,
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.filter { it.kind == kind && !it.isArchived }.forEach { c ->
                        CategoryChip(c, { edit { it.copy(categoryId = c.id) } }, selected = d.categoryId == c.id)
                    }
                }
            }
        },
        confirmButton = { TextButton(onSave) { Text("Add") } },
        dismissButton = { TextButton(onCancel) { Text("Cancel") } },
    )
}
