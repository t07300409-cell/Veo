package app.velo.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Автоматическая загрузка актуальных баз маршрутизации.
 * Источник — открытые списки v2fly/domain-list-community (GitHub/CDN).
 * Результат кэшируется в файлах приложения; при ошибке сети используются
 * встроенные списки (DomainLists) и ранее загруженный кэш.
 */
object RulesRepository {

    private const val DLC_BASE =
        "https://raw.githubusercontent.com/v2fly/domain-list-community/master/data/"

    private val YOUTUBE_SOURCES = listOf("youtube")
    private val AI_SOURCES = listOf("openai", "anthropic", "google-gemini")
    private val SOCIAL_SOURCES = listOf("instagram", "facebook", "twitter", "discord", "tiktok")

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private fun cacheFile(context: Context) = File(context.filesDir, "rules.json")

    fun load(context: Context): DomainRules {
        return try {
            val json = JSONObject(cacheFile(context).readText())
            DomainRules(
                youtube = json.getJSONArray("youtube").toDomainList(),
                ai = json.getJSONArray("ai").toDomainList(),
                social = json.getJSONArray("social").toDomainList(),
                ruDns = json.getJSONArray("ru_dns").toDomainList(),
                updatedAt = json.optLong("updated", 0L),
            )
        } catch (_: Exception) {
            DomainRules(
                youtube = DomainLists.BAKED_YOUTUBE,
                ai = DomainLists.BAKED_AI,
                social = DomainLists.BAKED_SOCIAL,
                ruDns = DomainLists.BAKED_RU_DNS,
                updatedAt = 0L,
            )
        }
    }

    /**
     * Скачивает свежие списки и сохраняет объединённый результат.
     * @return true, если хотя бы один источник обновился.
     */
    suspend fun refresh(context: Context): Boolean = withContext(Dispatchers.IO) {
        val youtube = fetchSet(YOUTUBE_SOURCES) + DomainLists.BAKED_YOUTUBE
        val ai = fetchSet(AI_SOURCES) + DomainLists.BAKED_AI
        val social = fetchSet(SOCIAL_SOURCES) + DomainLists.BAKED_SOCIAL
        val anyUpdated = youtube.size > DomainLists.BAKED_YOUTUBE.size ||
            ai.size > DomainLists.BAKED_AI.size ||
            social.size > DomainLists.BAKED_SOCIAL.size

        val json = JSONObject().apply {
            put("updated", System.currentTimeMillis())
            put("youtube", JSONArray(youtube.sorted()))
            put("ai", JSONArray(ai.sorted()))
            put("social", JSONArray(social.sorted()))
            put("ru_dns", JSONArray(DomainLists.BAKED_RU_DNS.sorted()))
        }
        try {
            cacheFile(context).writeText(json.toString())
            SettingsStore.setRulesUpdatedAt(context, System.currentTimeMillis())
        } catch (_: Exception) {
        }
        anyUpdated
    }

    /** Скачивает и рекурсивно разворачивает списки (include:…) в множество доменов. */
    private suspend fun fetchSet(roots: List<String>): Set<String> = coroutineScope {
        val jobs = roots.map { root -> async { expand(root, mutableSetOf()) } }
        jobs.flatMap { runCatching { it.await() }.getOrDefault(emptyList()) }.toSet()
    }

    private suspend fun expand(name: String, visited: MutableSet<String>): List<String> =
        withContext(Dispatchers.IO) {
            if (!visited.add(name) || visited.size > 60) return@withContext emptyList()
            val body = try {
                val request = Request.Builder().url(DLC_BASE + name).build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    response.body?.string()
                }
            } catch (_: Exception) {
                null
            } ?: return@withContext emptyList()

            val result = mutableListOf<String>()
            for (rawLine in body.lineSequence()) {
                val line = rawLine.substringBefore('#').trim()
                if (line.isEmpty()) continue
                val token = line.split(Regex("\\s+")).first()
                when {
                    token.startsWith("include:") ->
                        result += runCatching { expand(token.removePrefix("include:"), visited) }
                            .getOrDefault(emptyList())

                    token.startsWith("keyword:") || token.startsWith("regexp:") -> Unit

                    token.startsWith("full:") -> token.removePrefix("full:").takeIf { it.isNotBlank() }
                        ?.let { result += it }

                    else -> {
                        val domain = token.substringBefore('@')
                            .removePrefix("domain:").removePrefix("full:")
                        if (domain.isNotBlank() && domain.contains('.')) result += domain
                    }
                }
            }
            result
        }

    private fun JSONArray.toDomainList(): List<String> =
        (0 until length()).mapNotNull { i -> optString(i).takeIf { it.isNotBlank() } }
}
