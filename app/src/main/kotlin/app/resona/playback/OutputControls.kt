package app.resona.playback

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.cast.MediaRouteButtonFactory
import androidx.mediarouter.app.MediaRouteButton
import androidx.mediarouter.app.SystemOutputSwitcherDialogController
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import app.resona.R

/** Android owns routing and connected-device lifetime; no communication-audio overrides. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun OutputControls() {
    val context = LocalContext.current
    val router = remember { MediaRouter.getInstance(context) }
    var routeName by remember { mutableStateOf(router.selectedRoute.name) }
    var onDefaultRoute by remember { mutableStateOf(router.selectedRoute.isDefault) }
    // The system names its built-in route "Phone" even on some TVs.
    val isTv = app.resona.rememberIsTelevision()
    var showFallback by remember { mutableStateOf(false) }
    var castUnavailable by remember { mutableStateOf(false) }
    DisposableEffect(router) {
        val callback = object : MediaRouter.Callback() {
            override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo) {
                routeName = route.name; onDefaultRoute = route.isDefault
            }
            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
                routeName = router.selectedRoute.name; onDefaultRoute = router.selectedRoute.isDefault
            }
        }
        router.addCallback(MediaRouteSelector.EMPTY, callback, MediaRouter.CALLBACK_FLAG_UNFILTERED_EVENTS)
        onDispose { router.removeCallback(callback) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        // Start-aligned, so it reads as "where this plays" at the edge of the bar, not a centred button.
        TextButton(onClick = {
            if (!SystemOutputSwitcherDialogController.showDialog(context)) showFallback = true
        }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
            Icon(Icons.Default.Speaker, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.audio_output, if (isTv && onDefaultRoute) stringResource(R.string.output_this_tv) else routeName), Modifier.padding(start = 8.dp).weight(1f), maxLines = 1,
                style = MaterialTheme.typography.labelLarge,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        val castDesc = stringResource(R.string.cast_devices)
        if (castUnavailable) IconButton(onClick = { showFallback = true }) {
            Icon(Icons.Default.Cast, contentDescription = castDesc)
        } else AndroidView(
            modifier = Modifier.size(48.dp).semantics { contentDescription = castDesc },
            factory = { viewContext ->
                // The player is always dark: a dark-themed context gives the cast glyph a light tint.
                MediaRouteButton(android.view.ContextThemeWrapper(viewContext, androidx.appcompat.R.style.Theme_AppCompat)).apply {
                    contentDescription = castDesc
                    setAlwaysVisible(true)
                    val future = MediaRouteButtonFactory.setUpMediaRouteButton(viewContext, this)
                    future.addListener({
                        try { future.get() } catch (_: Exception) { castUnavailable = true }
                    }, androidx.core.content.ContextCompat.getMainExecutor(viewContext))
                }
            },
        )
    }
    if (showFallback) AlertDialog(
        onDismissRequest = { showFallback = false },
        title = { Text(stringResource(R.string.cast_devices)) },
        text = { Text(stringResource(if (castUnavailable) R.string.cast_unavailable else R.string.output_system_help)) },
        confirmButton = {
            TextButton(onClick = {
                showFallback = false
                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }) { Text(stringResource(R.string.output_bluetooth_settings)) }
        },
        dismissButton = { TextButton(onClick = { showFallback = false }) {
            Text(stringResource(R.string.action_close))
        } },
    )
}
