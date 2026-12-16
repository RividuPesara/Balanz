package com.balanz.feature.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import com.balanz.core.common.ApplicationScope
import com.balanz.core.database.DatabaseOpener
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val snapshots: BudgetSnapshots,
    private val opener: DatabaseOpener,
    @ApplicationScope private val scope: CoroutineScope,
) {
    fun start() {
        scope.launch {
            opener.state.first { it == DatabaseOpener.State.Ready }
            snapshots.observe().distinctUntilChanged().collect {
                // redrawing costs a process wake on the launcher side so it only happens when a widget is placed
                if (GlanceAppWidgetManager(context).getGlanceIds(BudgetWidget::class.java).isNotEmpty()) BudgetWidget().updateAll(context)
            }
        }
    }
}
