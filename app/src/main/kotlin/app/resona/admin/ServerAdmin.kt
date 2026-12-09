package app.resona.admin

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resona.remoteFriendly
import app.resona.rememberRemoteTextField
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.resona.R
import app.resona.server.ImportJob
import app.resona.server.ResonaServerClient
import app.resona.server.ResonaServerHttpException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The server's own error text (it sends `{"error": "..."}`), never a URL or credential. */
private fun Throwable.adminMessage(): String {
    val body = (this as? ResonaServerHttpException)?.message.orEmpty()
    val fromServer = Regex("\"error\"\\s*:\\s*\"([^\"]{1,200})\"").find(body)?.groupValues?.get(1)
    return fromServer ?: when (this) {
        is ResonaServerHttpException -> "HTTP $status"
        is java.io.IOException -> "network error"
        else -> javaClass.simpleName
    }
}

/**
 * Library tools for a Resona Server admin, full screen: upload files from the phone, import from a
 * link, follow imports, and rescan. [onLibraryChanged] runs after anything that adds music so the
 * app syncs it in.
 */
@Composable
fun ManageLibraryScreen(client: ResonaServerClient, onClose: () -> Unit, onLibraryChanged: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BackHandler(onBack = onClose)
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_close)) }
                    Text(stringResource(R.string.admin_manage_library), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    UploadCard(client, onLibraryChanged)
                    ImportCard(client, onLibraryChanged)
                    RescanCard(client, onLibraryChanged)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun AdminCard(title: String, help: String?, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (help != null) Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
private fun UploadCard(client: ResonaServerClient, onLibraryChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var busy by remember { mutableStateOf(false) }
    val uploadingFmt = stringResource(R.string.admin_uploading)
    val doneFmt = stringResource(R.string.admin_uploaded)
    val failedFmt = stringResource(R.string.admin_upload_failed)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            var ok = 0
            val errors = mutableListOf<String>()
            uris.forEachIndexed { i, uri ->
                val (name, size) = withContext(Dispatchers.IO) { nameAndSize(context, uri) }
                status = uploadingFmt.format(i + 1, uris.size, name)
                progress = 0f
                runCatching {
                    client.upload(name, size, context.contentResolver.getType(uri), open = {
                        context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("unreadable")
                    }) { sent -> if (size > 0) progress = (sent.toFloat() / size).coerceIn(0f, 1f) }
                }.onSuccess { ok++ }.onFailure { errors += failedFmt.format(name, it.adminMessage()) }
            }
            progress = null
            busy = false
            status = (listOf(doneFmt.format(ok, uris.size)) + errors).joinToString("\n")
            if (ok > 0) onLibraryChanged()
        }
    }
    AdminCard(stringResource(R.string.admin_upload_files), stringResource(R.string.admin_upload_help)) {
        Button(onClick = { picker.launch(arrayOf("audio/*", "video/*")) }, enabled = !busy) {
            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.admin_choose_files))
        }
        progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

private fun nameAndSize(context: android.content.Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "upload"
    var size = -1L
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
    }
    return name to size
}

