package app.clothescast.sync

import android.content.Context
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.clothescast.BuildConfig
import app.clothescast.ClothesCastApplication
import app.clothescast.core.data.sync.FirestoreAuthResult
import app.clothescast.core.data.sync.FirestoreSyncRemote
import app.clothescast.core.data.sync.RemoteFailure
import app.clothescast.core.data.sync.RemoteResult
import app.clothescast.core.data.sync.SyncOutcome
import app.clothescast.core.data.sync.SyncRun
import app.clothescast.data.GoogleAccount
import app.clothescast.data.settingsDataStore
import app.clothescast.diag.DiagLog
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import app.clothescast.core.domain.model.Region
import app.clothescast.core.domain.model.UserPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Settings sync on this device as Settings shows it: whether it's on, and how the last sync went. */
data class SettingsSyncView(val on: Boolean, val status: SettingsSyncStatus)

/** How settings sync last went on this device, said under its switch. */
sealed interface SettingsSyncStatus {
    /** On, and not synced since the app started. */
    data object Waiting : SettingsSyncStatus

    data object Syncing : SettingsSyncStatus

    data class Synced(val at: Instant) : SettingsSyncStatus

    /** Synced, but a device on a newer ClothesCast wrote settings this one can't read. */
    data object NewerDevice : SettingsSyncStatus

    data object Offline : SettingsSyncStatus

    /** The sign-in is no longer accepted: sign in again. */
    data object SignIn : SettingsSyncStatus

    /** This device's files couldn't keep the switch: sync stays as it was. */
    data object NotSaved : SettingsSyncStatus

    /** Anything else: the next sync tries again. */
    data object Failed : SettingsSyncStatus
}

/**
 * Settings sync through Cloud Firestore (docs/settings-sync.md), on the shared [SyncRun] engine: on by
 * default once signed in with Google, switched under the sign-in, and run in the background
 * ([SettingsSyncWorker]) when the app comes to the front, when the user signs in, and a few seconds
 * after a synced setting changes, one sync at a time. Only [SettingsSyncedStore.SYNCED_KEYS] leave the
 * device.
 *
 * Inert when signed out and on builds without Firebase ([offered]). The diagnostic log hears how each sync went by its outcome alone: never
 * a setting, email, uid or token.
 */
internal object SettingsSync {
    private const val TAG = "SettingsSync"
    private const val WORK = "settings-sync"

    // Long enough that a run of edits (a rule added, then its threshold changed) syncs once.
    private const val CHANGE_DELAY_SECONDS = 5L

    private val _view = MutableStateFlow<SettingsSyncView?>(null)

    /** Null until read. */
    val view: StateFlow<SettingsSyncView?> = _view

    private val running = Mutex()

    @Volatile
    private var deletingAccount = false

