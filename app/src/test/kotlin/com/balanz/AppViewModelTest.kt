package com.balanz

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.balanz.core.database.DatabaseOpener
import com.balanz.core.datastore.SettingsDataStore
import com.balanz.core.sms.TestGraph
import com.balanz.core.sms.stop
import com.balanz.core.update.AppVersion
import com.balanz.core.update.BundledNotes
import com.balanz.core.update.ReleaseNotes
import com.balanz.feature.MainDispatcherRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AppViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val graph by lazy { TestGraph(tmp.root) }

    @After fun tearDown() {
        scope.stop()
        graph.close()
    }

    private fun vm(version: String): AppViewModel {
        val store = SettingsDataStore(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "$version.preferences_pb") })
        val opener = DatabaseOpener({ graph.db }, store, scope, Dispatchers.IO).also { it.open() }
        return graph.screen(AppViewModel(opener, graph.settings, AppVersion(version), BundledNotes(ReleaseNotes(version, listOf("Something new")))))
    }

    @Test fun someoneNewSeesNoNewsButTheNextUpdateShowsItOnce() = runBlocking<Unit> {
        val first = vm("0.2.7")
        withTimeout(5_000) { graph.settings.settings.first { it.seenVersion == "0.2.7" } }
        graph.settings.setOnboardingDone(true)
        withTimeout(5_000) { first.state.first { it == AppState.Main } }
        assertNull(first.news.value)

        val updated = vm("0.2.8")
        assertEquals("0.2.8", withTimeout(5_000) { updated.news.first { it != null } }!!.version)
        updated.newsSeen()
        withTimeout(5_000) { updated.news.first { it == null } }
        assertEquals("0.2.8", graph.settings.current().seenVersion)
    }

    @Test fun theBundledNotesHaveAVersionAndChanges() {
        val notes = BundledNotes(ApplicationProvider.getApplicationContext<android.content.Context>()).notes
        assertTrue(Regex("""\d+\.\d+\.\d+""").matches(notes.version))
        assertTrue(notes.changes.isNotEmpty())
    }
}
