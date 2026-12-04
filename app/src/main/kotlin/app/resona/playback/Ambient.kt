package app.resona.playback

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * The Now Playing backdrop: the colours of what's on screen (the video's current frame, or the
 * cover), stretched over the whole screen and softened, then darkened towards the bottom so the
 * controls stay readable. A new frame fades in over the last, like a TV's ambient light.
 *
 * [source] is a tiny bitmap (a few dozen pixels); scaling it up with filtering already blurs it,
 * and Android 12+ blurs it further.
 */
@Composable
fun AmbientBackdrop(source: ImageBitmap?, background: Color, modifier: Modifier = Modifier) {
    // A full-screen blur redrawn on every crossfade keeps the GPU busy; TVs and low-memory phones
    // share that GPU with the video and the remote's focus animations, so they skip the blur (the
    // tiny bitmap, scaled up, is already soft).
    val lite = rememberLiteEffects()
    Box(modifier.fillMaxSize().background(background)) {
        Crossfade(targetState = source, animationSpec = tween(if (lite) 400 else 700), label = "ambient") { bitmap ->
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize()
                        .then(if (!lite && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(48.dp) else Modifier)
                        .alpha(0.55f),
                )
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to background.copy(alpha = 0.25f),
                    0.45f to background.copy(alpha = 0.55f),
                    1f to background.copy(alpha = 0.92f),
                ),
            ),
        )
    }
}

/** A cover image shrunk to a few pixels, for [AmbientBackdrop]; null while loading or without one. */
@Composable
fun rememberArtworkAmbient(url: String?): ImageBitmap? {
    val context = LocalContext.current
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        if (url == null) return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(url).size(AMBIENT_W, AMBIENT_W).allowHardware(false).build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@LaunchedEffect
        val drawable = result.drawable
        bitmap = runCatching {
            val b = (drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                ?: Bitmap.createBitmap(AMBIENT_W, AMBIENT_W, Bitmap.Config.ARGB_8888).also {
                    val c = android.graphics.Canvas(it)
                    drawable.setBounds(0, 0, AMBIENT_W, AMBIENT_W)
                    drawable.draw(c)
                }
            Bitmap.createScaledBitmap(b, AMBIENT_W, AMBIENT_W, true).asImageBitmap()
        }.getOrNull()
    }
    return bitmap
}

/**
 * Copies the video's current frame from [view]'s surface a few times a second while it plays (and
 * once when paused), shrunk to a few pixels, and hands it to [onFrame]. Nothing is kept or sent
 * anywhere; it only feeds [AmbientBackdrop].
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoFrameSampler(view: PlayerView?, player: Player, onFrame: (ImageBitmap) -> Unit) {
    // Copying frames off the video surface competes with the decoder: never on TVs and low-memory
    // devices (the cover glows instead), and only about once a second elsewhere.
    if (rememberLiteEffects()) return
    LaunchedEffect(view, player) {
        val surface = view?.videoSurfaceView as? SurfaceView ?: return@LaunchedEffect
        val handler = Handler(Looper.getMainLooper())
        var sampledWhilePaused = false
        while (true) {
            delay(if (player.isPlaying) 1_000L else 600L)
            if (!player.isPlaying && sampledWhilePaused) continue
            if (!surface.holder.surface.isValid || surface.width == 0) continue
            val frame = Bitmap.createBitmap(AMBIENT_W, AMBIENT_H, Bitmap.Config.ARGB_8888)
            val ok = suspendCancellableCoroutine { cont ->
                runCatching {
                    PixelCopy.request(surface, frame, { result -> if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS) }, handler)
                }.onFailure { if (cont.isActive) cont.resume(false) }
            }
            if (ok && !isBlack(frame)) {
                onFrame(frame.asImageBitmap())
                sampledWhilePaused = !player.isPlaying
            }
        }
    }
}

/** A frame before the first picture arrives is all black; keep the last glow rather than go dark. */
private fun isBlack(b: Bitmap): Boolean {
    for (x in 0 until b.width step 4) for (y in 0 until b.height step 3) {
        val p = b.getPixel(x, y)
        if ((p shr 16 and 0xff) + (p shr 8 and 0xff) + (p and 0xff) > 24) return false
    }
    return true
}

/**
 * True on TVs and low-memory devices, where the GPU is shared with video decoding and every frame
 * of focus animation counts: heavy effects (live video glow, full-screen blur) are left out.
 */
@Composable
fun rememberLiteEffects(): Boolean {
    val context = LocalContext.current
    return remember(context) { liteEffects(context) }
}

fun liteEffects(context: android.content.Context): Boolean {
    val uiMode = context.getSystemService(android.app.UiModeManager::class.java)?.currentModeType
    if (uiMode == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
    ) return true
    val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return false
    if (am.isLowRamDevice) return true
    val info = android.app.ActivityManager.MemoryInfo().also(am::getMemoryInfo)
    return info.totalMem in 1 until 3L * 1024 * 1024 * 1024
}

private const val AMBIENT_W = 32
private const val AMBIENT_H = 18
