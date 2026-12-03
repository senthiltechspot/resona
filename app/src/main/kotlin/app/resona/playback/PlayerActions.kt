package app.resona.playback

import app.resona.core.data.LibraryTrackRow

/** Remote identity also works for unsynced search/album/playlist tracks. Never use a stream URL. */
fun resolveActionTrack(
    rows: List<LibraryTrackRow>,
    accountId: String,
    recordingId: String?,
    remoteId: String?,
    title: String,
    artist: String?,
    album: String?,
    durationMs: Long,
): LibraryTrackRow? {
    rows.firstOrNull { it.accountId == accountId && it.recordingId == recordingId }?.let { return it }
    if (remoteId.isNullOrBlank()) return null
    rows.firstOrNull { it.accountId == accountId && it.remoteId == remoteId }?.let { return it }
    return LibraryTrackRow(
        recordingId = recordingId?.takeIf { it.isNotBlank() } ?: "src:$accountId:$remoteId",
        title = title, durationMs = durationMs, artistName = artist, albumTitle = album,
        remoteId = remoteId, accountId = accountId,
    )
}
