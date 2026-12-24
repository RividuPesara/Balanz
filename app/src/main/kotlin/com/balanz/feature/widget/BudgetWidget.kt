package com.balanz.feature.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.balanz.MainActivity
import com.balanz.core.common.formatMoney
import com.balanz.core.notifications.OpenTarget
import com.balanz.core.notifications.TxnNotifier
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.emptyFlow
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun snapshots(): BudgetSnapshots
}

class BudgetWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = BudgetWidget()
}

// the app is light only so day and night use the same colours
private fun color(argb: Long) = ColorProvider(Color(argb), Color(argb))

private val ink = color(0xFF0B0B0B)
private val muted = color(0xFF8C8C8C)
private val red = color(0xFFE5484D)
private val blue = color(0xFF305CFF)
private val amber = color(0xFFF5A524)
private val track = color(0xFFF5F6F7)

class BudgetWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshots = EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java).snapshots()
        val first = snapshots.current()
        // an update that lands while the widget is still drawing does not run this again, so the content follows the budget itself
        val live = if (first == null) emptyFlow() else snapshots.observe()
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(TxnNotifier.EXTRA_OPEN, OpenTarget.BUDGET.name)
        provideContent {
            val snapshot by live.collectAsState(first)
            Content(snapshot, open)
        }
    }

    @Composable
    private fun Content(s: BudgetSnapshot?, open: Intent) {
        Column(
            GlanceModifier.fillMaxSize().background(Color.White).cornerRadius(24.dp).padding(16.dp).clickable(actionStartActivity(open)),
        ) {
            if (s == null) {
                Text("Open Balanz to load your budget", style = TextStyle(color = muted, fontSize = 14.sp))
                return@Column
            }
            val left = s.leftCents
            val over = left != null && left < 0
            Text(
                when {
                    left == null -> "Spent this month"
                    over -> "Over budget by"
                    else -> "Left this month"
                },
                style = TextStyle(color = muted, fontSize = 13.sp, fontWeight = FontWeight.Medium),
            )
            Text(
                "LKR " + formatMoney(if (left == null) s.spentCents else if (over) -left else left),
                style = TextStyle(color = if (over) red else ink, fontSize = 26.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
            Spacer(GlanceModifier.height(10.dp))
            if (left != null) {
                LinearProgressIndicator(
                    progress = s.ratio.coerceIn(0.0, 1.0).toFloat(),
                    modifier = GlanceModifier.fillMaxWidth().height(8.dp),
                    color = if (s.ratio > 1.0) red else if (s.ratio >= 0.8) amber else blue,
                    backgroundColor = track,
                )
                Spacer(GlanceModifier.height(8.dp))
            }
            Text(
                listOfNotNull(
                    s.perDayCents?.let { "${formatMoney(it)} a day" },
                    if (s.daysLeft == 1) "1 day left" else "${s.daysLeft} days left",
                ).joinToString(" · "),
                style = TextStyle(color = muted, fontSize = 13.sp),
                maxLines = 1,
            )
            if (left != null && s.unfiledCents > 0) {
                Text("${formatMoney(s.unfiledCents)} not filed yet", style = TextStyle(color = amber, fontSize = 13.sp), maxLines = 1)
            }
        }
    }
}
