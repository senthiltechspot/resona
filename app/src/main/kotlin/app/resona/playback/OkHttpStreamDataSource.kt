package app.resona.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import app.resona.account.AccountManager
import app.resona.core.provider.net.HttpOptions
import app.resona.core.provider.net.applyHttpOptions
import app.resona.net.LanHttp
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * OkHttp-backed Media3 [DataSource] for audio/video streams and offline downloads.
 *
 * Honors:
 * - [LanHttp] so LAN servers stay reachable when Wi-Fi has no internet,
 * - per-account [HttpOptions] (`allowInsecureTls` and custom proxy headers scoped to the host),
 * - WebDAV `https://user:pass@host/...` userinfo converted to `Authorization: Basic` on-host only
 *   (Android's `HttpURLConnection` ignores URL userinfo),
 * - SEC-5 credential stripping across cross-host redirects.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class OkHttpStreamDataSource(
    private val lanHttp: LanHttp,
    private val accountManager: AccountManager,
) : BaseDataSource(/* isNetwork = */ true) {

    class Factory(
        private val lanHttp: LanHttp,
        private val accountManager: AccountManager,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = OkHttpStreamDataSource(lanHttp, accountManager)
    }

    private var dataSpec: DataSpec? = null
    private var response: Response? = null
    private var stream: InputStream? = null
    private var opened = false
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()

    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        transferInitializing(dataSpec)
        val rawUri = dataSpec.uri.toString()
        val parsed = rawUri.toHttpUrlOrNull()
            ?: throw HttpDataSource.HttpDataSourceException(
                "Invalid stream URL",
                dataSpec,
                androidx.media3.common.PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )

        val account = accountManager.current()
        val targetHost = parsed.host
        val accountHost = account?.baseUrl?.toHttpUrlOrNull()?.host
        val sameAccountHost = accountHost != null && accountHost.equals(targetHost, ignoreCase = true)

        val user = parsed.username
        val pass = parsed.password
        val cleanUrl = if (user.isNotEmpty() || pass.isNotEmpty()) {
            parsed.newBuilder().username("").password("").build()
        } else {
            parsed
        }

        val stripCredentialsOffHost = okhttp3.Interceptor { chain ->
            val req = chain.request()
            if (req.url.host.equals(targetHost, ignoreCase = true)) {
                chain.proceed(req)
            } else {
                val sanitized = req.url.newBuilder()
                    .removeAllQueryParameters("u")
                    .removeAllQueryParameters("t")
                    .removeAllQueryParameters("s")
                    .removeAllQueryParameters("p")
                    .removeAllQueryParameters("ApiKey")
                    .removeAllQueryParameters("api_key")
                    .removeAllQueryParameters("token")
                    .build()
                chain.proceed(req.newBuilder().url(sanitized).removeHeader("Authorization").build())
            }
        }

        val options = if (sameAccountHost && account != null) {
            HttpOptions(
                host = targetHost,
                allowInsecureTls = account.extras["insecureTls"] == "true",
                extraHeaders = HttpOptions.parseHeaders(account.extras["headers"]),
            )
        } else {
            HttpOptions(host = targetHost)
        }

        val client = (lanHttp.forHost(targetHost)?.newBuilder() ?: baseClient.newBuilder())
            .addNetworkInterceptor(stripCredentialsOffHost)
            .applyHttpOptions(options)
            .build()

        val reqBuilder = Request.Builder().url(cleanUrl)
        if (user.isNotEmpty() || pass.isNotEmpty()) {
            reqBuilder.header("Authorization", Credentials.basic(user, pass))
        }
        dataSpec.httpRequestHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
        if (dataSpec.position != 0L || dataSpec.length != C.LENGTH_UNSET.toLong()) {
            val end = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                (dataSpec.position + dataSpec.length - 1).toString()
            } else {
                ""
            }
            reqBuilder.header("Range", "bytes=${dataSpec.position}-$end")
        }

        val resp = try {
            client.newCall(reqBuilder.build()).execute()
        } catch (io: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                io,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }
        response = resp
        if (!resp.isSuccessful) {
            val headers = resp.headers.toMultimap()
            val bodyBytes = runCatching { resp.body?.bytes() }.getOrNull() ?: ByteArray(0)
            val code = resp.code
            val msg = resp.message
            closeQuietly()
            throw HttpDataSource.InvalidResponseCodeException(code, msg, null, headers, dataSpec, bodyBytes)
        }

        val body = resp.body ?: throw HttpDataSource.HttpDataSourceException(
            "Empty response body",
            dataSpec,
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            HttpDataSource.HttpDataSourceException.TYPE_OPEN,
        )
        stream = body.byteStream()
        val contentLength = body.contentLength()
        bytesRemaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            contentLength >= 0L -> contentLength
            else -> C.LENGTH_UNSET.toLong()
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val toRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(length.toLong(), bytesRemaining).toInt()
        }
        val read = try {
            stream?.read(buffer, offset, toRead) ?: C.RESULT_END_OF_INPUT
        } catch (io: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                io,
                dataSpec!!,
                HttpDataSource.HttpDataSourceException.TYPE_READ,
            )
        }
        if (read == -1) return C.RESULT_END_OF_INPUT
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = response?.request?.url?.toString()?.let(Uri::parse) ?: dataSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        response?.headers?.toMultimap() ?: emptyMap()

    override fun close() {
        dataSpec = null
        closeQuietly()
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun closeQuietly() {
        runCatching { stream?.close() }
        stream = null
        runCatching { response?.close() }
        response = null
    }
}
