package app.resona.pairing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.resona.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// ------------------------------------------------------------------------------------------------
// TV: "Sign in with your phone"
// ------------------------------------------------------------------------------------------------

/**
 * The TV's first screen: a QR code for a signed-in phone to scan and, once a phone connects, a code
 * to type on it. [signIn] tries the handed-over account and returns null on success, otherwise the
 * reason to show; [onSignedIn] runs once it worked. [onUseRemote] opens the usual setup.
 */
@Composable
fun TvPhoneSignIn(
    signIn: suspend (PairedAccount) -> String?,
    onSignedIn: () -> Unit,
    onUseRemote: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableIntStateOf(0) }
    val tvName = remember { AndroidPairing.deviceName(context) }
    val host = remember(attempt) {
        val address = AndroidPairing.lanAddress(context)
        PairingHost(tvName, null, address?.hostAddress, signIn, scope)
    }
    DisposableEffect(host) {
        val port = host.start()
        val advert = port?.let { AndroidPairing.advertise(context, it, tvName) }
        onDispose {
            runCatching { advert?.close() }
            host.close()
        }
    }
    val state by host.state.collectAsState()
    LaunchedEffect(state) { if (state is HostState.SignedIn) onSignedIn() }

    val remoteFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { remoteFocus.requestFocus() } }

    Row(
        modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp),
        horizontalArrangement = Arrangement.spacedBy(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(0.55f)) {
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Tv, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.pair_tv_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(20.dp))
            listOf(R.string.pair_tv_step_1, R.string.pair_tv_step_2, R.string.pair_tv_step_3).forEachIndexed { i, step ->
                Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.Top) {
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(step), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            val stopped = state as? HostState.Stopped
            if (stopped != null) {
                Button(onClick = { attempt++ }) { Text(stringResource(R.string.pair_tv_start_again)) }
                Spacer(Modifier.height(8.dp))
            }
            OutlinedButton(onClick = onUseRemote, modifier = Modifier.focusRequester(remoteFocus)) {
                Text(stringResource(R.string.pair_tv_use_remote))
            }
        }
        Column(Modifier.weight(0.45f), horizontalAlignment = Alignment.CenterHorizontally) {
            when (val s = state) {
                HostState.Starting -> CircularProgressIndicator()
                is HostState.Waiting -> {
                    QrPanel(s.target)
                    s.lastError?.let {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.pair_tv_failed, it),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                is HostState.Connected -> {
                    Text(
                        stringResource(R.string.pair_tv_code_title, s.phoneName),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        s.code.chunked(3).joinToString(" "),
                        fontSize = 64.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 4.sp,
                    )
                }
                is HostState.SigningIn -> {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.pair_tv_signing_in, s.account), style = MaterialTheme.typography.titleMedium)
                }
                HostState.SignedIn -> Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(72.dp))
                is HostState.Stopped -> Text(
                    stringResource(if (s.reason == StopReason.NoNetwork) R.string.pair_tv_no_network else R.string.pair_tv_too_many),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun QrPanel(target: PairingTarget) {
    val qr = remember(target) { AndroidPairing.qrCode(target.toUri()) }
    Box(
        Modifier.size(260.dp).clip(RoundedCornerShape(20.dp)).background(Color.White).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(qr, contentDescription = null, filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize())
    }
    Spacer(Modifier.height(14.dp))
    val address = if (target.port == PairingProtocol.PREFERRED_PORT) target.host else "${target.host}:${target.port}"
    Text(
        stringResource(R.string.pair_tv_address, address),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// ------------------------------------------------------------------------------------------------
// Phone: "Sign in a TV"
// ------------------------------------------------------------------------------------------------

private sealed interface PhoneStep {
    data object Pick : PhoneStep
    data class Connecting(val target: PairingTarget) : PhoneStep
    data class Confirm(val client: PairingClient) : PhoneStep
    data class Sending(val tvName: String) : PhoneStep
    data class Done(val tvName: String) : PhoneStep
}

/**
 * Hands this phone's account to a TV. [initial] is set when the person scanned the TV's QR code
 * with the camera app. [account] is null when the account can't leave this phone.
 */
@Composable
fun SignInTvScreen(account: PairedAccount?, initial: PairingTarget?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<PhoneStep>(PhoneStep.Pick) }
    var error by remember { mutableStateOf<String?>(null) }
    val found = remember { mutableStateListOf<PairingTarget>() }
    val phoneName = remember { AndroidPairing.deviceName(context) }

    val errorText = mapOf(
        PairingError.Unreachable to stringResource(R.string.pair_phone_error_unreachable),
        PairingError.WrongCode to stringResource(R.string.pair_phone_error_code),
        PairingError.WrongTv to stringResource(R.string.pair_phone_error_wrong_tv),
        PairingError.Busy to stringResource(R.string.pair_phone_error_busy),
        PairingError.Protocol to stringResource(R.string.pair_phone_error_other),
    )
    val signInFailed = stringResource(R.string.pair_phone_error_sign_in)
    val badQr = stringResource(R.string.pair_phone_bad_qr)
    val scanUnavailable = stringResource(R.string.pair_phone_scan_unavailable)

    fun describe(e: PairingException): String =
        if (e.error == PairingError.SignInFailed) signInFailed.format(e.detail ?: "") else errorText[e.error] ?: e.error.name

    fun connect(target: PairingTarget) {
        error = null
        step = PhoneStep.Connecting(target)
        scope.launch {
            step = try {
                PhoneStep.Confirm(PairingClient.connect(target, phoneName, AndroidPairing.socketFactory(context)))
            } catch (e: PairingException) {
                error = describe(e); PhoneStep.Pick
            }
        }
    }

    fun send(client: PairingClient, code: String?) {
        val acc = account ?: return
        if (!client.confirmedByQr && (code == null || !client.codeMatches(code))) {
            error = errorText[PairingError.WrongCode]; return
        }
        error = null
        step = PhoneStep.Sending(client.tvName)
        scope.launch {
            val next = try {
                client.send(acc, code)
                PhoneStep.Done(client.tvName)
            } catch (e: PairingException) {
                error = describe(e)
                // The TV ends the connection after any failure: start over from the list.
                PhoneStep.Pick
            }
            client.close()
            step = next
        }
    }

    fun close() {
        (step as? PhoneStep.Confirm)?.client?.close()
        onClose()
    }

    LaunchedEffect(initial) { if (initial != null && account != null) connect(initial) }
    // Look for TVs while the list is showing.
    LaunchedEffect(step is PhoneStep.Pick) {
        if (step is PhoneStep.Pick && account != null) {
            try {
                AndroidPairing.findTvs(context).collect { t ->
                    if (found.none { it.host == t.host && it.port == t.port }) found.add(t)
                }
            } catch (c: CancellationException) { throw c } catch (_: Exception) { }
        }
    }

    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BackHandler(onBack = ::close)
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::close) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_close))
                    }
                    Text(stringResource(R.string.pair_phone_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (account == null) {
                        Text(stringResource(R.string.pair_phone_unsupported), style = MaterialTheme.typography.bodyLarge)
                        return@Column
                    }
                    error?.let {
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.errorContainer) {
                            Text(it, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    when (val s = step) {
                        PhoneStep.Pick -> PickTv(
                            found = found,
                            onScan = {
                                scanQr(
                                    context,
                                    onResult = { raw ->
                                        val target = PairingTarget.parse(raw)
                                        if (target == null) error = badQr else connect(target)
                                    },
                                    onUnavailable = { error = scanUnavailable },
                                )
                            },
                            onPick = ::connect,
                        )
                        is PhoneStep.Connecting -> Busy(stringResource(R.string.pair_phone_connecting, s.target.name ?: s.target.host))
                        is PhoneStep.Confirm -> ConfirmTv(s.client, account.username, onSend = { code -> send(s.client, code) })
                        is PhoneStep.Sending -> Busy(stringResource(R.string.pair_phone_sending))
                        is PhoneStep.Done -> Column(Modifier.fillMaxWidth().padding(top = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
                            Spacer(Modifier.height(16.dp))
                            Text(stringResource(R.string.pair_phone_done, s.tvName), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.pair_phone_done_body), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(24.dp))
                            Button(onClick = onClose) { Text(stringResource(R.string.action_close)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickTv(found: List<PairingTarget>, onScan: () -> Unit, onPick: (PairingTarget) -> Unit) {
    Text(stringResource(R.string.pair_phone_intro), style = MaterialTheme.typography.bodyLarge)
    Button(onClick = onScan, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.QrCodeScanner, null)
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.pair_phone_scan))
    }
    if (found.isEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.pair_phone_searching), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Text(stringResource(R.string.pair_phone_none), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
    found.forEach { t ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                .clickable { onPick(t) }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Tv, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(t.name ?: t.host, style = MaterialTheme.typography.titleMedium)
                Text(t.host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    var address by remember { mutableStateOf("") }
    var addressError by remember { mutableStateOf(false) }
    Text(stringResource(R.string.pair_phone_address), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val submit = {
        val target = PairingTarget.fromTyped(address)
        addressError = target == null
        if (target != null) onPick(target)
    }
    OutlinedTextField(
        value = address,
        onValueChange = { address = it.filter { c -> c.isDigit() || c == '.' || c == ':' }; addressError = false },
        label = { Text(stringResource(R.string.pair_phone_address_label)) },
        placeholder = { Text("192.168.1.20") },
        singleLine = true,
        isError = addressError,
        supportingText = if (addressError) ({ Text(stringResource(R.string.pair_phone_address_error)) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { submit() }),
        modifier = Modifier.fillMaxWidth(),
    )
    TextButton(onClick = submit, enabled = address.isNotBlank()) { Text(stringResource(R.string.pair_phone_connect)) }
}

@Composable
private fun ConfirmTv(client: PairingClient, username: String, onSend: (String?) -> Unit) {
    Text(
        stringResource(R.string.pair_phone_confirm, client.tvName, username),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
    )
    var code by remember { mutableStateOf("") }
    if (!client.confirmedByQr) {
        Text(stringResource(R.string.pair_phone_code_prompt, client.tvName), style = MaterialTheme.typography.bodyLarge)
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.filter(Char::isDigit).take(PairingProtocol.CODE_LENGTH) },
            label = { Text(stringResource(R.string.pair_phone_code_label)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace, letterSpacing = 4.sp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (code.length == PairingProtocol.CODE_LENGTH) onSend(code) }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
    }
    Text(stringResource(R.string.pair_phone_confirm_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Button(
        onClick = { onSend(code.takeIf { !client.confirmedByQr }) },
        enabled = client.confirmedByQr || code.length == PairingProtocol.CODE_LENGTH,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.pair_phone_sign_in)) }
}

@Composable
private fun Busy(text: String) {
    Row(Modifier.padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * Google's code scanner: Play services shows the camera, so the app needs no camera permission.
 * Without Play services, [onUnavailable] runs and the list or a typed address still work.
 */
private fun scanQr(context: android.content.Context, onResult: (String) -> Unit, onUnavailable: () -> Unit) {
    runCatching {
        val options = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE)
            .build()
        com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(context, options).startScan()
            .addOnSuccessListener { code -> code.rawValue?.let(onResult) }
            .addOnFailureListener { onUnavailable() }
    }.onFailure { onUnavailable() }
}
