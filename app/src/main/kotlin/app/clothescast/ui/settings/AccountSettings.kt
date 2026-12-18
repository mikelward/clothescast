package app.clothescast.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.clothescast.R
import app.clothescast.data.SignedInGoogleAccount
import app.clothescast.ui.EdgeFadeOverlay

/**
 * Settings → Account: the Google sign-in, settings sync's switch, sign out and delete account, in one
 * place. Speech and Forecasters keep their own sign-in for the feature that needs it.
 */
@Composable
internal fun AccountPage(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val accountActions = rememberGoogleAccountActions(onSignedIn = viewModel::onGoogleSignedIn)
    SettingsScaffold(R.string.settings_page_account, onBack) { padding ->
        AccountContent(
            account = state.googleAccount,
            padding = padding,
            onSignIn = accountActions.signIn,
            onSignOut = accountActions.signOut,
            onDeleteAccount = accountActions.deleteAccount,
        )
    }
}

@Composable
internal fun AccountContent(
    account: SignedInGoogleAccount?,
    padding: PaddingValues,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
    syncSwitch: @Composable () -> Unit = { SettingsSyncSwitch(enabled = true) },
) {
    val scrollState = rememberScrollState()
    EdgeFadeOverlay(
        scrollState = scrollState,
        modifier = Modifier.padding(padding),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard(title = stringResource(R.string.settings_account_google_title)) {
                GoogleAccountSection(
                    account = account,
                    signedOutReason = R.string.settings_account_sign_in_reason,
                    enabled = true,
                    onSignIn = onSignIn,
                    onSignOut = onSignOut,
                    onDeleteAccount = onDeleteAccount,
                    syncSwitch = syncSwitch,
                )
            }
        }
    }
}
