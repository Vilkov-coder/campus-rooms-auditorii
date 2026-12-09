package com.example.data.remote

import com.example.data.model.ApiFailure
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import retrofit2.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

object ApiErrorParser {

    private val moshi: Moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    fun fromThrowable(throwable: Throwable): ApiFailure {
        return when (throwable) {
            is SSLException -> ApiFailure.Network(
                "Ошибка проверки HTTPS-сертификата. Убедитесь, что сервер использует доверенный сертификат."
            )
            is UnknownHostException -> ApiFailure.Network(
                "Сервер недоступен. Проверьте интернет и адрес API."
            )
            is SocketTimeoutException -> ApiFailure.Network(
                "Превышено время ожидания ответа сервера."
            )
            is IOException -> ApiFailure.Network(
                throwable.message?.takeIf { it.isNotBlank() }
                    ?: "Нет соединения с сервером. Проверьте сеть."
            )
            else -> ApiFailure.Unexpected(
                code = null,
                userMessage = throwable.message ?: "Непредвиденная ошибка клиента."
            )
        }
    }

    fun fromHttpResponse(response: Response<*>): ApiFailure {
        val code = response.code()
        val rawBody = runCatching { response.errorBody()?.string() }.getOrNull().orEmpty()
        return parseHttpError(code = code, rawBody = rawBody)
    }

    fun parseHttpError(code: Int, rawBody: String): ApiFailure {
        return when (code) {
            401 -> {
                val detail = extractStringDetail(rawBody)
                ApiFailure.Unauthorized(
                    detail ?: "Сессия недействительна или завершена. Выполните вход повторно."
                )
            }
            404 -> {
                val detail = extractStringDetail(rawBody)
                ApiFailure.NotFound(
                    detail ?: "Аудитория не найдена или недоступна в текущем аккаунте."
                )
            }
            409 -> {
                val detail = extractStringDetail(rawBody)
                    ?: "Действие невозможно по правилам бронирования."
                ApiFailure.Conflict(detail)
            }
            422 -> parseValidationError(rawBody)
            else -> {
                val detail = extractStringDetail(rawBody)
                ApiFailure.Unexpected(
                    code = code,
                    userMessage = detail ?: "Ошибка сервера (HTTP $code)."
                )
            }
        }
    }

    private fun parseJsonMap(rawBody: String): Map<String, Any?>? {
        if (rawBody.isBlank()) return null
        return runCatching { mapAdapter.fromJson(rawBody) }.getOrNull()
    }

    private fun extractStringDetail(rawBody: String): String? {
        val detail = parseJsonMap(rawBody)?.get("detail")
        return (detail as? String)?.takeIf { it.isNotBlank() }
    }

    private fun parseValidationError(rawBody: String): ApiFailure.Validation {
        val fieldErrors = linkedMapOf<String, String>()
        var summary = "Проверьте корректность заполненных полей."

        val detail = parseJsonMap(rawBody)?.get("detail")
        when (detail) {
            is List<*> -> {
                val messages = mutableListOf<String>()
                detail.forEach { entry ->
                    val item = entry as? Map<*, *> ?: return@forEach
                    val rawMsg = (item["msg"] as? String) ?: "Некорректное значение"
                    val msg = translatePydanticMessage(rawMsg)
                    val locList = item["loc"] as? List<*>
                    val fieldName = extractFieldName(locList)
                    if (fieldName != null) {
                        fieldErrors[fieldName] = msg
                    } else {
                        fieldErrors["general"] = msg
                    }
                    messages.add(msg)
                }
                if (messages.isNotEmpty()) {
                    summary = messages.first()
                }
            }
            is String -> {
                if (detail.isNotBlank()) summary = detail
            }
        }

        return ApiFailure.Validation(
            userMessage = summary,
            fieldErrors = fieldErrors
        )
    }

    private fun extractFieldName(loc: List<*>?): String? {
        if (loc.isNullOrEmpty()) return null
        for (i in loc.size - 1 downTo 0) {
            val token = loc[i]?.toString().orEmpty()
            if (token.isNotBlank() && token != "body" && token != "query" && token != "path") {
                return token
            }
        }
        return null
    }

    private fun translatePydanticMessage(raw: String): String {
        val cleaned = raw.removePrefix("Value error, ").trim()
        return when {
            cleaned.contains("String should have at least", ignoreCase = true) ->
                "Значение слишком короткое"
            cleaned.contains("Input should be greater than or equal to", ignoreCase = true) ->
                "Значение должно быть не меньше допустимого минимума"
            cleaned.contains("Input should be less than or equal to", ignoreCase = true) ->
                "Значение превышает допустимый максимум"
            cleaned.contains("Input should be a valid integer", ignoreCase = true) ->
                "Введите целое число"
            cleaned.contains("Field required", ignoreCase = true) ->
                "Обязательное поле"
            else -> cleaned.ifBlank { "Некорректное значение" }
        }
    }
}
