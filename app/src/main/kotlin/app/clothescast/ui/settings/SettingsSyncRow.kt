package app.clothescast.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.clothescast.ClothesCastApplication
import app.clothescast.R
import app.clothescast.sync.SettingsSync
import app.clothescast.sync.SettingsSyncStatus
import app.clothescast.sync.SettingsSyncView
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

/**
 * Settings sync's switch under the signed-in account, wired to [SettingsSync]; nothing where this
 * build doesn't offer it (SettingsSync.offered).
 */
@Composable
internal fun SettingsSyncSwitch(enabled: Boolean) {
    // Previews and screenshot tests draw [SettingsSyncRow] themselves, with no live sync behind it.
    if (LocalInspectionMode.current) return
    val context = LocalContext.current.applicationContext
    val app = context as? ClothesCastApplication ?: return
    if (!SettingsSync.offered(app.googleAccount)) return
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { SettingsSync.load(context) }
    val view by SettingsSync.view.collectAsState()
    SettingsSyncRow(view = view, enabled = enabled) { on ->
        scope.launch { if (on) SettingsSync.turnOn(context) else SettingsSync.turnOff(context) }
    }
}

/** The switch as drawn: [view] is null until this device's choice is read. */
@Composable
internal fun SettingsSyncRow(view: SettingsSyncView?, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val checked = view?.on == true
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settingsSyncSwitch")
            .toggleable(
                value = checked,
                enabled = enabled && view != null,
                role = Role.Switch,
                onValueChange = onChange,
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.settings_sync_title),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = settingsSyncSummary(view),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled && view != null)
    }
}

@Composable
private fun settingsSyncSummary(view: SettingsSyncView?): String {
    if (view == null) return ""
    val status = view.status
    if (!view.on) {
        return stringResource(
            if (status == SettingsSyncStatus.NotSaved) R.string.settings_sync_not_saved else R.string.settings_sync_off,
        )
    }
    return when (status) {
        SettingsSyncStatus.Waiting -> stringResource(R.string.settings_sync_on)
        SettingsSyncStatus.Syncing -> stringResource(R.string.settings_sync_syncing)
        is SettingsSyncStatus.Synced -> stringResource(
            R.string.settings_sync_synced,
            CLOCK.format(status.at.atZone(ZoneId.systemDefault())),
        )
        SettingsSyncStatus.NewerDevice -> stringResource(R.string.settings_sync_newer_device)
        SettingsSyncStatus.Offline -> stringResource(R.string.settings_sync_offline)
        SettingsSyncStatus.SignIn -> stringResource(R.string.settings_sync_sign_in)
        SettingsSyncStatus.NotSaved -> stringResource(R.string.settings_sync_not_saved)
        SettingsSyncStatus.Failed -> stringResource(R.string.settings_sync_failed)
    }
}

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
