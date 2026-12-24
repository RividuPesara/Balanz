package com.balanz.feature.settings.update

import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import androidx.test.core.app.ApplicationProvider
import com.balanz.core.sms.TestGraph
import com.balanz.core.update.ApkInstaller
import com.balanz.core.update.AppVersion
import com.balanz.core.update.BundledNotes
import com.balanz.core.update.FakeGitHub
import com.balanz.core.update.ReleaseNotes
import com.balanz.core.update.UpdateApi
import com.balanz.feature.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class UpdateViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph by lazy { TestGraph(tmp.root) }
    private val github = FakeGitHub()
    private val installer = ApkInstaller(app)
    private val vm by lazy { graph.screen(UpdateViewModel(UpdateApi(github.endpoints, Dispatchers.IO), installer, graph.settings, graph.clock, AppVersion("0.2.7"), BundledNotes(ReleaseNotes("0.2.7", listOf("A"))))) }

    @After fun tearDown() {
        github.close()
        graph.close()
    }

    private suspend inline fun <reified T : UpdateState> until(): T = withTimeout(5_000) { vm.state.first { it is T } } as T

    private fun signed(key: String) = SigningInfo().also { shadowOf(it).setSignatures(arrayOf(Signature(key))) }

    private fun downloaded(name: String = app.packageName, code: Long = 90_000, key: String = "aa") {
        shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).signingInfo = signed("aa")
        shadowOf(app.packageManager).setPackageArchiveInfo(installer.file.path, PackageInfo().apply { packageName = name; longVersionCode = code; signingInfo = signed(key) })
    }

    @Test fun nothingGoesOnlineUntilTheUserChecks() = runBlocking<Unit> {
        assertEquals(UpdateState.Idle, vm.state.value)
        delay(300)
        assertTrue(github.requests.isEmpty())
        vm.check()
        until<UpdateState.Available>()
        assertEquals(1, github.requests.size)
    }

    @Test fun aNewVersionIsOfferedDownloadedAndReady() = runBlocking<Unit> {
        downloaded()
        vm.check()
        val release = until<UpdateState.Available>().release
        assertEquals(listOf("Faster import", "New logo"), release.notes)
        assertEquals(graph.clock.now(), graph.settings.current().lastUpdateCheckAt)
        vm.download(release)
        assertEquals("9.0.0", until<UpdateState.Ready>().version)
        val intent = vm.installIntent()
        assertEquals("content", intent.data!!.scheme)
        assertEquals("application/vnd.android.package-archive", intent.type)
    }

    @Test fun theSameVersionNeedsNoUpdate() = runBlocking<Unit> {
        github.tag = "v0.2.7"
        vm.check()
        until<UpdateState.UpToDate>()
    }

    @Test fun aFileThatIsNotANewerBalanzWithTheSameKeyIsDeleted() = runBlocking<Unit> {
        listOf<Pair<() -> Unit, String>>(
            { downloaded(name = "com.evil") } to "isn't Balanz",
            { downloaded(code = 1) } to "isn't newer",
            { downloaded(key = "bb") } to "different key",
        ).forEach { (prepare, message) ->
            prepare()
            vm.check()
            vm.download(until<UpdateState.Available>().release)
            assertTrue(until<UpdateState.Failed>().message.contains(message))
            assertFalse(installer.file.exists())
            vm.dismiss()
        }
    }

    @Test fun cancellingClosesTheDialogAndTheNextDownloadStillWorks() = runBlocking<Unit> {
        downloaded()
        github.slow = true
        vm.check()
        val release = until<UpdateState.Available>().release
        vm.download(release)
        withTimeout(5_000) { vm.state.first { it is UpdateState.Downloading && it.progress > 0f } }
        vm.dismiss()
        vm.download(release)
        until<UpdateState.Ready>()
        assertTrue(installer.file.exists())

        vm.download(release)
        withTimeout(5_000) { vm.state.first { it is UpdateState.Downloading && it.progress > 0f } }
        vm.dismiss()
        delay(1_000)
        assertEquals(UpdateState.Idle, vm.state.value)
        assertFalse(installer.file.exists())
    }

    @Test fun noConnectionIsExplained() = runBlocking<Unit> {
        github.close()
        vm.check()
        assertTrue(until<UpdateState.Failed>().message.startsWith("Couldn't reach GitHub"))
    }
}
