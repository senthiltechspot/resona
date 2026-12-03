package app.resona.scanner

import app.resona.core.provider.filetree.AUDIO_EXTENSIONS
import app.resona.core.provider.filetree.FileNode
import app.resona.core.provider.filetree.WebDavFileSource
import app.resona.server.shared.ScanRoot
import app.resona.server.shared.ServerTrack
import app.resona.server.shared.TrackKind
import app.resona.server.shared.albumIdOf
import app.resona.server.shared.artistIdOf
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Walks scan roots and builds [ServerTrack]s (canonical scan output). Local roots are read
 * directly; WebDAV roots reuse [WebDavFileSource] (PROPFIND + GET) from `core:provider`.
 */
class Scanner {

    /** Per-track WebDAV sources used to stream during playback. */
    val webDavSources: MutableMap<String, WebDavFileSource> = mutableMapOf()

    fun scanRoots(roots: List<ScanRoot>): List<ServerTrack> =
        roots.flatMap { scanRoot(it) }.distinctBy { it.id }

    fun scanRoot(root: ScanRoot): List<ServerTrack> = when (root) {
        is ScanRoot.Local -> scanLocal(root)
        is ScanRoot.WebDav -> runBlocking { scanWebDav(root) }
    }

    /** Open the track's stream (already positioned at [start] when given). */
    suspend fun openStream(track: ServerTrack, start: Long? = null): InputStream? = when (track.kind) {
        TrackKind.LOCAL -> withContext(Dispatchers.IO) {
            val ch = FileChannel.open(File(track.path).toPath(), StandardOpenOption.READ)
            if (start != null && start > 0) ch.position(start)
            Channels.newInputStream(ch)
        }
        TrackKind.WEBDAV -> webDavSources[track.id]?.openStream(track.webDavNodeId ?: track.path, start)
    }

    // --- local ----------------------------------------------------------------------------------

    private fun scanLocal(root: ScanRoot.Local): List<ServerTrack> {
        val dir = root.path
        if (!dir.exists()) return emptyList()
        if (dir.isFile) {
            if (!isAudioFile(dir.name)) return emptyList()
            return parseLocalFile(dir)?.let { listOf(it) } ?: emptyList()
        }
        val out = mutableListOf<ServerTrack>()
        Files.walk(dir.toPath(), 12).use { stream ->
            stream.forEach { path ->
                if (Files.isRegularFile(path) && isAudioFile(path.fileName?.toString().orEmpty())) {
                    parseLocalFile(path.toFile())?.let(out::add)
                }
            }
        }
        return out
    }

    private fun parseLocalFile(file: File): ServerTrack? {
        val ext = file.extension.lowercase()
        // MP4 metadata can sit after the media data; seek for it instead of reading the head only.
        val mp4 = if (ext in MP4_EXTENSIONS) Mp4Parser().parseFile(file) else null
        val tags = if (mp4 != null) withDefaults(mp4, file.name, ext) else FileInputStream(file).use { parseTags(it, file.name, file.length()) }
        return toTrack(TrackKind.LOCAL, file.absolutePath, tags, file.length())
    }

    private fun parseTags(input: InputStream, name: String, sizeBytes: Long): AudioTags {
        val ext = File(name).extension.lowercase()
        val parsed = when (ext) {
            "mp3" -> Mp3Parser().parse(input, sizeBytes)
            in MP4_EXTENSIONS -> Mp4Parser().parse(input, sizeBytes)
            "flac" -> FlacParser().parse(input, sizeBytes)
            "ogg", "oga", "opus" -> OggParser().parse(input, sizeBytes)
            else -> null
        }
        return withDefaults(parsed, name, ext)
    }

