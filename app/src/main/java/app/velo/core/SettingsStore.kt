package app.velo.core

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.veloDataStore by preferencesDataStore(name = "velo_settings")

data class VeloSettings(
    val bridgeHost: String,
    val bridgeUuid: String,
    val cfToken: String,
    val youtubeEnabled: Boolean,
    val aiEnabled: Boolean,
    val socialEnabled: Boolean,
    val echEnabled: Boolean,
    val excludedPackages: Set<String>,
    val dynamicColors: Boolean,
    val autoUpdateRules: Boolean,
    val rulesUpdatedAt: Long,
) {
    val bridgeConfigured: Boolean
        get() = bridgeHost.isNotBlank() && bridgeUuid.isNotBlank()
}

/** Хранилище настроек (DataStore). Никаких JSON-конфигов пользователю показано не бывает. */
object SettingsStore {

    private val KEY_BRIDGE_HOST = stringPreferencesKey("bridge_host")
    private val KEY_BRIDGE_UUID = stringPreferencesKey("bridge_uuid")
    private val KEY_CF_TOKEN = stringPreferencesKey("cf_token")
    private val KEY_YOUTUBE = booleanPreferencesKey("cat_youtube")
    private val KEY_AI = booleanPreferencesKey("cat_ai")
    private val KEY_SOCIAL = booleanPreferencesKey("cat_social")
    private val KEY_ECH = booleanPreferencesKey("ech_enabled")
    private val KEY_EXCLUDED = stringSetPreferencesKey("excluded_packages")
    private val KEY_DYNAMIC = booleanPreferencesKey("dynamic_colors")
    private val KEY_AUTO_UPDATE = booleanPreferencesKey("auto_update_rules")
    private val KEY_RULES_UPDATED = longPreferencesKey("rules_updated_at")

    fun flow(context: Context): Flow<VeloSettings> = context.veloDataStore.data.map { p ->
        VeloSettings(
            bridgeHost = p[KEY_BRIDGE_HOST] ?: "",
            bridgeUuid = p[KEY_BRIDGE_UUID] ?: "",
            cfToken = p[KEY_CF_TOKEN] ?: "",
            youtubeEnabled = p[KEY_YOUTUBE] ?: true,
            aiEnabled = p[KEY_AI] ?: true,
            socialEnabled = p[KEY_SOCIAL] ?: true,
            echEnabled = p[KEY_ECH] ?: false,
            excludedPackages = p[KEY_EXCLUDED] ?: AppCatalog.DEFAULT_EXCLUDED,
            dynamicColors = p[KEY_DYNAMIC] ?: true,
            autoUpdateRules = p[KEY_AUTO_UPDATE] ?: true,
            rulesUpdatedAt = p[KEY_RULES_UPDATED] ?: 0L,
        )
    }

    suspend fun current(context: Context): VeloSettings = flow(context).first()

    suspend fun saveBridge(context: Context, host: String, uuid: String, token: String) {
        context.veloDataStore.edit {
            it[KEY_BRIDGE_HOST] = host.trim().removePrefix("https://").removePrefix("wss://").trimEnd('/')
            it[KEY_BRIDGE_UUID] = uuid
            if (token.isNotBlank()) it[KEY_CF_TOKEN] = token
        }
    }

    suspend fun clearBridge(context: Context) {
        context.veloDataStore.edit {
            it.remove(KEY_BRIDGE_HOST)
            it.remove(KEY_BRIDGE_UUID)
            it.remove(KEY_CF_TOKEN)
        }
    }

    suspend fun setCategories(context: Context, youtube: Boolean, ai: Boolean, social: Boolean) {
        context.veloDataStore.edit {
            it[KEY_YOUTUBE] = youtube
            it[KEY_AI] = ai
            it[KEY_SOCIAL] = social
        }
    }

    suspend fun setEchEnabled(context: Context, enabled: Boolean) {
        context.veloDataStore.edit { it[KEY_ECH] = enabled }
    }

    suspend fun setExcludedPackages(context: Context, packages: Set<String>) {
        context.veloDataStore.edit { it[KEY_EXCLUDED] = packages }
    }

    suspend fun setDynamicColors(context: Context, enabled: Boolean) {
        context.veloDataStore.edit { it[KEY_DYNAMIC] = enabled }
    }

    suspend fun setAutoUpdateRules(context: Context, enabled: Boolean) {
        context.veloDataStore.edit { it[KEY_AUTO_UPDATE] = enabled }
    }

    suspend fun setRulesUpdatedAt(context: Context, timestamp: Long) {
        context.veloDataStore.edit { it[KEY_RULES_UPDATED] = timestamp }
    }

    fun newUuid(): String = UUID.randomUUID().toString()
}
