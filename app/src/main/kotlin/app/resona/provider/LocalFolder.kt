package app.resona.provider

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import app.resona.core.model.ProviderAccountId
import app.resona.core.model.ProviderId
import app.resona.core.provider.Capability
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.catalog.AccountBlueprint
import app.resona.core.provider.catalog.AuthModel
import app.resona.core.provider.catalog.ProviderAccount
import app.resona.core.provider.catalog.ProviderDescriptor
import app.resona.core.provider.catalog.ProviderFactory
import app.resona.core.provider.catalog.ProviderKind
import app.resona.core.provider.catalog.VerifiedAccount
import app.resona.core.provider.filetree.AudioTags
import app.resona.core.provider.filetree.FileNode
import app.resona.core.provider.filetree.FileSource
import app.resona.core.provider.filetree.FileTreeLibraryProvider
import app.resona.core.provider.filetree.TagReader
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A [FileSource] over a Storage Access Framework tree the user granted persistable access to. */
class SafFileSource(
    private val context: Context,
    private val treeUri: Uri,
) : FileSource {

    override val rootId: String = DocumentsContract.getTreeDocumentId(treeUri)

    override suspend fun children(nodeId: String): List<FileNode> = withContext(Dispatchers.IO) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, nodeId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val out = ArrayList<FileNode>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                val idCol = 0; val nameCol = 1; val mimeCol = 2; val sizeCol = 3; val modCol = 4
                while (c.moveToNext()) {
                    val mime = c.getString(mimeCol)
                    out += FileNode(
                        id = c.getString(idCol),
                        name = c.getString(nameCol) ?: "",
                        isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                        sizeBytes = if (c.isNull(sizeCol)) -1 else c.getLong(sizeCol),
                        mimeType = mime,
                        modifiedAtMs = if (c.isNull(modCol)) 0 else c.getLong(modCol),
                    )
                }
            }
        }
        out
    }

    override fun playbackUri(nodeId: String): String =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, nodeId).toString()

    override suspend fun openStream(nodeId: String): InputStream? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(Uri.parse(playbackUri(nodeId)))
        }.getOrNull()
    }
}

/** Reads tags with the platform extractor — fast for local content:// files, no external library. */
class MediaRetrieverTagReader(private val context: Context) : TagReader {
    override suspend fun read(source: FileSource, node: FileNode): AudioTags? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(source.playbackUri(node.id))
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            fun key(k: Int) = mmr.extractMetadata(k)?.trim()?.ifBlank { null }
            AudioTags(
                title = key(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = key(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = key(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                albumArtist = key(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                trackNumber = key(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                    ?.substringBefore('/')?.trim()?.toIntOrNull(),
                discNumber = key(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)
                    ?.substringBefore('/')?.trim()?.toIntOrNull(),
                year = key(MediaMetadataRetriever.METADATA_KEY_YEAR)?.take(4)?.toIntOrNull()
                    ?: key(MediaMetadataRetriever.METADATA_KEY_DATE)?.take(4)?.toIntOrNull(),
                durationMs = key(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull(),
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }
}

/** Catalog entry: a folder on this device (or an SD card / USB drive) chosen with the file picker. */
class LocalFolderProviderFactory(private val context: Context) : ProviderFactory {
    override val descriptor = ProviderDescriptor(
        id = ProviderId("localfolder"),
        displayName = "Folder on this device",
        kind = ProviderKind.FileStore,
        auth = AuthModel.LocalFolder,
        tagline = "Music files in a folder you pick — phone storage, SD card or USB",
        declaredCapabilities = ProviderCapabilities(
            browse = Capability.Supported,
            search = Capability.Supported,
            downloads = Capability.Supported,
        ),
    )

    override fun create(account: ProviderAccount, secret: String?): MusicProvider {
        val treeUri = Uri.parse(account.extras["treeUri"] ?: account.baseUrl.orEmpty())
        return FileTreeLibraryProvider(
            source = SafFileSource(context, treeUri),
            tagReader = MediaRetrieverTagReader(context),
            accountId = ProviderAccountId(account.id),
            displayName = account.displayName,
            id = ProviderId("localfolder"),
        )
    }

    override suspend fun verify(blueprint: AccountBlueprint): ProviderResult<VerifiedAccount> {
        val treeUriStr = blueprint.extras["treeUri"] ?: blueprint.baseUrl
            ?: return ProviderResult.Failure(ProviderFailure.MalformedData("treeUri"))
        val treeUri = runCatching { Uri.parse(treeUriStr) }.getOrNull()
            ?: return ProviderResult.Failure(ProviderFailure.MalformedData("treeUri"))
        // Persist the grant so playback works after a restart.
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val source = SafFileSource(context, treeUri)
        val name = runCatching {
            DocumentsContract.getTreeDocumentId(treeUri).substringAfterLast('/').substringAfterLast(':')
        }.getOrNull()?.ifBlank { "Local folder" } ?: "Local folder"
        // A quick sanity walk of the top level so an empty / unreadable pick fails fast.
        val hasContent = runCatching { source.children(source.rootId).isNotEmpty() }.getOrDefault(false)
        if (!hasContent) return ProviderResult.Failure(ProviderFailure.NotFound)
        return ProviderResult.Success(
            VerifiedAccount(
                displayName = name,
                baseUrl = treeUriStr,
                extras = mapOf("treeUri" to treeUriStr),
            ),
        )
    }
}
