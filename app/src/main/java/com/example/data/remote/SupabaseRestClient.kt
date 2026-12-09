package com.example.data.remote

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Lightweight Supabase REST/Auth/Edge/Storage HTTPS client.
 * Explicitly supports modern `sb_publishable_...` keys (and legacy anon keys) via BuildConfig.
 * NEVER accepts or transmits `sb_secret_` / `service_role` keys or payment secrets.
 */
class SupabaseRestClient(
    private val overrideBaseUrl: String? = null,
    private val overridePublishableKey: String? = null,
    private val forceDisabled: Boolean = false,
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    val baseUrl: String = (overrideBaseUrl ?: BuildConfig.SUPABASE_URL).trim().trimEnd('/')

    val publishableKey: String = run {
        if (overridePublishableKey != null) {
            overridePublishableKey.trim()
        } else {
            listOf(
                BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim(),
                BuildConfig.SUPABASE_ANON_KEY.trim(),
            ).firstOrNull { it.isNotBlank() && it != "UNCONFIGURED" }.orEmpty()
        }
    }

    val isPublishableKeyFormat: Boolean
        get() = publishableKey.startsWith("sb_publishable_")

    val isSecretKeyRejected: Boolean
        get() = publishableKey.startsWith("sb_secret_")

    val isConfigured: Boolean
        get() = !forceDisabled &&
            baseUrl.startsWith("https://") &&
            publishableKey.isNotBlank() &&
            publishableKey != "UNCONFIGURED" &&
            !isSecretKeyRejected

    data class HttpResult(
        val statusCode: Int,
        val body: String,
    )

    suspend fun fetchAuthSettings(): Result<JSONObject> =
        getJsonObject("/auth/v1/settings")

    suspend fun signInWithPassword(email: String, password: String): Result<JSONObject> =
        postJson(
            "/auth/v1/token?grant_type=password",
            JSONObject().apply {
                put("email", email)
                put("password", password)
            },
        )

    suspend fun signUp(
        email: String,
        password: String,
        fullName: String,
        phone: String,
    ): Result<JSONObject> =
        postJson(
            "/auth/v1/signup",
            JSONObject().apply {
                put("email", email)
                put("password", password)
                put(
                    "data",
                    JSONObject().apply {
                        put("full_name", fullName)
                        put("phone", phone)
                    },
                )
            },
        )

    suspend fun requestPasswordRecovery(email: String): Result<JSONObject> =
        postJson(
            "/auth/v1/recover",
            JSONObject().apply {
                put("email", email)
            },
        )

    suspend fun fetchActiveNetworks(userJwt: String? = null): Result<JSONArray> =
        getJsonArray("/rest/v1/networks?status=eq.active&select=*&order=created_at.desc", userJwt)

    suspend fun fetchActivePackages(userJwt: String? = null): Result<JSONArray> =
        getJsonArray("/rest/v1/card_packages?status=eq.active&select=*&order=price.asc", userJwt)

    suspend fun fetchMyStaffAssignments(userJwt: String, userId: String): Result<JSONArray> =
        getJsonArray(
            "/rest/v1/staff_assignments?user_id=eq.$userId&is_active=eq.true&select=role_id,network_id,roles(code,name_ar,is_owner)",
            userJwt,
        )

    suspend fun attemptAdminNetworkInsert(userJwt: String, name: String): HttpResult =
        rawPost(
            "/rest/v1/networks",
            JSONObject().apply {
                put("name", name)
                put("status", "active")
            },
            bearerToken = userJwt,
        )

    suspend fun attemptAdminAuditRead(userJwt: String): HttpResult =
        rawGet("/rest/v1/audit_logs?select=id&limit=1", bearerToken = userJwt)

    suspend fun invokeEdgeFunction(
        functionName: String,
        jwt: String,
        payload: JSONObject,
    ): Result<JSONObject> = postJson("/functions/v1/$functionName", payload, bearerToken = jwt)

    suspend fun uploadNetworkLogo(
        jwt: String,
        objectPath: String,
        bytes: ByteArray,
        mimeType: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase غير مهيأ بعد"))
        }
        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/storage/v1/object/network-logos/$objectPath")
                .addHeader("apikey", publishableKey)
                .addHeader("Authorization", "Bearer $jwt")
                .addHeader("x-upsert", "true")
                .post(bytes.toRequestBody(mimeType.toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("فشل رفع الشعار (${resp.code})")
                }
                "$baseUrl/storage/v1/object/public/network-logos/$objectPath"
            }
        }
    }

    private suspend fun getJsonObject(path: String, bearerToken: String? = null): Result<JSONObject> {
        if (!isConfigured) return Result.failure(IllegalStateException("Supabase غير مهيأ"))
        return runCatching {
            val res = rawGet(path, bearerToken)
            if (res.statusCode !in 200..299) {
                error(extractErrorMessage(res.body, res.statusCode))
            }
            JSONObject(res.body.ifBlank { "{}" })
        }
    }

    private suspend fun getJsonArray(path: String, bearerToken: String? = null): Result<JSONArray> {
        if (!isConfigured) return Result.failure(IllegalStateException("Supabase غير مهيأ"))
        return runCatching {
            val res = rawGet(path, bearerToken)
            if (res.statusCode !in 200..299) {
                error(extractErrorMessage(res.body, res.statusCode))
            }
            JSONArray(res.body.ifBlank { "[]" })
        }
    }

    private suspend fun postJson(
        path: String,
        body: JSONObject,
        bearerToken: String? = null,
    ): Result<JSONObject> {
        if (!isConfigured) {
            return Result.failure(IllegalStateException("Supabase غير مهيأ بعد"))
        }
        return runCatching {
            val res = rawPost(path, body, bearerToken)
            if (res.statusCode !in 200..299) {
                error(extractErrorMessage(res.body, res.statusCode))
            }
            JSONObject(res.body.ifBlank { "{}" })
        }
    }

    private suspend fun rawGet(path: String, bearerToken: String? = null): HttpResult =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder()
                .url("$baseUrl$path")
                .addHeader("apikey", publishableKey)
                .get()
            if (!bearerToken.isNullOrBlank()) {
                builder.addHeader("Authorization", "Bearer $bearerToken")
            }
            client.newCall(builder.build()).execute().use { resp ->
                HttpResult(resp.code, resp.body?.string().orEmpty())
            }
        }

    private suspend fun rawPost(
        path: String,
        body: JSONObject,
        bearerToken: String? = null,
    ): HttpResult = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url("$baseUrl$path")
            .addHeader("apikey", publishableKey)
            .addHeader("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (!bearerToken.isNullOrBlank()) {
            builder.addHeader("Authorization", "Bearer $bearerToken")
        }
        client.newCall(builder.build()).execute().use { resp ->
            HttpResult(resp.code, resp.body?.string().orEmpty())
        }
    }

    private fun extractErrorMessage(raw: String, code: Int): String {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return "HTTP $code"
        val errCode = obj.optString("code")
        val msg = obj.optString("error_description")
            .ifBlank { obj.optString("msg") }
            .ifBlank { obj.optString("message") }
            .ifBlank { obj.optString("error") }
            .ifBlank { "HTTP $code" }
        return if (errCode.isNotBlank()) "[$errCode] $msg" else msg
    }
}
