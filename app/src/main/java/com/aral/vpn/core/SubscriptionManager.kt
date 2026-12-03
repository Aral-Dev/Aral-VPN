package com.aral.vpn.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class UserSubscription(
    val name: String,
    val url: String,
    val lastSync: Long = 0L,
    val pinned: Boolean = false
)

data class SubSyncResult(
    val subscription: UserSubscription,
    val profiles: List<ProxyProfile>,
    val error: String?
)

/**
 * Fetches a user-owned subscription URL (v2rayNG-compatible):
 *  - Sends UA "v2rayNG/..." so subscription backends return the raw list.
 *  - If the body is not a link list, tries base64 decoding, then splits lines.
 */
object SubscriptionManager {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun fetch(name: String, url: String, source: String = "sub"): SubSyncResult =
        withContext(Dispatchers.IO) {
            val sub = UserSubscription(name, url, System.currentTimeMillis())
            if (url.isBlank() || !url.startsWith("http")) {
                return@withContext SubSyncResult(sub, emptyList(), "آدرس سابسکریپشن نامعتبر است")
            }
            try {
                val request = Request.Builder()
                    .url(url.trim())
                    .header("User-Agent", "v2rayNG/1.8.23")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext SubSyncResult(
                            sub, emptyList(), "خطای سرور: HTTP ${response.code}"
                        )
                    }
                    val body = response.body?.string()
                    if (body.isNullOrBlank()) {
                        return@withContext SubSyncResult(sub, emptyList(), "پاسخ خالی از سرور")
                    }
                    val text = decodeIfNeeded(body)
                    val profiles = text.lines()
                        .mapNotNull { line ->
                            ConfigParser.parseShareLink(line, source)
                                ?.copy(groupName = name)
                        }
                    if (profiles.isEmpty()) {
                        SubSyncResult(sub, emptyList(), "هیچ کانفیگ معتبری در پاسخ نبود")
                    } else {
                        SubSyncResult(sub, profiles, null)
                    }
                }
            } catch (e: Exception) {
                SubSyncResult(sub, emptyList(), e.message ?: "خطای شبکه")
            }
        }

    /** If the payload looks like base64 (no "://"), decode it. */
    fun decodeIfNeeded(body: String): String {
        val trimmed = body.trim()
        return if (!trimmed.contains("://") && trimmed.length > 16) {
            ConfigParser.b64Decode(trimmed) ?: body
        } else {
            body
        }
    }
}
