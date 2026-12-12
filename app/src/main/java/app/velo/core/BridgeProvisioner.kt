package app.velo.core

import android.content.Context
import app.velo.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Мастер подключения облачного моста «в один клик».
 *
 * По API-токену Cloudflare приложение само:
 *  1) проверяет токен, 2) находит аккаунт, 3) разворачивает Worker-ретранслятор
 *  (VLESS over WebSocket), 4) включает бесплатный домен *.workers.dev,
 *  5) проверяет работоспособность — и сохраняет параметры моста.
 * Пользователю не нужно руками редактировать никакие конфиги.
 */
object BridgeProvisioner {

    enum class Step { VERIFY_TOKEN, FIND_ACCOUNT, DEPLOY, SUBDOMAIN, TEST }

    private const val API = "https://api.cloudflare.com/client/v4"
    private const val SCRIPT_NAME = "velo-bridge"
    private const val WORKER_PATH = "/check"

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /** Последовательное развёртывание моста. Возвращает имя хоста worker'а. */
    suspend fun provision(
        context: Context,
        token: String,
        uuid: String,
        onProgress: suspend (Step, String) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            // 1. Проверка токена
            onProgress(Step.VERIFY_TOKEN, "Проверка токена…")
            val verify = get("$API/user/tokens/verify", token)
            check(verify.optBoolean("success")) { "Токен отклонён Cloudflare" }
            check(verify.getJSONObject("result").optString("status") == "active") {
                "Токен неактивен (status != active)"
            }

            // 2. Аккаунт
            onProgress(Step.FIND_ACCOUNT, "Поиск аккаунта…")
            val accounts = get("$API/accounts", token)
            val accountId = accounts.getJSONArray("result").getJSONObject(0).getString("id")

            // 3. Развёртывание Worker-скрипта
            onProgress(Step.DEPLOY, "Развёртывание Worker на аккаунте…")
            deployWorker(context, token, accountId, uuid)

            // 4. Включение публичного домена *.workers.dev
            onProgress(Step.SUBDOMAIN, "Включение домена *.workers.dev…")
            post(
                "$API/accounts/$accountId/workers/scripts/$SCRIPT_NAME/subdomain",
                token,
                JSONObject().put("enabled", true),
            )
            val subdomain = get("$API/accounts/$accountId/workers/subdomain", token)
                .getJSONObject("result")
                .getString("subdomain")
            val host = "$SCRIPT_NAME.$subdomain.workers.dev"

            // 5. Проверка
            onProgress(Step.TEST, "Проверка моста…")
            check(testBridge(host)) { "Worker развёрнут, но не отвечает по адресу $host" }
            host
        }
    }

    /** Проверка работающего моста: Worker отвечает на /check. */
    suspend fun testBridge(host: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://$host$WORKER_PATH")
                .build()
            http.newCall(request).execute().use { response ->
                response.isSuccessful && (response.body?.string() ?: "").contains("velo")
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun deployWorker(context: Context, token: String, accountId: String, uuid: String) {
        val script = context.assets.open("velo-bridge-worker.js").use { it.readBytes() }

        val metadata = JSONObject().apply {
            put("main_module", "velo-bridge-worker.js")
            put("compatibility_date", "2025-01-01")
            put(
                "bindings",
                JSONArray().put(
                    JSONObject()
                        .put("type", "plain_text")
                        .put("name", "VELO_UUID")
                        .put("text", uuid),
                ),
            )
        }

        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "metadata",
                null,
                metadata.toString().toRequestBody("application/json".toMediaType()),
            )
            .addFormDataPart(
                "velo-bridge-worker.js",
                "velo-bridge-worker.js",
                script.asRequestBody("application/javascript+module".toMediaType()),
            )
            .build()

        val request = Request.Builder()
            .url("$API/accounts/$accountId/workers/scripts/$SCRIPT_NAME")
            .header("Authorization", "Bearer $token")
            .put(body)
            .build()

        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            if (!response.isSuccessful || !json.optBoolean("success", false)) {
                val errors = json.optJSONArray("errors") ?: JSONArray()
                val message = if (errors.length() > 0) errors.getJSONObject(0).optString("message") else text.take(300)
                throw IllegalStateException("Ошибка развёртывания Worker: $message")
            }
        }
    }

    private fun get(url: String, token: String): JSONObject = call(Request.Builder().url(url).header("Authorization", "Bearer $token").get().build())

    private fun post(url: String, token: String, body: JSONObject): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return call(request)
    }

    private fun call(request: Request): JSONObject {
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            if (!response.isSuccessful) {
                val errors = json.optJSONArray("errors") ?: JSONArray()
                val message = if (errors.length() > 0) errors.getJSONObject(0).optString("message") else text.take(300)
                throw IllegalStateException("Cloudflare API: $message")
            }
            return json
        }
    }
}
