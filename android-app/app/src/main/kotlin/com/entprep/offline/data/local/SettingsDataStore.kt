package com.entprep.offline.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "ent_prep_settings")

enum class ThemeMode {
  SYSTEM,
  LIGHT,
  DARK,
}

@Serializable
data class AppSettings(
  val themeMode: ThemeMode = ThemeMode.SYSTEM,
  val instantFeedbackInPractice: Boolean = true,
  val shuffleOptionsInQuiz: Boolean = true,
  val defaultExamQuestionCount: Int = 50,
  val defaultExamDurationMinutes: Int = 45,
  val firstInstallVerified: Boolean = false,
  val firstVerifiedAtMs: Long = 0L,
  val verifiedEarCount: Int = 0,
  val verifiedNoseCount: Int = 0,
  val verifiedThroatCount: Int = 0,
  val verifiedTotalCount: Int = 0,
  val highestActivatedEpoch: Int = 0,
  val licensedCustomerId: String = "",
  val pinFailedAttempts: Int = 0,
  val pinLockedUntilMs: Long = 0L,
)

class SettingsRepository(private val dataStore: DataStore<Preferences>) {
  private object Keys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val INSTANT_FEEDBACK = booleanPreferencesKey("instant_feedback_practice")
    val SHUFFLE_OPTIONS = booleanPreferencesKey("shuffle_options_quiz")
    val DEFAULT_EXAM_COUNT = intPreferencesKey("default_exam_question_count")
    val DEFAULT_EXAM_MINUTES = intPreferencesKey("default_exam_minutes")
    val FIRST_INSTALL_VERIFIED = booleanPreferencesKey("first_install_verified")
    val FIRST_VERIFIED_AT_MS = longPreferencesKey("first_verified_at_ms")
    val VERIFIED_EAR = intPreferencesKey("verified_ear_count")
    val VERIFIED_NOSE = intPreferencesKey("verified_nose_count")
    val VERIFIED_THROAT = intPreferencesKey("verified_throat_count")
    val VERIFIED_TOTAL = intPreferencesKey("verified_total_count")
    val HIGHEST_EPOCH = intPreferencesKey("highest_activated_epoch")
    val LICENSED_CUST_ID = stringPreferencesKey("licensed_customer_id")
    val PIN_FAILED_ATTEMPTS = intPreferencesKey("pin_failed_attempts")
    val PIN_LOCKED_UNTIL_MS = longPreferencesKey("pin_locked_until_ms")
  }

  val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
    val themeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
    val theme = runCatching { ThemeMode.valueOf(themeStr) }.getOrDefault(ThemeMode.SYSTEM)
    AppSettings(
      themeMode = theme,
      instantFeedbackInPractice = prefs[Keys.INSTANT_FEEDBACK] ?: true,
      shuffleOptionsInQuiz = prefs[Keys.SHUFFLE_OPTIONS] ?: true,
      defaultExamQuestionCount = prefs[Keys.DEFAULT_EXAM_COUNT] ?: 50,
      defaultExamDurationMinutes = prefs[Keys.DEFAULT_EXAM_MINUTES] ?: 45,
      firstInstallVerified = prefs[Keys.FIRST_INSTALL_VERIFIED] ?: false,
      firstVerifiedAtMs = prefs[Keys.FIRST_VERIFIED_AT_MS] ?: 0L,
      verifiedEarCount = prefs[Keys.VERIFIED_EAR] ?: 0,
      verifiedNoseCount = prefs[Keys.VERIFIED_NOSE] ?: 0,
      verifiedThroatCount = prefs[Keys.VERIFIED_THROAT] ?: 0,
      verifiedTotalCount = prefs[Keys.VERIFIED_TOTAL] ?: 0,
      highestActivatedEpoch = prefs[Keys.HIGHEST_EPOCH] ?: 0,
      licensedCustomerId = prefs[Keys.LICENSED_CUST_ID] ?: "",
      pinFailedAttempts = prefs[Keys.PIN_FAILED_ATTEMPTS] ?: 0,
      pinLockedUntilMs = prefs[Keys.PIN_LOCKED_UNTIL_MS] ?: 0L,
    )
  }

  suspend fun updateThemeMode(mode: ThemeMode) {
    dataStore.edit { it[Keys.THEME_MODE] = mode.name }
  }

  suspend fun updateInstantFeedback(enabled: Boolean) {
    dataStore.edit { it[Keys.INSTANT_FEEDBACK] = enabled }
  }

  suspend fun updateShuffleOptions(enabled: Boolean) {
    dataStore.edit { it[Keys.SHUFFLE_OPTIONS] = enabled }
  }

  suspend fun updateDefaultExamConfig(questionCount: Int, durationMinutes: Int) {
    dataStore.edit {
      it[Keys.DEFAULT_EXAM_COUNT] = questionCount.coerceIn(5, 200)
      it[Keys.DEFAULT_EXAM_MINUTES] = durationMinutes.coerceIn(5, 240)
    }
  }

  suspend fun markFirstInstallVerified(
    earCount: Int,
    noseCount: Int,
    throatCount: Int,
    totalCount: Int,
    verifiedAtMs: Long,
  ) {
    dataStore.edit {
      it[Keys.FIRST_INSTALL_VERIFIED] = true
      it[Keys.FIRST_VERIFIED_AT_MS] = verifiedAtMs
      it[Keys.VERIFIED_EAR] = earCount
      it[Keys.VERIFIED_NOSE] = noseCount
      it[Keys.VERIFIED_THROAT] = throatCount
      it[Keys.VERIFIED_TOTAL] = totalCount
    }
  }

  suspend fun applyRestoredSettings(settings: AppSettings) {
    dataStore.edit {
      it[Keys.THEME_MODE] = settings.themeMode.name
      it[Keys.INSTANT_FEEDBACK] = settings.instantFeedbackInPractice
      it[Keys.SHUFFLE_OPTIONS] = settings.shuffleOptionsInQuiz
      it[Keys.DEFAULT_EXAM_COUNT] = settings.defaultExamQuestionCount
      it[Keys.DEFAULT_EXAM_MINUTES] = settings.defaultExamDurationMinutes
    }
  }

  suspend fun recordActivationEpoch(customerId: String, epoch: Int) {
    dataStore.edit {
      it[Keys.LICENSED_CUST_ID] = customerId
      val prev = it[Keys.HIGHEST_EPOCH] ?: 0
      if (epoch > prev) {
        it[Keys.HIGHEST_EPOCH] = epoch
      }
    }
  }

  suspend fun recordPinFailure(nowMs: Long = System.currentTimeMillis()): Pair<Int, Long> {
    var outAttempts = 0
    var outLockUntil = 0L
    dataStore.edit {
      val attempts = (it[Keys.PIN_FAILED_ATTEMPTS] ?: 0) + 1
      val lockUntil = when {
        attempts >= 10 -> Long.MAX_VALUE
        attempts >= 5 -> nowMs + (60_000L shl (attempts - 5).coerceAtMost(4))
        else -> 0L
      }
      it[Keys.PIN_FAILED_ATTEMPTS] = attempts
      it[Keys.PIN_LOCKED_UNTIL_MS] = lockUntil
      outAttempts = attempts
      outLockUntil = lockUntil
    }
    return outAttempts to outLockUntil
  }

  suspend fun resetPinFailures() {
    dataStore.edit {
      it[Keys.PIN_FAILED_ATTEMPTS] = 0
      it[Keys.PIN_LOCKED_UNTIL_MS] = 0L
    }
  }

  suspend fun clearDatasetVerification() {
    dataStore.edit {
      it[Keys.FIRST_INSTALL_VERIFIED] = false
      it[Keys.VERIFIED_EAR] = 0
      it[Keys.VERIFIED_NOSE] = 0
      it[Keys.VERIFIED_THROAT] = 0
      it[Keys.VERIFIED_TOTAL] = 0
    }
  }
}
