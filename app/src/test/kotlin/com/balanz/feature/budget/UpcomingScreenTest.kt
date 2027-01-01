package com.balanz.feature.budget

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.domain.UpcomingPayment
import com.balanz.core.model.Goal
import com.balanz.core.model.GoalProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class UpcomingScreenTest {

    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 31)
    private val gym = UpcomingPayment("1:1", "GYM", null, 1, 2500_00, false, today.plusDays(1), emptyList())
    private val far = gym.copy(key = "1:2", name = "INSURANCE", amountCents = 9000_00, due = today.plusDays(30))

    @Test fun aPaymentThatIsNotMonthlyCanBeHidden() {
        val hidden = mutableListOf<UpcomingPayment>()
        compose.setContent { BalanzTheme { UpcomingScreen(UpcomingState(false, listOf(gym, far), today = today), 0.dp, onHide = { hidden += it }) } }

        compose.onNodeWithText("Due tomorrow").assertIsDisplayed()
        compose.onNodeWithText("GYM").performClick()
        compose.onNodeWithText("Not monthly").performClick()

        assertEquals(listOf(gym), hidden)
        compose.onNodeWithText("Not monthly").assertDoesNotExist()
    }

    @Test fun theTotalIsOnlyForTheNextThirtyDays() {
        val state = UpcomingState(false, listOf(gym, far), today = today)
        assertEquals(2500_00L to 1, state.soonCents to state.soonCount)
    }

    @Test fun dueDatesReadNaturally() {
        assertEquals("Due today", dueText(today, today))
        assertEquals("Was due 3 days ago", dueText(today.minusDays(3), today))
        assertEquals("Tue 5 Jan, in 5 days", dueText(LocalDate.of(2027, 1, 5), today))
    }

    @Test fun aGoalWithADateSaysHowMuchToSave() {
        fun progress(date: LocalDate?, saved: Long = 0) = GoalProgress(Goal(name = "Trip", targetCents = 60_000_00, manualCents = saved, targetDate = date), 10_000_00)

        assertEquals("Save 10,000 a month to get there by 31 May 2027", goalPlan(progress(LocalDate.of(2027, 5, 31)), today))
        assertEquals("Save 50,000 by 10 Jan 2027", goalPlan(progress(LocalDate.of(2027, 1, 10)), today))
        assertEquals("50,000 short on 1 Dec 2026", goalPlan(progress(LocalDate.of(2026, 12, 1)), today))
        assertNull(goalPlan(progress(null), today))
        assertNull(goalPlan(progress(LocalDate.of(2027, 5, 31), saved = 50_000_00), today))
    }
}
