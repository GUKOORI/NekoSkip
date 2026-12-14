package com.koori.skipad.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.koori.skipad.data.model.AppSettings
import com.koori.skipad.data.model.ExactSkipRule
import com.koori.skipad.data.model.RulesConfig
import com.koori.skipad.data.model.SkipLogEntry
import com.koori.skipad.data.model.SkipStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.time.LocalDate

private val Context.skipAdDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "skip_ad_preferences"
)

class SkipRepository private constructor(private val appContext: Context) {

    private val dataStore = appContext.skipAdDataStore
    private val defaultRulesJsonCache: String by lazy {
        DefaultRulesProvider.loadDefaultRulesJson(appContext)
    }

    private object Keys {
        val SERVICE_ENABLED_BY_USER = booleanPreferencesKey("service_enabled_by_user")
        val GENERIC_KEYWORD_ENABLED = booleanPreferencesKey("generic_keyword_enabled")
        val DETECTION_WINDOW_MS = longPreferencesKey("detection_window_ms")
        val WHITELIST_PACKAGES = stringSetPreferencesKey("whitelist_packages")
        val HOT_RESUME_DETECTION_ENABLED = booleanPreferencesKey("hot_resume_detection_enabled")
        val WECHAT_MINI_PROGRAM_SKIP_ENABLED = booleanPreferencesKey("wechat_mini_program_skip_enabled")
        val SHOW_TOAST_ON_SKIP = booleanPreferencesKey("show_toast_on_skip")
        val ELDER_MODE_ENABLED = booleanPreferencesKey("elder_mode_enabled")
        val TOTAL_SKIP_COUNT = intPreferencesKey("total_skip_count")
        val TODAY_SKIP_COUNT = intPreferencesKey("today_skip_count")
        val LAST_SKIP_DATE = stringPreferencesKey("last_skip_date")
        val SKIP_LOGS_JSON = stringPreferencesKey("skip_logs_json")
        val RULES_JSON = stringPreferencesKey("rules_json")
    }

    private val safePreferences: Flow<Preferences> = dataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    val settingsFlow: Flow<AppSettings> = safePreferences.map { prefs ->
        AppSettings(
            serviceEnabledByUser = prefs[Keys.SERVICE_ENABLED_BY_USER] ?: true,
            genericKeywordEnabled = prefs[Keys.GENERIC_KEYWORD_ENABLED] ?: true,
            detectionWindowMs = (prefs[Keys.DETECTION_WINDOW_MS] ?: DEFAULT_WINDOW_MS)
                .coerceIn(MIN_WINDOW_MS, MAX_WINDOW_MS),
            whitelistPackages = prefs[Keys.WHITELIST_PACKAGES] ?: emptySet(),
            hotResumeDetectionEnabled = prefs[Keys.HOT_RESUME_DETECTION_ENABLED] ?: true,
            wechatMiniProgramSkipEnabled = prefs[Keys.WECHAT_MINI_PROGRAM_SKIP_ENABLED] ?: true,
            showToastOnSkip = prefs[Keys.SHOW_TOAST_ON_SKIP] ?: false,
            elderModeEnabled = prefs[Keys.ELDER_MODE_ENABLED] ?: false
        )
    }

    val statsFlow: Flow<SkipStats> = safePreferences.map { prefs ->
        val today = todayDateString()
        val storedDate = prefs[Keys.LAST_SKIP_DATE].orEmpty()
        val todayCount = if (storedDate == today) {
            prefs[Keys.TODAY_SKIP_COUNT] ?: 0
        } else {
            0
        }
        SkipStats(
            totalSkipCount = prefs[Keys.TOTAL_SKIP_COUNT] ?: 0,
            todaySkipCount = todayCount,
            lastSkipDate = storedDate
        )
    }

