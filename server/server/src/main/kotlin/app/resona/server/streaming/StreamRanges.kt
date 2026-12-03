package app.resona.server.streaming

data class ByteRange(val start: Long, val endInclusive: Long)

/**
 * Parses an `HTTP Range: bytes=...` header against [total] size. Returns null for absent or
 * unsatisfiable ranges. Supports `bytes=start-end`, `bytes=start-`, `bytes=-suffix`.
 */
fun parseRangeHeader(header: String?, total: Long): ByteRange? {
    if (header == null || total <= 0) return null
    val match = Regex("bytes=(\\d*)-(\\d*)", RegexOption.IGNORE_CASE).matchEntire(header.trim()) ?: return null
    val startStr = match.groupValues[1]
    val endStr = match.groupValues[2]
    if (startStr.isEmpty() && endStr.isEmpty()) return null
    if (startStr.isEmpty()) {
        val n = endStr.toLongOrNull() ?: return null
        if (n <= 0) return null
        return ByteRange(start = maxOf(0L, total - n), endInclusive = total - 1)
    }
    val start = startStr.toLongOrNull() ?: return null
    if (start >= total) return null
    if (endStr.isEmpty()) return ByteRange(start, total - 1)
    val end = endStr.toLongOrNull() ?: return null
    if (end < start) return ByteRange(start, total - 1)
    return ByteRange(start, minOf(end, total - 1))
}
