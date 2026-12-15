package com.balanz.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.balanz.core.model.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SettingsDataStoreTest {

    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settings by lazy {
        SettingsDataStore(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "settings.preferences_pb") })
    }

    @After fun tearDown() = scope.cancel()

    @Test fun defaultsMatchThePrd() = runBlocking<Unit> {
        assertEquals(Settings(), settings.current())
        assertEquals(listOf("OTP", "PIN", "password", "verification code"), settings.current().blockKeywords)
        assertNull(settings.lastDbVersion())
    }

    @Test fun cycleDayMustBeInMonth() = runBlocking<Unit> {
        settings.setCycleStartDay(31)
        assertEquals(31, settings.current().cycleStartDay)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { settings.setCycleStartDay(0) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { settings.setCycleStartDay(32) } }
    }

    @Test fun keywordsKeepOrderAndDropBlanksAndRepeats() = runBlocking<Unit> {
        settings.setBlockKeywords(listOf(" PIN ", "otp", "", "pin", "CVV"))
        assertEquals(listOf("PIN", "otp", "CVV"), settings.current().blockKeywords)
    }

    @Test fun emptyKeywordListStaysEmpty() = runBlocking<Unit> {
        settings.setBlockKeywords(emptyList())
        assertTrue(settings.current().blockKeywords.isEmpty())
    }

    @Test fun dbVersionAndFlagsPersist() = runBlocking<Unit> {
        settings.setLastDbVersion(1)
        settings.setOnboardingDone(true)
        settings.setLastImportAt(99)
        assertEquals(1, settings.lastDbVersion())
        assertTrue(settings.current().onboardingDone)
        assertEquals(99L, settings.current().lastImportAt)
    }
}