    val logsFlow: Flow<List<SkipLogEntry>> = safePreferences.map { prefs ->
        val raw = prefs[Keys.SKIP_LOGS_JSON]
        if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching {
                DefaultRulesProvider.jsonFormat.decodeFromString<List<SkipLogEntry>>(raw)
            }.getOrDefault(emptyList())
        }
    }

    val rulesJsonFlow: Flow<String> = safePreferences.map { prefs ->
        prefs[Keys.RULES_JSON]?.takeIf { it.isNotBlank() } ?: defaultRulesJsonCache
    }

    val rulesConfigFlow: Flow<RulesConfig> = rulesJsonFlow.map { rawJson ->
        DefaultRulesProvider.parseAndValidate(rawJson).getOrElse {
            DefaultRulesProvider.parseAndValidate(defaultRulesJsonCache)
                .getOrDefault(RulesConfig())
        }
    }

    suspend fun setServiceEnabledByUser(enabled: Boolean) {
        dataStore.edit { it[Keys.SERVICE_ENABLED_BY_USER] = enabled }
    }

    suspend fun setGenericKeywordEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.GENERIC_KEYWORD_ENABLED] = enabled }
    }

    suspend fun setDetectionWindowMs(windowMs: Long) {
        val clamped = windowMs.coerceIn(MIN_WINDOW_MS, MAX_WINDOW_MS)
        dataStore.edit { it[Keys.DETECTION_WINDOW_MS] = clamped }
    }

    suspend fun setHotResumeDetectionEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.HOT_RESUME_DETECTION_ENABLED] = enabled }
    }

    suspend fun setWechatMiniProgramSkipEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.WECHAT_MINI_PROGRAM_SKIP_ENABLED] = enabled }
    }

    suspend fun setShowToastOnSkip(enabled: Boolean) {
        dataStore.edit { it[Keys.SHOW_TOAST_ON_SKIP] = enabled }
    }

    suspend fun setElderModeEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ELDER_MODE_ENABLED] = enabled }
    }

    suspend fun addToWhitelist(packageName: String) {
        val cleaned = packageName.trim()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[Keys.WHITELIST_PACKAGES] ?: emptySet()
            prefs[Keys.WHITELIST_PACKAGES] = current + cleaned
        }
    }

    suspend fun removeFromWhitelist(packageName: String) {
        val cleaned = packageName.trim()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[Keys.WHITELIST_PACKAGES] ?: emptySet()
            prefs[Keys.WHITELIST_PACKAGES] = current - cleaned
        }
    }

    suspend fun saveCustomRulesJson(rawJson: String): Result<RulesConfig> {
        val parsed = DefaultRulesProvider.parseAndValidate(rawJson)
        if (parsed.isSuccess) {
            val formatted = DefaultRulesProvider.encodePretty(parsed.getOrThrow())
            dataStore.edit { it[Keys.RULES_JSON] = formatted }
        }
        return parsed
    }

    /**
     * 导入 JSON 规则：支持合并模式（按 id 更新或插入最前）或完全覆盖模式。
     */
    suspend fun importRulesJson(rawJson: String, overwrite: Boolean): Result<Int> {
        val parsed = DefaultRulesProvider.parseAndValidate(rawJson)
        if (parsed.isFailure) {
            return Result.failure(parsed.exceptionOrNull()!!)
        }
        val incoming = parsed.getOrThrow()
        val finalConfig = if (overwrite) {
            incoming.copy(updatedAt = todayDateString())
        } else {
            val current = rulesConfigFlow.first()
            val incomingIds = incoming.rules.map { it.id }.toSet()
            val keptExisting = current.rules.filterNot { it.id in incomingIds }
            current.copy(
                version = maxOf(current.version, incoming.version),
                updatedAt = todayDateString(),
                rules = incoming.rules + keptExisting
            )
        }
        val formatted = DefaultRulesProvider.encodePretty(finalConfig)
        dataStore.edit { it[Keys.RULES_JSON] = formatted }
        return Result.success(incoming.rules.size)
    }

    suspend fun upsertExactRule(rule: ExactSkipRule) {
        val current = rulesConfigFlow.first()
        val remaining = current.rules.filterNot { it.id == rule.id }
        val updated = current.copy(
            updatedAt = todayDateString(),
            rules = listOf(rule) + remaining
        )
        val formatted = DefaultRulesProvider.encodePretty(updated)
        dataStore.edit { it[Keys.RULES_JSON] = formatted }
    }

    suspend fun deleteRule(ruleId: String) {
        val current = rulesConfigFlow.first()
        val updated = current.copy(
            updatedAt = todayDateString(),
            rules = current.rules.filterNot { it.id == ruleId }
        )
        val formatted = DefaultRulesProvider.encodePretty(updated)
        dataStore.edit { it[Keys.RULES_JSON] = formatted }
    }

    suspend fun toggleRuleEnabled(ruleId: String, enabled: Boolean) {
        val currentConfig = rulesConfigFlow.first()
        val updated = currentConfig.copy(
            rules = currentConfig.rules.map { rule ->
                if (rule.id == ruleId) rule.copy(enabled = enabled) else rule
            }
        )
        val formatted = DefaultRulesProvider.encodePretty(updated)
        dataStore.edit { it[Keys.RULES_JSON] = formatted }
    }

    suspend fun resetRulesToDefault() {
        dataStore.edit { it.remove(Keys.RULES_JSON) }
    }

    suspend fun recordSkip(entry: SkipLogEntry) {
        val today = todayDateString()
        dataStore.edit { prefs ->
            val total = (prefs[Keys.TOTAL_SKIP_COUNT] ?: 0) + 1
            val storedDate = prefs[Keys.LAST_SKIP_DATE].orEmpty()
            val todayCount = if (storedDate == today) {
                (prefs[Keys.TODAY_SKIP_COUNT] ?: 0) + 1
            } else {
                1
            }
            prefs[Keys.TOTAL_SKIP_COUNT] = total
            prefs[Keys.TODAY_SKIP_COUNT] = todayCount
            prefs[Keys.LAST_SKIP_DATE] = today

            val existing = prefs[Keys.SKIP_LOGS_JSON]?.let { raw ->
                runCatching {
                    DefaultRulesProvider.jsonFormat.decodeFromString<List<SkipLogEntry>>(raw)
                }.getOrDefault(emptyList())
            } ?: emptyList()

            val updatedLogs = (listOf(entry) + existing).take(MAX_LOG_ENTRIES)
            prefs[Keys.SKIP_LOGS_JSON] = DefaultRulesProvider.jsonFormat.encodeToString(updatedLogs)
        }
    }

    suspend fun clearLogs() {
        dataStore.edit { it.remove(Keys.SKIP_LOGS_JSON) }
    }

    private fun todayDateString(): String = LocalDate.now().toString()

    companion object {
        const val DEFAULT_WINDOW_MS = 4500L
        const val MIN_WINDOW_MS = 2000L
        const val MAX_WINDOW_MS = 8000L
        private const val MAX_LOG_ENTRIES = 100

        @Volatile
        private var instance: SkipRepository? = null

        fun getInstance(context: Context): SkipRepository {
            return instance ?: synchronized(this) {
                instance ?: SkipRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