    // Its own client, with its own timeouts.
    private val http by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
            }
        }
    }

    /** Whether this build offers settings sync at all: it needs Firebase sign-in. */
    fun offered(account: GoogleAccount): Boolean = account.available

    private fun account(context: Context): GoogleAccount =
        (context.applicationContext as ClothesCastApplication).googleAccount

    /** Reads whether sync is on, for Settings, once per process. */
    suspend fun load(context: Context) {
        if (_view.value != null) return
        val on = SettingsSyncLocal.of(context).isOn()
        _view.compareAndSet(null, SettingsSyncView(on, SettingsSyncStatus.Waiting))
    }

    /** Turns sync on and, if signed in, syncs now. */
    suspend fun turnOn(context: Context) {
        if (!saved(SettingsSyncLocal.of(context), on = true)) {
            _view.update { SettingsSyncView(it?.on ?: false, SettingsSyncStatus.NotSaved) }
            return
        }
        _view.value = SettingsSyncView(true, SettingsSyncStatus.Waiting)
        request(context)
    }

    /** Turns sync off on this device, keeping what it knows, so turning it back on resumes. */
    suspend fun turnOff(context: Context) {
        // Said first, so a sync already running stops before it writes or uploads anything.
        _view.value = SettingsSyncView(false, SettingsSyncStatus.Waiting)
        val saved = saved(SettingsSyncLocal.of(context), on = false)
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK)
        if (!saved) _view.value = SettingsSyncView(false, SettingsSyncStatus.NotSaved)
    }

    private suspend fun saved(local: SettingsSyncLocal, on: Boolean): Boolean = try {
        local.setOn(on)
        true
    } catch (e: IOException) {
        DiagLog.w(TAG, e, "Couldn't keep the switch %s", if (on) "on" else "off")
        false
    }

    /**
     * Deletes every synced-settings document for the signed-in user and this device's sync state,
     * before the account itself goes ([GoogleAccount.deleteAccountData]). False when that couldn't be
     * done, so the account delete stops rather than leaving settings behind. Syncing stays blocked
     * from here until [resumeAfterAccountDeletion].
     */
    suspend fun deleteRemoteData(context: Context): Boolean {
        deletingAccount = true
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK)
        return running.withLock {
            withContext(NonCancellable) {
                val credentials = when (val auth = account(context).firestoreAuth(forceRefresh = true)) {
                    is FirestoreAuthResult.Ok -> auth.auth
                    // Nobody signed in: no documents this device can reach.
                    FirestoreAuthResult.SignedOut -> return@withContext true
                    is FirestoreAuthResult.Failed -> {
                        DiagLog.w(TAG, "Couldn't delete synced settings: no ID token")
                        return@withContext false
                    }
                }
                val remote = FirestoreSyncRemote(http, auth = { credentials }, elapsed = SystemClock::elapsedRealtime, warn = ::warn)
                when (val result = remote.deleteAll()) {
                    is RemoteResult.Ok -> {
                        SettingsSyncLocal.of(context).clearState()
                        true
                    }
                    is RemoteResult.Failed -> {
                        DiagLog.w(TAG, "Couldn't delete synced settings: %s", result.failure)
                        false
                    }
                }
            }
        }
    }

    /** Lets sync run again once an account delete has finished, whether or not it succeeded. */
    fun resumeAfterAccountDeletion() {
        deletingAccount = false
    }

    /**
     * Asks for a sync when the user signs in and [CHANGE_DELAY_SECONDS] after a synced setting
     * changes here, for the process's life in [scope]. The app coming to the front asks through
     * [onForeground]. Inert where sync isn't [offered].
     */
    fun start(context: Context, scope: CoroutineScope) {
        val app = context.applicationContext
        val account = account(app)
        if (!offered(account)) return
        scope.launch {
            account.account.map { it != null }.distinctUntilChanged().filter { it }.collect { request(app) }
        }
        scope.launch {
            // A change to a synced setting the user made: the entries changed while the sync mark
            // stayed (a sync writing its result moves the mark, and needs no sync of its own).
            var last: Pair<Map<String, String>, String?>? = null
            SettingsSyncedStore.observe(app.settingsDataStore).collect { now ->
                val before = last
                last = now
                if (before != null && before.first != now.first && before.second == now.second) {
                    request(app, CHANGE_DELAY_SECONDS)
                }
            }
        }
    }

    /** The app came to the front: sync, if on. */
    fun onForeground(context: Context, scope: CoroutineScope) {
        if (!offered(account(context))) return
        scope.launch { request(context.applicationContext) }
    }

    /**
     * Asks for a sync after [delaySeconds], on a network: the latest ask replaces one still waiting, so
     * a run of changes syncs once. Nothing while signed out, deleting the account, or while sync is off.
     */
    suspend fun request(context: Context, delaySeconds: Long = 0) {
        val account = account(context)
        if (deletingAccount || !offered(account) || account.account.value == null) return
        load(context)
        if (_view.value?.on != true) return
        val work = OneTimeWorkRequestBuilder<SettingsSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, work)
    }

    /** One sync now, if signed in and on: how it went, or null when it's off or couldn't start. */
    suspend fun syncNow(context: Context): SyncOutcome? = running.withLock {
        if (deletingAccount || !offered(account(context))) return@withLock null
        withContext(NonCancellable) { syncOnce(context) }
    }

    private suspend fun syncOnce(context: Context): SyncOutcome? {
        val local = SettingsSyncLocal.of(context)
        val account = account(context)
        return try {
            if (deletingAccount || _view.value?.on == false || !local.isOn()) return null
            val credentials = when (val auth = account.firestoreAuth()) {
                FirestoreAuthResult.SignedOut -> return null
                is FirestoreAuthResult.Failed -> {
                    val outcome = SyncOutcome.Failed(if (auth.offline) RemoteFailure.Offline else RemoteFailure.SignInNeeded)
                    report(outcome)
                    say(statusOf(outcome))
                    return outcome
                }
                is FirestoreAuthResult.Ok -> auth.auth
            }
            val startingUid = credentials.uid
            DiagLog.i(TAG, "Sync started")
            say(SettingsSyncStatus.Syncing)
            suspend fun sameAccount(): Boolean =
                !deletingAccount && (account.firestoreAuth() as? FirestoreAuthResult.Ok)?.auth?.uid == startingUid
            // Every request in this run is bound to [startingUid] and the switch: signing out, switching
            // accounts, deleting the account or turning sync off mid-sync refuses the rest.
            val remote = FirestoreSyncRemote(
                http = http,
                auth = {
                    if (deletingAccount || turnedOff(local)) null
                    else (account.firestoreAuth() as? FirestoreAuthResult.Ok)?.auth?.takeIf { it.uid == startingUid }
                },
                elapsed = SystemClock::elapsedRealtime,
                warn = ::warn,
            )
            // A different account than the state was kept for starts afresh, so it joins cleanly.
            val state = local.stateFor(startingUid)
            val store = SettingsSyncedStore(context.applicationContext.settingsDataStore)
            store.adoptForeign()
            // Kept just before the settings are written: a throw here stops the run with nothing written,
            // so another account's settings, or a sync turned off, never land in this device's settings.
            val run = SyncRun(remote, store, local.device(), BuildConfig.DEBUG, SystemClock::elapsedRealtime, ::warn, keep = {
                if (!sameAccount()) throw SyncStopped("account changed")
                if (turnedOff(local)) throw SyncStopped("turned off")
                local.saveState(startingUid, it)
            })
            val app = context.applicationContext as ClothesCastApplication
            val before = app.settingsRepository.preferences.first()
            val (outcome, next) = run.run(state)
            reactToTakenIn(app, before)
            val stillSame = sameAccount()
            if (stillSame && next != state) local.saveState(startingUid, next)
            report(outcome)
            if (stillSame) say(statusOf(outcome)) else say(SettingsSyncStatus.Waiting)
            outcome
        } catch (e: SyncStopped) {
            DiagLog.i(TAG, "Sync ended: stopped before writing settings, %s", e.message)
            say(SettingsSyncStatus.Waiting)
            null
        } catch (e: IOException) {
            DiagLog.w(TAG, e, "Couldn't sync: this device's files")
            say(SettingsSyncStatus.Failed)
            null
        }
    }

    /**
     * What Settings does beside saving a setting, done for one another device changed: the region's
     * locale, and the weather alerts check. Everything else follows the stored settings by itself.
     */
    private suspend fun reactToTakenIn(app: ClothesCastApplication, before: UserPreferences) {
        val after = app.settingsRepository.preferences.first()
        reactToTakenIn(
            before,
            after,
            alertsChanged = app::weatherAlertsChanged,
            regionChanged = { region -> withContext(Dispatchers.Main) { app.applyRegion(region) } },
        )
    }

    internal suspend fun reactToTakenIn(
        before: UserPreferences,
        after: UserPreferences,
        alertsChanged: (Boolean) -> Unit,
        regionChanged: suspend (Region) -> Unit,
    ) {
        if (after.weatherAlerts != before.weatherAlerts) {
            DiagLog.i(TAG, "Weather alerts turned %s on another device", if (after.weatherAlerts) "on" else "off")
            alertsChanged(after.weatherAlerts)
        }
        if (after.region != before.region) {
            DiagLog.i(TAG, "Region changed on another device")
            regionChanged(after.region)
        }
    }

    /** Turned off on this device since the sync started ([turnOff] says so before it cancels the work). */
    private suspend fun turnedOff(local: SettingsSyncLocal): Boolean = _view.value?.on == false || !local.isOn()

    /** A sync that must stop before it writes the settings; its message is the reason alone. */
    private class SyncStopped(reason: String) : Exception(reason)

    private fun say(status: SettingsSyncStatus) {
        _view.update { view -> if (view?.on == true) SettingsSyncView(true, status) else view }
    }

    private fun report(outcome: SyncOutcome) = when (outcome) {
        is SyncOutcome.Synced -> if (outcome.newerDevice) {
            DiagLog.i(TAG, "Sync ended: synced, %s store(s) changed here, a newer device's settings skipped", outcome.changed.size)
        } else {
            DiagLog.i(TAG, "Sync ended: synced, %s store(s) changed here", outcome.changed.size)
        }
        is SyncOutcome.Failed -> DiagLog.w(TAG, "Sync ended: failed, %s", outcome.failure)
        SyncOutcome.StoreUnsynced -> DiagLog.w(TAG, "Sync ended: settings unreadable for sync")
        is SyncOutcome.Overtaken -> DiagLog.i(TAG, "Sync ended: overtaken by a change here; the next sync takes it in")
    }

    internal fun statusOf(outcome: SyncOutcome, now: Instant = Instant.now()): SettingsSyncStatus = when (outcome) {
        is SyncOutcome.Synced -> if (outcome.newerDevice) SettingsSyncStatus.NewerDevice else SettingsSyncStatus.Synced(now)
        is SyncOutcome.Failed -> when (outcome.failure) {
            RemoteFailure.Offline, RemoteFailure.RateLimited -> SettingsSyncStatus.Offline
            RemoteFailure.SignInNeeded -> SettingsSyncStatus.SignIn
            else -> SettingsSyncStatus.Failed
        }
        SyncOutcome.StoreUnsynced -> SettingsSyncStatus.Failed
        is SyncOutcome.Overtaken -> SettingsSyncStatus.Waiting
    }

    private fun warn(message: String) = DiagLog.w(TAG, "%s", message)
}

/**
 * Runs one settings sync ([SettingsSync.syncNow]) once a network is there, retrying a few times where
 * Firestore couldn't be reached or the settings changed meanwhile.
 */
internal class SettingsSyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val outcome = SettingsSync.syncNow(applicationContext)
        val again = outcome is SyncOutcome.Overtaken ||
            outcome is SyncOutcome.Failed && (outcome.failure == RemoteFailure.Offline || outcome.failure == RemoteFailure.RateLimited)
        return if (again && runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.success()
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}
