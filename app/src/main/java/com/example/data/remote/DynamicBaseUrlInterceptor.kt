package com.example.data.remote

import com.example.data.local.StoredSession
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Динамически подставляет настраиваемый базовый адрес сервера и заголовок Authorization: Bearer <token>.
 * Проверка TLS/HTTPS-сертификатов не отключается — используется стандартный системный TrustManager.
 */
class DynamicBaseUrlInterceptor(
    private val baseUrlProvider: () -> String,
    private val tokenProvider: () -> String?
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val configuredRaw = baseUrlProvider().ifBlank { StoredSession.DEFAULT_BASE_URL }
        val configuredUrl = configuredRaw.toHttpUrlOrNull()
            ?: throw IOException("Некорректный адрес сервера: $configuredRaw")

        val pathSegments = originalRequest.url.encodedPathSegments.filter { it.isNotEmpty() }
        val newUrlBuilder = configuredUrl.newBuilder()
        pathSegments.forEach { segment ->
            newUrlBuilder.addEncodedPathSegment(segment)
        }
        for (i in 0 until originalRequest.url.querySize) {
            newUrlBuilder.addQueryParameter(
                originalRequest.url.queryParameterName(i),
                originalRequest.url.queryParameterValue(i)
            )
        }

        val requestBuilder = originalRequest.newBuilder()
            .url(newUrlBuilder.build())
            .header("Accept", "application/json")

        val token = tokenProvider()
        if (!token.isNullOrBlank() && originalRequest.header("Authorization") == null) {
            requestBuilder.header("Authorization", "Bearer $token")
        }

        return chain.proceed(requestBuilder.build())
    }
}
