package com.balanz.feature.rules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.balanz.core.data.AccountRepo
import com.balanz.core.data.RuleRepo
import com.balanz.core.data.SettingsRepo
import com.balanz.core.model.SmsRule
import com.balanz.core.rules.LibraryReport
import com.balanz.core.rules.RuleEngine
import com.balanz.core.rules.RuleResult
import com.balanz.core.rules.RuleTester
import com.balanz.core.sms.PastSms
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TesterState(
    val senders: List<String> = emptyList(),
    val sender: String = "",
    val body: String = "",
    val result: RuleResult? = null,
    val running: Boolean = false,
    val library: LibraryReport? = null,
)

private data class TesterInput(val sender: String = "", val body: String = "", val running: Boolean = false, val library: LibraryReport? = null)

@HiltViewModel
class RuleTesterViewModel @Inject constructor(
    private val rules: RuleRepo,
    private val accounts: AccountRepo,
    private val settings: SettingsRepo,
    private val past: PastSms,
) : ViewModel() {

    private val input = MutableStateFlow(TesterInput())

    val state: StateFlow<TesterState> = combine(
        input,
        rules.observeAll(),
        accounts.observeActive(),
        settings.settings,
    ) { i, all, accountList, s ->
        val senders = accountList.mapNotNull { it.sender }.distinctBy { it.uppercase() }
        val sender = i.sender.ifBlank { senders.firstOrNull().orEmpty() }
        TesterState(
            senders = senders,
            sender = sender,
            body = i.body,
            result = if (i.body.isBlank() || sender.isBlank()) null else evaluate(all, s.blockKeywords, sender, i.body),
            running = i.running,
            library = i.library,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TesterState())

    fun onSender(sender: String) = input.update { it.copy(sender = sender) }

    fun onBody(body: String) = input.update { it.copy(body = body) }

    fun runLibrary() {
        input.update { it.copy(running = true, library = null) }
        viewModelScope.launch {
            val senders = accounts.observeActive().first().mapNotNull { it.sender }
            val report = RuleTester.testLibrary(rules.observeAll().first(), settings.current().blockKeywords, past.load(senders))
            input.update { it.copy(running = false, library = report) }
        }
    }

    private fun evaluate(all: List<SmsRule>, blockKeywords: List<String>, sender: String, body: String): RuleResult =
        runCatching { RuleEngine(all, blockKeywords).evaluate(sender, body) }.getOrElse { RuleResult.NoMatch(body) }
}
