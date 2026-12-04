package app.resona.artwork

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest

/** Account/server/artwork identity, never rotating authentication. Other URLs keep Coil defaults. */
fun artworkCacheKey(url: String): String? {
    val parsed = url.toHttpUrlOrNull() ?: return null
    val path = parsed.encodedPath
    val leaf = parsed.pathSegments.lastOrNull()?.removeSuffix(".view")
    val identityParts: List<String> = when {
        leaf == "getCoverArt" -> {
            val id = parsed.queryParameter("id") ?: return null
            listOf(
                parsed.scheme, parsed.host, parsed.port.toString(), path,
                parsed.queryParameter("u").orEmpty(), id, parsed.queryParameter("size").orEmpty(),
            )
        }
        path.endsWith("/api/thumbnails") -> {
            val id = parsed.queryParameter("trackId") ?: return null
            listOf(parsed.scheme, parsed.host, parsed.port.toString(), path, id, parsed.queryParameter("size").orEmpty())
        }
        path.endsWith("/api/library/album-cover") -> {
            val id = parsed.queryParameter("albumId") ?: return null
            listOf(parsed.scheme, parsed.host, parsed.port.toString(), path, id, parsed.queryParameter("size").orEmpty())
        }
        else -> return null
    }
    val identity = identityParts.joinToString("") { "${it.length}:$it" }
    return "artwork-v1-" + MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
