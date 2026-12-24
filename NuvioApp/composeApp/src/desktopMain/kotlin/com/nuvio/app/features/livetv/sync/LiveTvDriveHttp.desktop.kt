package com.nuvio.app.features.livetv.sync

import com.nuvio.app.core.network.DesktopIPv4FirstDns
import com.nuvio.app.core.storage.DesktopStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit

internal actual object LiveTvDriveHttp {
    private val store by lazy { DesktopStorage.store("livetv_drive_sync") }

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(DesktopIPv4FirstDns())
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    actual suspend fun postForm(url: String, fields: Map<String, String>): DriveHttpResponse = withContext(Dispatchers.IO) {
        val form = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        http.newCall(Request.Builder().url(url).post(form).build()).execute().use { response ->
            DriveHttpResponse(response.code, response.body?.string().orEmpty())
        }
    }

    actual suspend fun request(method: String, url: String, token: String, contentType: String?, body: String?): DriveHttpResponse =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(url).header("Authorization", "Bearer $token")
            val requestBody = body?.toRequestBody((contentType ?: "application/json; charset=UTF-8").toMediaType())
            when (method.uppercase()) {
                "POST" -> builder.post(requestBody ?: "".toRequestBody(null))
                "PATCH" -> builder.patch(requestBody ?: "".toRequestBody(null))
                "DELETE" -> builder.delete()
                else -> builder.get()
            }
            http.newCall(builder.build()).execute().use { response ->
                DriveHttpResponse(response.code, response.body?.string().orEmpty())
            }
        }

    actual fun getString(key: String): String? = store.getString(key)
    actual fun putString(key: String, value: String?) = store.putString(key, value)
    actual fun getLong(key: String): Long = store.getString(key)?.toLongOrNull() ?: 0L
    actual fun putLong(key: String, value: Long) = store.putString(key, value.toString())
    actual fun getBoolean(key: String, default: Boolean): Boolean = store.getBoolean(key) ?: default
    actual fun putBoolean(key: String, value: Boolean) = store.putBoolean(key, value)

    actual fun decodeBase64Url(text: String): String? = runCatching {
        String(Base64.getUrlDecoder().decode(text.trimEnd('=')), Charsets.UTF_8)
    }.getOrNull()

    actual fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