@Composable
private fun ImportCard(client: ResonaServerClient, onLibraryChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var video by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(true) }
    var jobs by remember { mutableStateOf<List<ImportJob>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var starting by remember { mutableStateOf(false) }
    // Follow imports while any is running; a finished one means new music to sync.
    LaunchedEffect(Unit) {
        var activeBefore = emptySet<String>()
        while (true) {
            runCatching { client.imports() }.getOrNull()?.let { state ->
                enabled = state.enabled
                jobs = state.jobs
                val activeNow = state.jobs.filter { it.active }.map { it.id }.toSet()
                if (state.jobs.any { it.id in activeBefore && it.state == "done" }) onLibraryChanged()
                activeBefore = activeNow
            }
            delay(if (jobs.any { it.active }) 2_000 else 10_000)
        }
    }
    AdminCard(stringResource(R.string.admin_import_link), stringResource(R.string.admin_import_help)) {
        if (!enabled) {
            Text(stringResource(R.string.admin_import_off), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        val linkRemote = rememberRemoteTextField()
        OutlinedTextField(
            value = link,
            onValueChange = { link = it; error = null },
            label = { Text(stringResource(R.string.admin_import_hint)) },
            singleLine = true,
            enabled = enabled,
            readOnly = linkRemote.readOnly,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth().remoteFriendly(linkRemote),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = !video, onClick = { video = false }, label = { Text(stringResource(R.string.mode_music)) })
            FilterChip(selected = video, onClick = { video = true }, label = { Text(stringResource(R.string.mode_video)) })
            Spacer(Modifier.weight(1f))
            Button(
                enabled = enabled && link.isNotBlank() && !starting,
                onClick = {
                    starting = true
                    scope.launch {
                        runCatching { client.importLink(link.trim(), if (video) "video" else "audio") }
                            .onSuccess { job -> link = ""; if (job != null) jobs = listOf(job) + jobs.filter { it.id != job.id } }
                            .onFailure { error = it.adminMessage() }
                        starting = false
                    }
                },
            ) {
                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.admin_import_start))
            }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (jobs.isNotEmpty()) {
            Text(stringResource(R.string.admin_imports_recent), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
            // Keyed by job, so a new import or a poll never restarts the other rows' bars.
            jobs.take(8).forEach { job -> androidx.compose.runtime.key(job.id) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(job.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        val line = listOfNotNull(job.state.replaceFirstChar { it.uppercase() }, job.detail ?: job.message).joinToString(" · ")
                        Text(line, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                            color = if (job.state == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (job.active) {
                            // Once a job has reported progress the bar stays determinate and only
                            // moves forward, gliding between polls instead of jumping.
                            var shown by remember { mutableStateOf<Float?>(null) }
                            job.progress?.toFloat()?.let { p -> shown = maxOf(shown ?: 0f, p) }
                            val target = shown
                            if (target != null) {
                                val animated by androidx.compose.animation.core.animateFloatAsState(target, label = "import")
                                LinearProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                            } else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                    }
                    IconButton(onClick = {
                        scope.launch { runCatching { client.removeImport(job.id) }; jobs = jobs.filter { it.id != job.id || job.active } }
                    }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(if (job.active) R.string.action_cancel else R.string.admin_import_clear))
                    }
                }
            } }
        }
    }
}

@Composable
private fun RescanCard(client: ResonaServerClient, onLibraryChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val doneFmt = stringResource(R.string.admin_rescan_done)
    val busyText = stringResource(R.string.admin_rescan_running)
    AdminCard(stringResource(R.string.admin_rescan), stringResource(R.string.admin_rescan_help)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(enabled = !running, onClick = {
                running = true
                scope.launch {
                    status = runCatching { client.rescan() }.fold(
                        onSuccess = { n -> onLibraryChanged(); doneFmt.format(n ?: 0) },
                        onFailure = { if ((it as? ResonaServerHttpException)?.status == 409) busyText else it.adminMessage() },
                    )
                    running = false
                }
            }) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.admin_rescan))
            }
            if (running) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/**
 * Edit a track's title, artist, album and year on the server. Edits apply everywhere (web player,
 * every app) after the next sync, survive rescans, and never touch the file; "Restore" drops them.
 */
@Composable
fun EditDetailsDialog(client: ResonaServerClient, trackId: String, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var edited by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(trackId) {
        runCatching { client.trackDetails(trackId) }
            .onSuccess { d ->
                if (d != null) { title = d.title; artist = d.artistName; album = d.albumTitle; year = d.year?.toString().orEmpty(); edited = d.edited }
                loaded = true
            }
            .onFailure { error = it.adminMessage(); loaded = true }
    }
    val yearError = stringResource(R.string.admin_details_year_error)
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.admin_edit_details)) },
        text = {
            if (!loaded) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.admin_details_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val titleRemote = rememberRemoteTextField()
                    OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.admin_details_title)) }, singleLine = true, readOnly = titleRemote.readOnly, modifier = Modifier.fillMaxWidth().remoteFriendly(titleRemote))
                    val artistRemote = rememberRemoteTextField()
                    OutlinedTextField(artist, { artist = it }, label = { Text(stringResource(R.string.admin_details_artist)) }, singleLine = true, readOnly = artistRemote.readOnly, modifier = Modifier.fillMaxWidth().remoteFriendly(artistRemote))
                    val albumRemote = rememberRemoteTextField()
                    OutlinedTextField(album, { album = it }, label = { Text(stringResource(R.string.admin_details_album)) }, singleLine = true, readOnly = albumRemote.readOnly, modifier = Modifier.fillMaxWidth().remoteFriendly(albumRemote))
                    val yearRemote = rememberRemoteTextField()
                    OutlinedTextField(
                        year, { year = it.filter(Char::isDigit).take(4) },
                        label = { Text(stringResource(R.string.admin_details_year)) }, singleLine = true,
                        readOnly = yearRemote.readOnly, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth().remoteFriendly(yearRemote),
                    )
                    if (edited) {
                        TextButton(enabled = !saving, onClick = {
                            saving = true
                            scope.launch {
                                runCatching { client.restoreTrackDetails(trackId) }
                                    .onSuccess { onSaved(); onDismiss() }
                                    .onFailure { error = it.adminMessage() }
                                saving = false
                            }
                        }) { Text(stringResource(R.string.admin_details_restore)) }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = {
            Button(enabled = loaded && title.isNotBlank() && !saving, onClick = {
                val y = year.toIntOrNull()
                if (year.isNotEmpty() && (y == null || y !in 1000..2999)) { error = yearError; return@Button }
                saving = true
                scope.launch {
                    runCatching { client.saveTrackDetails(trackId, title.trim(), artist.trim(), album.trim(), y) }
                        .onSuccess { onSaved(); onDismiss() }
                        .onFailure { error = it.adminMessage() }
                    saving = false
                }
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
