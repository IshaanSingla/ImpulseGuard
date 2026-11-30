package io.github.ishaansingla.impulseguard.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// A corrupt file is replaced with defaults rather than crashing every read forever.
private val Context.settingsDataStore by preferencesDataStore(
    name = "impulseguard_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

data class UserSettings(
    val escalationThreshold: Int = DEFAULT_THRESHOLD,
    val smarterTracking: Boolean = false,
    /** Epoch millis monitoring is paused until; 0 = not paused. Expires on its own at midnight. */
    val pausedUntil: Long = 0,
    val onboardingComplete: Boolean = false,
    val defaultsSeeded: Boolean = false,
) {
    fun isPaused(now: Long): Boolean = now < pausedUntil

    companion object {
        const val DEFAULT_THRESHOLD = 3
        val THRESHOLD_RANGE = 1..6
        val LIMIT_RANGE = 100..1_00_000
    }
}

class SettingsDataStore(private val store: DataStore<Preferences>) {
    private object Keys {
        val ESCALATION_THRESHOLD = intPreferencesKey("escalation_threshold")
        val SMARTER_TRACKING = booleanPreferencesKey("smarter_tracking")
        val PAUSED_UNTIL = longPreferencesKey("paused_until")
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val DEFAULTS_SEEDED = booleanPreferencesKey("defaults_seeded")
    }

    val settings: Flow<UserSettings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            UserSettings(
                // Values are clamped on read too, so a hand-edited or legacy file can't
                // produce a threshold of 0 (which would pause on every single open).
                escalationThreshold = (prefs[Keys.ESCALATION_THRESHOLD] ?: UserSettings.DEFAULT_THRESHOLD)
                    .coerceIn(UserSettings.THRESHOLD_RANGE),
                smarterTracking = prefs[Keys.SMARTER_TRACKING] ?: false,
                pausedUntil = prefs[Keys.PAUSED_UNTIL] ?: 0L,
                onboardingComplete = prefs[Keys.ONBOARDING_COMPLETE] ?: false,
                defaultsSeeded = prefs[Keys.DEFAULTS_SEEDED] ?: false,
            )
        }

    suspend fun current(): UserSettings = settings.first()

    suspend fun setEscalationThreshold(value: Int) {
        store.edit { it[Keys.ESCALATION_THRESHOLD] = value.coerceIn(UserSettings.THRESHOLD_RANGE) }
    }

    suspend fun setSmarterTracking(value: Boolean) {
        store.edit { it[Keys.SMARTER_TRACKING] = value }
    }

    suspend fun setPausedUntil(value: Long) {
        store.edit { it[Keys.PAUSED_UNTIL] = value }
    }

    suspend fun setOnboardingComplete(value: Boolean) {
        store.edit { it[Keys.ONBOARDING_COMPLETE] = value }
    }

    suspend fun markDefaultsSeeded() {
        store.edit { it[Keys.DEFAULTS_SEEDED] = true }
    }

    companion object {
        fun create(context: Context) = SettingsDataStore(context.applicationContext.settingsDataStore)
    }
}
