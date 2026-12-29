package com.dororong.rodi.core.data.source.remote.network

import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import java.io.IOException

/** 디버그 전용. URL과 예외 메시지에는 검색어와 위치가 들어갈 수 있다. */
internal class HttpStatusInterceptor(
    private val logger: HttpLoggingInterceptor.Logger = HttpLoggingInterceptor.Logger.DEFAULT,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val method = when (request.method) {
            "GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS" -> request.method
            else -> "OTHER"
        }
        val response = try {
            chain.proceed(request)
        } catch (error: IOException) {
            logger.log("HTTP $method IO_FAILURE")
            throw error
        }
        logger.log("HTTP $method ${response.code / 100}xx")
        return response
    }
}
