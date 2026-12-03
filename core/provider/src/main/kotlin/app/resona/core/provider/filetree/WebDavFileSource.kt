package app.resona.core.provider.filetree

import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.errorDetail
import app.resona.core.provider.net.HttpOptions
import app.resona.core.provider.net.applyHttpOptions
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Typed failure surfaced by [WebDavFileSource.verifyRoot] so verify maps HTTP errors accurately. */
class WebDavException(val failure: ProviderFailure) : IOException(failure.toString())

/**
 * A [FileSource] over a WebDAV share (Nextcloud/ownCloud, Apache mod_dav, a NAS, rclone serve…).
 *
 * Node ids are collection-relative paths. Basic auth is sent only to the configured host (OkHttp
 * drops it on any cross-host redirect); the playback URL embeds credentials as userinfo so the
 * media player can read the stream without extra plumbing — it lives only in memory for the
 * duration of one playback and is never persisted or logged.
 */
class WebDavFileSource(
    baseUrl: String,
    private val username: String,
    private val password: String,
    private val allowCleartext: Boolean = false,
    allowInsecureTls: Boolean = false,
    extraHeaders: Map<String, String> = emptyMap(),
    httpClient: OkHttpClient? = null,
) : FileSource {

    private val root = baseUrl.trim().trimEnd('/')
    private val rootUrl = root.toHttpUrlOrNull()
    private val host = rootUrl?.host.orEmpty()
    private val basic = if (username.isNotEmpty() || password.isNotEmpty()) {
        Credentials.basic(username, password)
    } else {
        null
    }

    private val stripAuthOffHost = okhttp3.Interceptor { chain ->
        val req = chain.request()
        if (req.url.host.equals(host, ignoreCase = true)) chain.proceed(req)
        else chain.proceed(req.newBuilder().removeHeader("Authorization").build())
    }

    private val http: OkHttpClient = (httpClient?.newBuilder() ?: OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS))
        .addNetworkInterceptor(stripAuthOffHost)
        .applyHttpOptions(
            HttpOptions(
                host = host,
                allowInsecureTls = allowInsecureTls,
                extraHeaders = extraHeaders,
            ),
        )
        .build()

    override val rootId: String = ""

    /** Verify the root collection is reachable and authenticated; throws [WebDavException] on failure. */
    suspend fun verifyRoot(): List<FileNode> = withContext(Dispatchers.IO) {
        propfindStrict("")
    }

    override suspend fun children(nodeId: String): List<FileNode> = withContext(Dispatchers.IO) {
        runCatching { propfindStrict(nodeId) }.getOrDefault(emptyList())
    }

    override fun playbackUri(nodeId: String): String {
        val url = urlFor(nodeId).toHttpUrlOrNull() ?: return urlFor(nodeId)
        if (username.isEmpty() && password.isEmpty()) return url.toString()
        return url.newBuilder().username(username).password(password).build().toString()
    }

    override suspend fun openStream(nodeId: String): InputStream? = openStream(nodeId, null)

    suspend fun openStream(nodeId: String, startOffset: Long? = null): InputStream? = withContext(Dispatchers.IO) {
        val target = urlFor(nodeId)
        if (target.startsWith("http://", ignoreCase = true) && !allowCleartext) return@withContext null
        runCatching {
            val builder = Request.Builder().url(target)
            basic?.let { builder.header("Authorization", it) }
            if (startOffset != null && startOffset > 0) {
                builder.header("Range", "bytes=$startOffset-")
            }
            val resp = http.newCall(builder.build()).execute()
            if (resp.isSuccessful) resp.body?.byteStream() else { resp.close(); null }
        }.getOrNull()
    }

    // --- PROPFIND ---------------------------------------------------------------------------------

    private fun urlFor(path: String): String {
        val clean = path.trim('/')
        return if (clean.isEmpty()) "$root/" else "$root/$clean"
    }

    private fun propfindStrict(path: String): List<FileNode> {
        val parsed = rootUrl ?: throw WebDavException(ProviderFailure.MalformedData("url"))
        if (parsed.scheme == "http" && !allowCleartext) {
            throw WebDavException(ProviderFailure.MalformedData("cleartext"))
        }
        val target = urlFor(path)
        val body = """
            <?xml version="1.0"?>
            <d:propfind xmlns:d="DAV:">
              <d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/><d:getcontenttype/></d:prop>
            </d:propfind>
        """.trimIndent().toRequestBody("application/xml; charset=utf-8".toMediaTypeOrNull())

        val builder = Request.Builder()
            .url(target)
            .method("PROPFIND", body)
            .header("Depth", "1")
        basic?.let { builder.header("Authorization", it) }

        val xml = try {
            http.newCall(builder.build()).execute().use { resp ->
                when (resp.code) {
                    401 -> throw WebDavException(ProviderFailure.AuthenticationRequired)
                    403 -> throw WebDavException(ProviderFailure.Forbidden)
                    404 -> throw WebDavException(ProviderFailure.NotFound)
                    429 -> throw WebDavException(ProviderFailure.RateLimited(null))
                    in 500..599 -> throw WebDavException(ProviderFailure.Unavailable)
                }
                if (!resp.isSuccessful) {
                    throw WebDavException(ProviderFailure.Remote(resp.code, "HTTP ${resp.code}"))
                }
                resp.body?.string().orEmpty()
            }
        } catch (w: WebDavException) {
            throw w
        } catch (io: IOException) {
            throw WebDavException(ProviderFailure.Transport(errorDetail(io)))
        }
        return parseMultistatus(xml, base = path)
    }

    private val responseBlock = Regex("<(?:[a-zA-Z]+:)?response\\b[\\s\\S]*?</(?:[a-zA-Z]+:)?response>")
    private val hrefTag = Regex("<(?:[a-zA-Z]+:)?href>([\\s\\S]*?)</(?:[a-zA-Z]+:)?href>")
    private val lenTag = Regex("<(?:[a-zA-Z]+:)?getcontentlength>(\\d+)</")
    private val typeTag = Regex("<(?:[a-zA-Z]+:)?getcontenttype>([\\s\\S]*?)</")
    private val collectionTag = Regex("<(?:[a-zA-Z]+:)?collection\\s*/?>")

    private fun parseMultistatus(xml: String, base: String): List<FileNode> {
        val basePath = "/" + base.trim('/')
        val rootPath = rootUrl?.encodedPath?.trimEnd('/').orEmpty()
        val out = ArrayList<FileNode>()
        for (block in responseBlock.findAll(xml).map { it.value }) {
            val hrefRaw = hrefTag.find(block)?.groupValues?.get(1)?.trim() ?: continue
            val decoded = runCatching { URLDecoder.decode(hrefRaw, "UTF-8") }.getOrDefault(hrefRaw)
            var rel = decoded
            if (rel.startsWith("http")) rel = rel.toHttpUrlOrNull()?.encodedPath ?: rel
            if (rootPath.isNotEmpty() && rel.startsWith(rootPath)) rel = rel.removePrefix(rootPath)
            rel = "/" + rel.trim('/')
            if (rel.equals(basePath, ignoreCase = true) || rel == "/") continue // the folder itself
            val isDir = collectionTag.containsMatchIn(block)
            val name = rel.trimEnd('/').substringAfterLast('/')
            out += FileNode(
                id = rel.trim('/'),
                name = name,
                isDirectory = isDir,
                sizeBytes = lenTag.find(block)?.groupValues?.get(1)?.toLongOrNull() ?: -1,
                mimeType = typeTag.find(block)?.groupValues?.get(1)?.trim(),
            )
        }
        return out
    }
}
