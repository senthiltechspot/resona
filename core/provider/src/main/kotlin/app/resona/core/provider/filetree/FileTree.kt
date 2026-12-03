package app.resona.core.provider.filetree

import java.io.InputStream

/** One entry in a browsable file store (local folder, WebDAV share, cloud drive…). */
data class FileNode(
    /** Opaque, stable id the [FileSource] can resolve back to this node. */
    val id: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = -1,
    val mimeType: String? = null,
    /** Last-modified epoch millis, when the store reports it — used to detect changes on re-scan. */
    val modifiedAtMs: Long = 0,
)

/**
 * A tree of files Resona can walk. One implementation per transport (SAF folder, WebDAV, SMB,
 * Google Drive…); [FileTreeLibraryProvider] turns any of them into a music library.
 */
interface FileSource {
    val rootId: String

    /** Immediate children of [nodeId]. */
    suspend fun children(nodeId: String): List<FileNode>

    /** A URI the player can open directly (content://, file://, or an authenticated https URL). */
    fun playbackUri(nodeId: String): String?

    /** Open the file's bytes for tag reading. Callers close the stream. */
    suspend fun openStream(nodeId: String): InputStream?
}

/** Tags pulled from one audio file. All fields best-effort. */
data class AudioTags(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val durationMs: Long? = null,
    val musicBrainzTrackId: String? = null,
)

/** Reads [AudioTags] from a file. Platform-specific (Android's MediaMetadataRetriever, JAudioTagger…). */
interface TagReader {
    suspend fun read(source: FileSource, node: FileNode): AudioTags?
}

/** No tag reading — [FileTreeLibraryProvider] then infers artist/album/title from the folder path. */
object NoTagReader : TagReader {
    override suspend fun read(source: FileSource, node: FileNode): AudioTags? = null
}

/** File extensions [FileTreeLibraryProvider] treats as audio. */
val AUDIO_EXTENSIONS: Set<String> = setOf(
    "mp3", "flac", "ogg", "oga", "opus", "m4a", "m4b", "aac", "wav", "wma", "aiff", "aif",
    "ape", "wv", "mpc", "alac", "dsf", "dff",
)
