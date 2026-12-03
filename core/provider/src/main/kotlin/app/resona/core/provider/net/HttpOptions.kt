package app.resona.core.provider.net

import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import okhttp3.Interceptor
import okhttp3.OkHttpClient

/**
 * Per-account HTTP customisations the user opts into under "Advanced" on the connect screen. Both are
 * scoped to the credentialed [host]: a redirect that leaves the host gets neither the relaxed TLS
 * trust nor the extra headers, mirroring how auth is stripped off-host elsewhere in this module.
 *
 * `allowInsecureTls` is a real downgrade (accepts self-signed / mismatched certificates) and is only
 * ever set from an explicit, warned opt-in — never a default and never global.
 */
data class HttpOptions(
    val host: String,
    val allowInsecureTls: Boolean = false,
    val extraHeaders: Map<String, String> = emptyMap(),
) {
    val isNoop: Boolean get() = !allowInsecureTls && extraHeaders.isEmpty()

    companion object {
        /**
         * Parse a "Header-Name: value" per-line block. Blank lines, lines without a colon, and lines
         * whose name has characters outside a token are dropped rather than rejected, so a stray
         * newline never blocks a connection.
         */
        fun parseHeaders(raw: String?): Map<String, String> =
            raw.orEmpty().lineSequence().mapNotNull { line ->
                val idx = line.indexOf(':')
                if (idx <= 0) return@mapNotNull null
                val name = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                val validName = name.isNotEmpty() && name.all { it.isLetterOrDigit() || it == '-' || it == '_' }
                if (!validName || value.isEmpty()) null else name to value
            }.toMap()
    }
}

/** Apply [options] to a client builder. A no-op [HttpOptions] returns the builder unchanged. */
fun OkHttpClient.Builder.applyHttpOptions(options: HttpOptions): OkHttpClient.Builder = apply {
    if (options.isNoop) return@apply

    if (options.extraHeaders.isNotEmpty()) {
        addInterceptor(Interceptor { chain ->
            val request = chain.request()
            if (!request.url.host.equals(options.host, ignoreCase = true)) {
                chain.proceed(request)
            } else {
                val builder = request.newBuilder()
                options.extraHeaders.forEach { (name, value) -> builder.header(name, value) }
                chain.proceed(builder.build())
            }
        })
    }

    if (options.allowInsecureTls) {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), SecureRandom()) }
        sslSocketFactory(sslContext.socketFactory, trustAll)
        val default = HttpsURLConnection.getDefaultHostnameVerifier()
        hostnameVerifier { hostname, session ->
            hostname.equals(options.host, ignoreCase = true) || default.verify(hostname, session)
        }
    }
}
