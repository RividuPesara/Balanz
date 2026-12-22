package com.balanz.feature

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.rules.TestWatcher
import org.junit.runner.Description

// robolectric runs the test on its paused main looper so viewModelScope would never resume while the test blocks
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    private val dispatcher = UnconfinedTestDispatcher()

    // repeated because work on other threads can start a new wait after the clock has moved
    suspend fun passTimeUntil(done: () -> Boolean) = withTimeout(5_000) {
        while (!done()) {
            dispatcher.scheduler.advanceTimeBy(16 * 60_000)
            withContext(Dispatchers.IO) { delay(20) }
        }
    }

    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}
