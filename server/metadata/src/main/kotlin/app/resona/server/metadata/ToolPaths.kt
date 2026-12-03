package app.resona.server.metadata

/**
 * Where the external tools live. Starts from the environment (`RESONA_FFMPEG_PATH`,
 * `RESONA_YTDLP_PATH`, `RESONA_ARIA2C_PATH`) or the bare command on `PATH`; the server's tool
 * manager points these at copies it installed in the data folder.
 */
object ToolPaths {
    @Volatile var ffmpeg: String = env("RESONA_FFMPEG_PATH") ?: "ffmpeg"
    @Volatile var ytDlp: String = env("RESONA_YTDLP_PATH") ?: "yt-dlp"
    @Volatile var aria2c: String = env("RESONA_ARIA2C_PATH") ?: "aria2c"

    private fun env(name: String) = System.getenv(name)?.trim()?.takeIf { it.isNotEmpty() }
}
