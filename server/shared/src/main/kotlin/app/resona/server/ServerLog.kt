package app.resona.server

/** Minimal structured logger for the server (stdout; no third-party logging deps). */
class ServerLog(private val tag: String) {
    fun info(message: String) = println("[$tag] $message")
    fun warn(message: String) = println("[$tag] WARN $message")
}
