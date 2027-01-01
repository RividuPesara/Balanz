package com.balanz.core.data

import com.balanz.core.domain.Pots
import com.balanz.core.model.GoalProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import javax.inject.Inject

// each pot with what is in it now, a pot for an upcoming payment is emptied by that payment when it comes
class PotRepo @Inject constructor(
    private val goals: GoalRepo,
    private val upcoming: UpcomingRepo,
) {
    fun observe(): Flow<List<GoalProgress>> = combine(goals.observePots(), upcoming.observe()) { pots, up -> Pots.progress(pots, up.payments) }
        .flowOn(Dispatchers.Default)
}
