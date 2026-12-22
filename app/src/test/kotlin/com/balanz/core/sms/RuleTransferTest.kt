package com.balanz.core.sms

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.balanz.core.data.CategoryRepo
import com.balanz.core.rules.RuleFile
import com.balanz.core.rules.RulePacks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class RuleTransferTest {

    @get:Rule val tmp = TemporaryFolder()

    private val graph by lazy { TestGraph(tmp.root) }

    @After fun tearDown() = graph.close()

    @Test fun importedRulesReadWaitingMessages() = runBlocking<Unit> {
        graph.addAccount("BOC Main", "BOC", "487")
        val body = "POS/ATM Transaction Rs 100.00 From A/C No XXXXXXXXXX487. Balance available Rs 900.00 - Thank you for banking with BOC"
        graph.pipeline.process(IncomingSms("BOC", body, 1_000, 1_000))
        val file = File(tmp.root, "rules.json").apply { writeText(RuleFile.encode(RulePacks.boc(), emptyMap())) }
        val transfer = RuleTransfer(ApplicationProvider.getApplicationContext(), graph.rules, CategoryRepo(graph.db, graph.clock), graph.pipeline, Dispatchers.IO)
        transfer.import(Uri.fromFile(file)).getOrThrow()
        assertEquals(1, graph.transactions.all().size)
    }
}
