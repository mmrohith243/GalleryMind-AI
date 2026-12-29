package com.gallerymind.ai.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.gallerymind.ai.ui.theme.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "gallerymind_prefs")

data class UserSettings(
    val onboardingCompleted: Boolean = false,
    val displayName: String = "",
    val role: String = "Student",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val imageAnalysisEnabled: Boolean = true,
    val taskSuggestionsEnabled: Boolean = true,
    val deadlineDetectionEnabled: Boolean = true,
    val duplicateDetectionEnabled: Boolean = true,
    val taskRemindersEnabled: Boolean = true,
    val deadlineAlertsEnabled: Boolean = true,
    val conflictAlertsEnabled: Boolean = true,
    val hideSensitivePreviews: Boolean = false,
    val demoModeLoaded: Boolean = false,
)

@Singleton
class AppPreferences @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val ROLE = stringPreferencesKey("role")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val IMAGE_ANALYSIS = booleanPreferencesKey("image_analysis")
        val TASK_SUGGESTIONS = booleanPreferencesKey("task_suggestions")
        val DEADLINE_DETECTION = booleanPreferencesKey("deadline_detection")
        val DUPLICATE_DETECTION = booleanPreferencesKey("duplicate_detection")
        val TASK_REMINDERS = booleanPreferencesKey("task_reminders")
        val DEADLINE_ALERTS = booleanPreferencesKey("deadline_alerts")
        val CONFLICT_ALERTS = booleanPreferencesKey("conflict_alerts")
        val HIDE_SENSITIVE = booleanPreferencesKey("hide_sensitive_previews")
        val DEMO_MODE_LOADED = booleanPreferencesKey("demo_mode_loaded")
    }

    val settings: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            displayName = prefs[Keys.DISPLAY_NAME] ?: "",
            role = prefs[Keys.ROLE] ?: "Student",
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name)
            }.getOrDefault(ThemeMode.SYSTEM),
            imageAnalysisEnabled = prefs[Keys.IMAGE_ANALYSIS] ?: true,
            taskSuggestionsEnabled = prefs[Keys.TASK_SUGGESTIONS] ?: true,
            deadlineDetectionEnabled = prefs[Keys.DEADLINE_DETECTION] ?: true,
            duplicateDetectionEnabled = prefs[Keys.DUPLICATE_DETECTION] ?: true,
            taskRemindersEnabled = prefs[Keys.TASK_REMINDERS] ?: true,
            deadlineAlertsEnabled = prefs[Keys.DEADLINE_ALERTS] ?: true,
            conflictAlertsEnabled = prefs[Keys.CONFLICT_ALERTS] ?: true,
            hideSensitivePreviews = prefs[Keys.HIDE_SENSITIVE] ?: false,
            demoModeLoaded = prefs[Keys.DEMO_MODE_LOADED] ?: false,
        )
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun updatePersonalisation(name: String, role: String) {
        context.dataStore.edit {
            it[Keys.DISPLAY_NAME] = name.trim()
            it[Keys.ROLE] = role
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setImageAnalysis(enabled: Boolean) {
        context.dataStore.edit { it[Keys.IMAGE_ANALYSIS] = enabled }
    }

    suspend fun setTaskSuggestions(enabled: Boolean) {
        context.dataStore.edit { it[Keys.TASK_SUGGESTIONS] = enabled }
    }

    suspend fun setDeadlineDetection(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DEADLINE_DETECTION] = enabled }
    }

    suspend fun setDuplicateDetection(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DUPLICATE_DETECTION] = enabled }
    }

    suspend fun setTaskReminders(enabled: Boolean) {
        context.dataStore.edit { it[Keys.TASK_REMINDERS] = enabled }
    }

    suspend fun setDeadlineAlerts(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DEADLINE_ALERTS] = enabled }
    }

    suspend fun setConflictAlerts(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CONFLICT_ALERTS] = enabled }
    }

    suspend fun setHideSensitivePreviews(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HIDE_SENSITIVE] = enabled }
    }

    suspend fun setDemoModeLoaded(loaded: Boolean) {
        context.dataStore.edit { it[Keys.DEMO_MODE_LOADED] = loaded }
    }
}
