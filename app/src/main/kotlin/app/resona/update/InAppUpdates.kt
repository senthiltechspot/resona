package app.resona.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import app.resona.BuildConfig
import app.resona.R
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Google Play in-app updates. Only for installs that came from Google Play: the GitHub APK and
 * debug builds never talk to Play (no request leaves the device for them).
 *
 * A normal release downloads in the background after Play's own prompt ("flexible"), then a banner
 * offers to restart into it. A release published with in-app update priority 4 or 5 (set when
 * uploading to Play) blocks the app until it is installed ("immediate"), for urgent fixes.
 */
class InAppUpdates(private val activity: FragmentActivity) {
    private val _readyToInstall = MutableStateFlow(false)
    /** An update finished downloading and waits for a restart. */
    val readyToInstall: StateFlow<Boolean> = _readyToInstall.asStateFlow()
    private var dismissed = false

    private val manager: AppUpdateManager? =
        if (isFromPlay(activity)) AppUpdateManagerFactory.create(activity) else null

    private val launcher: ActivityResultLauncher<IntentSenderRequest> =
        activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            // Declined or failed: nothing to do; Play offers it again on a later launch.
        }

    private val listener = InstallStateUpdatedListener { state ->
        if (state.installStatus() == InstallStatus.DOWNLOADED) _readyToInstall.value = !dismissed
    }

    /** Call from onCreate: looks for an update once per launch. */
    fun check() {
        val manager = manager ?: return
        manager.registerListener(listener)
        manager.appUpdateInfo.addOnSuccessListener { info ->
            if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE) return@addOnSuccessListener
            val type = when {
                info.updatePriority() >= URGENT_PRIORITY && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
                info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> AppUpdateType.FLEXIBLE
                else -> return@addOnSuccessListener
            }
            start(manager, info, type)
        }
    }

    /** Call from onResume: shows the banner for a finished download, and resumes an urgent update. */
    fun resume() {
        val manager = manager ?: return
        manager.appUpdateInfo.addOnSuccessListener { info ->
            when {
                info.installStatus() == InstallStatus.DOWNLOADED -> _readyToInstall.value = !dismissed
                info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS ->
                    start(manager, info, AppUpdateType.IMMEDIATE)
            }
        }
    }

    /** Restarts into the downloaded version. */
    fun install() {
        _readyToInstall.value = false
        manager?.completeUpdate()
    }

    /** "Later": hide the banner for this launch; Play installs it when the app is next closed. */
    fun later() {
        dismissed = true
        _readyToInstall.value = false
    }

    fun close() {
        manager?.unregisterListener(listener)
    }

    private fun start(manager: AppUpdateManager, info: AppUpdateInfo, type: Int) {
        runCatching { manager.startUpdateFlowForResult(info, launcher, AppUpdateOptions.newBuilder(type).build()) }
    }

    private companion object {
        const val URGENT_PRIORITY = 4
        const val PLAY_STORE = "com.android.vending"

        fun isFromPlay(context: Context): Boolean {
            if (BuildConfig.DEBUG) return false
            val installer = runCatching {
                val pm: PackageManager = context.packageManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    pm.getInstallSourceInfo(context.packageName).installingPackageName
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstallerPackageName(context.packageName)
                }
            }.getOrNull()
            return installer == PLAY_STORE
        }
    }
}

/** "Update ready · Restart" banner, at the top so it never covers the player or the tabs. */
@Composable
fun InAppUpdateBanner(updates: InAppUpdates, modifier: Modifier = Modifier) {
    val ready by updates.readyToInstall.collectAsState()
    AnimatedVisibility(
        visible = ready,
        modifier = modifier,
        enter = slideInVertically { -it },
        exit = slideOutVertically { -it },
    ) {
        Surface(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 6.dp,
            shadowElevation = 6.dp,
        ) {
            Row(
                Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                Text(stringResource(R.string.update_ready), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = updates::later) { Text(stringResource(R.string.update_later)) }
                Button(onClick = updates::install) { Text(stringResource(R.string.update_restart)) }
            }
        }
    }
}
