package app.resona.server.media

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/**
 * Small copies of artwork for lists and grids. Embedded covers are often 1–3 MB; a grid of them
 * is what made the player slow. Copies are JPEGs at most `size` px on the long side, kept in an
 * LRU of [maxBytes] in memory, so each is made once per server run.
 */
class ArtworkSizes(private val maxBytes: Long = 64L * 1024 * 1024) {

    private val cache = object : LinkedHashMap<String, ByteArray>(256, 0.75f, true) {}
    private var bytes = 0L

    /** A JPEG of [blob] at most [size] px wide/high, or the original when it is already small or unreadable. */
    fun resized(key: String, blob: ByteArray, mime: String, size: Int): Pair<ByteArray, String> {
        val cacheKey = "$key|${blob.size}|$size"
        synchronized(cache) { cache[cacheKey]?.let { return it to "image/jpeg" } }
        val out = scale(blob, size) ?: return blob to mime
        synchronized(cache) {
            cache.put(cacheKey, out)?.let { bytes -= it.size }
            bytes += out.size
            val it = cache.entries.iterator()
            while (bytes > maxBytes && it.hasNext()) { bytes -= it.next().value.size; it.remove() }
        }
        return out to "image/jpeg"
    }

    private fun scale(blob: ByteArray, size: Int): ByteArray? = runCatching {
        val src = ImageIO.read(blob.inputStream()) ?: return null
        val longSide = maxOf(src.width, src.height)
        if (longSide <= size && blob.size < 150_000) return null // already small enough
        val ratio = minOf(1.0, size.toDouble() / longSide)
        val w = maxOf(1, (src.width * ratio).toInt())
        val h = maxOf(1, (src.height * ratio).toInt())
        val dst = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = dst.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.drawImage(src, 0, 0, w, h, java.awt.Color.BLACK, null)
        g.dispose()
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val buf = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(buf).use { ios ->
            writer.output = ios
            val param = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.85f }
            writer.write(null, IIOImage(dst, null, null), param)
            writer.dispose()
        }
        buf.toByteArray()
    }.getOrNull()
}
