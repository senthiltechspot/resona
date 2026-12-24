package app.resona.server

import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Stream and artwork URLs carry a media token (`?mt=`) from when they were built: hours ago for a
 * long queue, or before the server ended that session. This puts the current token in as each
 * request leaves, and when the server refuses it, gets a new one and tries once more. Without it, a
 * queue or cached artwork URL stops working for good once its token does.
 *
 * Only for URLs of [client]'s own server; everything else passes untouched.
 */
class MediaTokenInterceptor(private val client: () -> ResonaServerClient?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if ("mt" !in request.url.queryParameterNames) return chain.proceed(request)
        val server = client()?.takeIf { it.serves(request.url) } ?: return chain.proceed(request)

        fun with(token: String) = request.newBuilder().url(request.url.newBuilder().setQueryParameter("mt", token).build()).build()
        val token = fresh(server, rejected = null) ?: request.url.queryParameter("mt").orEmpty()
        val response = chain.proceed(with(token))
        if (response.code != 401) return response
        val next = fresh(server, rejected = token) ?: return response
        response.close()
        return chain.proceed(with(next))
    }

    /** Runs on an OkHttp or player loading thread, never on main. Null when no token can be had. */
    private fun fresh(server: ResonaServerClient, rejected: String?): String? = try {
        runBlocking { server.ensureMediaToken(rejected) }
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException("cancelled")
    } catch (e: IOException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
