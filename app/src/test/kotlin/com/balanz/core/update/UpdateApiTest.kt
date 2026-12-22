package com.balanz.core.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UpdateApiTest {

    @get:Rule val tmp = TemporaryFolder()

    private val github = FakeGitHub()
    private val api = UpdateApi(github.endpoints, Dispatchers.IO)
    private val target by lazy { File(tmp.root, "updates/balanz.apk") }

    @After fun tearDown() = github.close()

    private fun refused(block: suspend () -> Unit): String = runBlocking { runCatching { block() }.exceptionOrNull() as UpdateException }.message!!

    @Test fun readsTheNewestReleaseAndItsNotes() = runBlocking<Unit> {
        val r = api.latest()
        assertEquals("9.0.0", r.version)
        assertEquals(listOf("Faster import", "New logo"), r.notes)
        assertEquals(100_000L, r.size)
    }

    @Test fun tellsGitHubNothingAboutThePhone() = runBlocking<Unit> {
        api.latest()
        assertTrue(github.requests.single().contains("User-Agent: Balanz\n") || github.requests.single().endsWith("User-Agent: Balanz"))
    }

    @Test fun refusesAFileFromAnotherPlaceOrWithoutAFingerprint() {
        github.url = "http://127.0.0.1/evil/balanz.apk"
        assertTrue(refused { api.latest() }.contains("can't be checked"))
        github.url = github.endpoints.downloads + "balanz.apk"
        github.digest = null
        assertTrue(refused { api.latest() }.contains("can't be checked"))
    }

    @Test fun explainsAMissingReleaseAndABusyServer() {
        github.status = 404
        assertEquals("There's no release to download yet.", refused { api.latest() })
        github.status = 403
        assertTrue(refused { api.latest() }.contains("busy"))
    }

    @Test fun downloadsAndReportsProgress() = runBlocking<Unit> {
        val seen = mutableListOf<Float>()
        api.download(api.latest(), target) { seen += it }
        assertArrayEquals(github.apk, target.readBytes())
        assertEquals(1f, seen.last())
        assertEquals(seen.sorted(), seen)
    }

    @Test fun aChangedCutOrOversizedDownloadIsDeleted() {
        val release = runBlocking { api.latest() }
        val changed = github.apk.clone().also { it[500] = (it[500] + 1).toByte() }
        listOf(changed, github.apk.copyOf(60_000), github.apk + 1).forEach { bytes ->
            github.sent = bytes
            assertEquals("The download was damaged. Try again.", refused { api.download(release, target) {} })
            assertFalse(target.exists())
        }
    }

    @Test fun versionsCompareAsNumbers() {
        assertTrue(AppVersion("0.2.9").isOlderThan("0.2.10"))
        assertTrue(AppVersion("0.9.9").isOlderThan("1.0.0"))
        assertFalse(AppVersion("0.2.7").isOlderThan("0.2.7"))
        assertFalse(AppVersion("1.0.0").isOlderThan("0.9.9"))
        assertFalse(AppVersion("1.0.0").isOlderThan("nonsense"))
    }
}