    /** Fills gaps from the filename and the extension's mime type. */
    private fun withDefaults(tags: AudioTags?, name: String, ext: String): AudioTags {
        val fallback = FilenameFallback.tagsFor(name)
        val parsed = tags ?: fallback
        return AudioTags(
            title = parsed.title ?: fallback.title, artist = parsed.artist ?: fallback.artist, albumArtist = parsed.albumArtist,
            album = parsed.album, trackNumber = parsed.trackNumber, discNumber = parsed.discNumber,
            year = parsed.year, durationMs = parsed.durationMs, codec = parsed.codec,
            mimeType = parsed.mimeType ?: MIME_BY_EXT[ext],
            coverArt = parsed.coverArt, coverArtMime = parsed.coverArtMime,
        )
    }

    private fun toTrack(
        kind: TrackKind, path: String, tags: AudioTags, sizeBytes: Long, webDavNodeId: String? = null,
    ): ServerTrack {
        val artistName = tags.displayArtist
        val albumTitle = tags.album
        return ServerTrack(
            id = if (kind == TrackKind.WEBDAV) "track:webdav:$path" else "track:local:$path",
            path = path,
            kind = kind,
            artistId = artistIdOf(artistName),
            artistName = artistName,
            albumId = albumTitle?.let { albumIdOf(it, tags.albumArtist ?: artistName) },
            albumTitle = albumTitle,
            title = tags.title ?: FilenameFallback.titleFromPath(path),
            durationMs = tags.durationMs ?: 0,
            mimeType = tags.mimeType ?: MIME_BY_EXT[File(path).extension.lowercase()],
            sizeBytes = sizeBytes,
            codec = tags.codec,
            year = tags.year,
            addedAtMs = System.currentTimeMillis(),
            coverArt = tags.coverArt,
            coverArtMime = tags.coverArtMime,
            webDavNodeId = webDavNodeId,
        )
    }

    // --- webdav ----------------------------------------------------------------------------------

    private suspend fun scanWebDav(root: ScanRoot.WebDav): List<ServerTrack> {
        val source = WebDavFileSource(root.url, root.username.orEmpty(), root.password.orEmpty())
        val out = mutableListOf<ServerTrack>()
        walkWebDav(source, "") { node ->
            if (!isAudioFile(node.name)) return@walkWebDav
            val tags = source.openStream(node.id)?.use { ins ->
                parseTags(ins, node.name, node.sizeBytes.takeIf { s -> s > 0 } ?: 0)
            } ?: FilenameFallback.tagsFor(node.name)
            val track = toTrack(TrackKind.WEBDAV, "${root.url.trimEnd('/')}/${node.id}", tags, node.sizeBytes, webDavNodeId = node.id)
            out += track
            webDavSources[track.id] = source
        }
        return out
    }

    private suspend fun walkWebDav(
        source: WebDavFileSource, nodeId: String, on: suspend (FileNode) -> Unit,
    ) {
        runCatching { source.children(nodeId) }.getOrDefault(emptyList()).forEach { node ->
            if (node.isDirectory) {
                walkWebDav(source, node.id, on)
            } else {
                on(node)
            }
        }
    }

    // --- misc ------------------------------------------------------------------------------------

    private fun isAudioFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in AUDIO_EXTENSIONS || ext in VIDEO_EXTENSIONS
    }

    private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "mkv")
    private val MP4_EXTENSIONS = setOf("m4a", "m4b", "mp4", "alac")

    private val MIME_BY_EXT = mapOf(
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4", "m4b" to "audio/mp4", "mp4" to "video/mp4", "alac" to "audio/mp4",
        "webm" to "video/webm", "mkv" to "video/x-matroska",
        "aac" to "audio/aac", "flac" to "audio/flac", "wav" to "audio/wav",
        "ogg" to "audio/ogg", "oga" to "audio/ogg", "opus" to "audio/ogg",
        "aiff" to "audio/aiff", "aif" to "audio/aiff",
        "wma" to "audio/x-ms-wma", "ape" to "audio/x-ape", "wv" to "audio/x-wavpack",
        "mpc" to "audio/x-mpc", "dsf" to "audio/dsf", "dff" to "audio/dff",
    )
}
