package com.balanz.core.notifications

import com.balanz.core.common.ApplicationScope
import com.balanz.core.data.TransactionRepo
import com.balanz.core.database.DatabaseOpener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HandledPaymentWatcher @Inject constructor(
    private val opener: DatabaseOpener,
    private val transactions: TransactionRepo,
    private val notifier: TxnNotifier,
    @ApplicationScope private val scope: CoroutineScope,
) {
    fun start() {
        scope.launch {
            opener.state.first { it == DatabaseOpener.State.Ready }
            transactions.observePendingIds().distinctUntilChanged().collect { notifier.cancelHandled(it.toSet()) }
        }
    }
}
