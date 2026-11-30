package io.github.ishaansingla.impulseguard.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import io.github.ishaansingla.impulseguard.model.AppCategory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Real DataStore on a temp file — DataStore is pure JVM, so no emulator needed. */
class SettingsDataStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var file: File
    private lateinit var raw: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>
    private lateinit var store: SettingsDataStore

    @Before fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        file = File(tmp.root, "test.preferences_pb")
        raw = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        store = SettingsDataStore(raw)
    }

    @After fun tearDown() = scope.cancel()

    @Test fun `fresh install has spec defaults`() = runBlocking {
        val s = store.current()
        assertEquals(3, s.escalationThreshold)
        assertFalse(s.smarterTracking)
        assertEquals(0L, s.pausedUntil)
        assertFalse(s.onboardingComplete)
        assertFalse(s.defaultsSeeded)
    }

    @Test fun `values persist`() = runBlocking {
        store.setEscalationThreshold(5)
        store.setSmarterTracking(true)
        store.setOnboardingComplete(true)
        store.markDefaultsSeeded()
        val s = store.current()
        assertEquals(5, s.escalationThreshold)
        assertTrue(s.smarterTracking)
        assertTrue(s.onboardingComplete)
        assertTrue(s.defaultsSeeded)
    }

    @Test fun `out of range writes are clamped`() = runBlocking {
        store.setEscalationThreshold(0)
        assertEquals(1, store.current().escalationThreshold)
        store.setEscalationThreshold(99)
        assertEquals(6, store.current().escalationThreshold)
    }

    @Test fun `out of range values already on disk are clamped on read`() = runBlocking {
        // e.g. a file written by an older version without validation
        raw.edit { it[intPreferencesKey("escalation_threshold")] = 0 }
        assertEquals(1, store.current().escalationThreshold)
    }

    @Test fun `pause expires on its own`() = runBlocking {
        store.setPausedUntil(1_000)
        val s = store.current()
        assertTrue(s.isPaused(999))
        assertFalse(s.isPaused(1_000))
        assertFalse(s.isPaused(5_000))
    }

    @Test fun `not paused by default`() = assertFalse(UserSettings().isPaused(System.currentTimeMillis()))


    @Test fun `concurrent writes to different keys are all kept`() = runBlocking {
        listOf(
            async(Dispatchers.IO) { store.setEscalationThreshold(4) },
            async(Dispatchers.IO) { store.setSmarterTracking(true) },
            async(Dispatchers.IO) { store.setPausedUntil(42) },
        ).awaitAll()
        val s = store.current()
        assertEquals(4, s.escalationThreshold)
        assertTrue(s.smarterTracking)
        assertEquals(42L, s.pausedUntil)
    }

    @Test fun `a corrupt file falls back to defaults instead of crashing`() = runBlocking {
        scope.cancel()
        file.writeBytes(byteArrayOf(0x7F, 0x00, 0x13, 0x37, 0x42))
        val freshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val corrupted = SettingsDataStore(
                PreferenceDataStoreFactory.create(
                    corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler {
                        androidx.datastore.preferences.core.emptyPreferences()
                    },
                    scope = freshScope,
                    produceFile = { file },
                ),
            )
            assertEquals(UserSettings(), corrupted.current())
            // and it's writable again afterwards
            corrupted.setEscalationThreshold(4)
            assertEquals(4, corrupted.current().escalationThreshold)
        } finally {
            freshScope.cancel()
        }
    }
}
