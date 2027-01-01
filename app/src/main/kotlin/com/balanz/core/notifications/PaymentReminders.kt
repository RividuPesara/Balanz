package com.balanz.core.notifications

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.balanz.core.data.CategoryRepo
import com.balanz.core.data.SettingsRepo
import com.balanz.core.data.UpcomingRepo
import com.balanz.core.database.DatabaseOpener
import com.balanz.core.domain.PaymentReminderPlanner
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class PaymentReminders @Inject constructor(
    private val upcoming: UpcomingRepo,
    private val categories: CategoryRepo,
    private val settings: SettingsRepo,
    private val notifier: TxnNotifier,
) {
    suspend fun check() {
        // nothing is marked as sent while it could not be shown
        if (!settings.current().paymentReminders || !notifier.canPost()) return
        val now = upcoming.observe().first()
        val plan = PaymentReminderPlanner.plan(now.payments, now.today, settings.remindersSent())
        plan.post.forEach { p ->
            val name = p.name ?: p.categoryId?.let { categories.get(it)?.name } ?: "A monthly payment"
            notifier.post(NotificationText.reminder(name, p.amountCents, p.varies, p.due == now.today), OpenTarget.UPCOMING, p.plan?.let { -it.id } ?: p.past.first().id)
        }
        settings.setRemindersSent(plan.sent)
    }
}

class PaymentReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Access {
        fun opener(): DatabaseOpener
        fun reminders(): PaymentReminders
    }

    override suspend fun doWork(): Result {
        // a day counted from a late run would push every later one back too
        schedule(applicationContext, again = true)
        val access = EntryPointAccessors.fromApplication(applicationContext, Access::class.java)
        // a database that will not open waits for the recovery screen, tomorrow tries again
        withTimeoutOrNull(OPEN_MILLIS) { access.opener().state.first { it == DatabaseOpener.State.Ready } } ?: return Result.success()
        runCatching { access.reminders().check() }.onFailure { Log.e("PaymentReminders", "could not check payments", it) }
        return Result.success()
    }

    companion object {
        private const val NAME = "payment_reminders"
        private const val OPEN_MILLIS = 60_000L
        private val AT: LocalTime = LocalTime.of(9, 0)

        // android opens the app to run the check, moving it from there would skip that day
        fun schedule(context: Context, again: Boolean = false) {
            val now = ZonedDateTime.now()
            val work = PeriodicWorkRequestBuilder<PaymentReminderWorker>(1, TimeUnit.DAYS)
                .setNextScheduleTimeOverride(now.plus(untilNext(now)).toInstant().toEpochMilli()).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, if (again) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, work)
        }

        fun untilNext(now: ZonedDateTime): Duration {
            val at = now.with(AT)
            return Duration.between(now, if (at.isAfter(now)) at else at.plusDays(1))
        }
    }
}
