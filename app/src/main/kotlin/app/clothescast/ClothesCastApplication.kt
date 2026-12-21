package app.clothescast

import android.app.Activity
import androidx.annotation.MainThread
import android.app.Application
import android.content.Context
import android.os.Bundle
import app.clothescast.alarm.DailyAlarmScheduler
import app.clothescast.alarm.reconcileWidgetRefreshChain
import app.clothescast.alerts.WeatherAlertShade
import app.clothescast.alerts.WeatherAlertsRefresher
import app.clothescast.alerts.WeatherAlertsScheduler
import app.clothescast.alerts.alertsBaseUrl
import app.clothescast.calendar.CalendarContractEventReader
import app.clothescast.cast.CastInsightController
import app.clothescast.cast.CastRouteDiscovery
import app.clothescast.BuildConfig
import app.clothescast.core.data.diag.ApiCallLogger
import app.clothescast.core.data.location.OpenMeteoGeocodingClient
import app.clothescast.core.data.tts.GeminiTtsClient
import app.clothescast.core.data.weather.AlertsCoverage
import app.clothescast.core.data.weather.AlertsLookup
import app.clothescast.core.data.weather.ConfidenceFetchLogger
import app.clothescast.core.data.weather.GoogleWeatherAccess
import app.clothescast.core.data.weather.ExtraModelForecast
import app.clothescast.core.data.weather.GoogleWeatherModelClient
import app.clothescast.core.data.weather.OpenMeteoClient
import app.clothescast.core.data.weather.ServedAlertsClient
import app.clothescast.core.data.weather.ZonedHourlySeries
import app.clothescast.core.domain.model.ForecastModel
import app.clothescast.core.domain.model.ForecastPeriod
import app.clothescast.core.domain.model.Region
import app.clothescast.core.domain.model.Location
import app.clothescast.core.domain.model.effectiveForecastModels
import app.clothescast.core.domain.repository.CachingWeatherRepository
import app.clothescast.core.domain.repository.CalendarEventReader
import app.clothescast.core.domain.repository.WeatherRepository
import app.clothescast.core.domain.usecase.DeriveInsight
import app.clothescast.core.domain.usecase.GenerateDailyInsight
import app.clothescast.data.AppCheckGeminiCallPlanner
import app.clothescast.data.DailyHistoryStore
import app.clothescast.data.WeatherAlertsStore
import app.clothescast.data.provideAppCheckProviderFactory
import app.clothescast.data.GoogleAccount
import app.clothescast.data.GoogleForecastCache
import app.clothescast.data.authorizeForProxy
import app.clothescast.data.InsightCache
import app.clothescast.data.SecureKeyStore
import app.clothescast.data.SettingsRepository
import app.clothescast.diag.DiagLog
import app.clothescast.sync.SettingsSync
import app.clothescast.diag.logRecentProcessExits
import app.clothescast.notification.WeatherAlertNotifier
import app.clothescast.work.FetchAndNotifyWorker
import app.clothescast.discovery.HomeAssistantDiscovery
import app.clothescast.discovery.NsdHomeAssistantDiscovery
import app.clothescast.diag.Telemetry
import app.clothescast.diag.TelemetryApiCallLogger
import app.clothescast.widget.publishWidgetPreviewsIfNeeded
import app.clothescast.widget.toWidgetInputs
import app.clothescast.widget.updateAllClothesCastWidgets
import app.clothescast.locale.AppLocale
import app.clothescast.location.LocationResolver
import app.clothescast.location.ReverseGeocoder
import app.clothescast.mqtt.MqttPublisher
import app.clothescast.notification.InsightNotifier
import app.clothescast.notification.NotificationChannelRegistrar
import app.clothescast.notification.TonightInsightNotifier
import app.clothescast.tts.AndroidTtsSpeaker
import app.clothescast.tts.AndroidTtsVoiceEnumerator
import app.clothescast.tts.TtsSpeaker
import app.clothescast.update.AppUpdateChecker
import com.google.android.gms.cast.framework.CastContext
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.lang.ref.WeakReference
import java.time.LocalTime
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * Lightweight DI: lazy singletons for things that depend on Android Context or that
 * the Worker / UI / receivers all share. Will move to Hilt once we have more than a
 * handful of consumers.
 *
 * The TTS *client* is exposed (Gemini) but not the speakers — speakers wrap a
 * per-call voice choice, so they're constructed at the call site from current
 * preferences. The client itself is heavy (shares the OkHttp engine) so it
 * stays a singleton.
 */
class ClothesCastApplication : Application() {
    val secureKeyStore: SecureKeyStore by lazy { SecureKeyStore.create(this) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository.create(this) }

    /**
     * "Not now" on the telemetry invitation, for this process only.
     *
     * Deliberately not persisted: a stored dismissal would retire the
     * invitation for good, and under opt-in that means losing the one
     * prominent place the question is put — the switch in Settings → Privacy
     * is not somewhere a user goes looking unprompted. So the next launch asks
     * again, and only an actual answer (either way) is written down.
     *
     * Lives here rather than in the banner because Today swaps one
     * `BannerStack` call site for another the moment the first forecast
     * arrives — and again per pager page — so anything remembered under a
     * branch is destroyed when that branch goes. Dismissing before the first
     * forecast used to bring the banner straight back in the same session
     * (Codex, PR #1161). Outside composition it simply survives.
     */
    val telemetryInviteDismissedForSession = MutableStateFlow(false)
    val deriveInsight: DeriveInsight by lazy { DeriveInsight() }
    val insightCache: InsightCache by lazy { InsightCache.create(this, deriveInsight) }
    // Caches the extended (7-day) Google forecast so its ~7-page walk happens
    // at most a couple of times a day; see [fetchGoogleSeries].
    val googleForecastCache: GoogleForecastCache by lazy { GoogleForecastCache.create(this) }
    val dailyHistoryStore: DailyHistoryStore by lazy { DailyHistoryStore.create(this) }
    val locationResolver: LocationResolver by lazy { LocationResolver(this) }
    val reverseGeocoder: ReverseGeocoder by lazy { ReverseGeocoder(this) }
    val insightNotifier: InsightNotifier by lazy { InsightNotifier(this) }
    val tonightInsightNotifier: TonightInsightNotifier by lazy { TonightInsightNotifier(this) }
    val dailyAlarmScheduler: DailyAlarmScheduler by lazy { DailyAlarmScheduler(this) }
    /**
     * Build an on-device TTS speaker pinned to [voiceId], or to the auto-pick
     * when [voiceId] is null. Constructed per call (matching the cloud
     * speakers) because the chosen voice is part of the speaker's
     * identity — there's no shared engine state to reuse across calls.
     */
    fun deviceTtsSpeaker(voiceId: String? = null): TtsSpeaker = AndroidTtsSpeaker(this, voiceId)

    /**
     * Voice enumeration is stateless and Android-cheap (one engine init per
     * `listVoices` call), but the wrapper itself is harmless to share — used
     * by the Settings voice picker and the "currently using" line.
     */
    val androidTtsVoiceEnumerator: AndroidTtsVoiceEnumerator by lazy { AndroidTtsVoiceEnumerator(this) }
    val calendarEventReader: CalendarEventReader by lazy {
        CalendarContractEventReader(this) { settingsRepository.preferences.first().calendarOverrides }
    }
    val appUpdateChecker: AppUpdateChecker by lazy { AppUpdateChecker(this) }
    val geminiTtsClient: GeminiTtsClient by lazy {
        GeminiTtsClient(
            httpClient = httpClient,
            callPlanner = geminiCallPlanner,
            apiCallLogger = apiCallLogger,
        )
    }

    /**
     * Is the shared-key TTS path (developer's Cloud Function proxy)
     * built into this app? True iff Firebase initialised
     * (`google-services.json` was present at build time and the
     * runtime SDK has an app instance), `GEMINI_PROXY_URL` is non-blank
     * and Sign in with Google is wired ([GoogleAccount.available]).
     * Computed once at first read; the inputs are stable for the process
     * lifetime. Whether the *user* can use it is [sharedTtsAvailable].
     */
    val sharedTtsConfigured: Boolean by lazy {
        firebaseAvailable() &&
            BuildConfig.GEMINI_PROXY_URL.isNotBlank() &&
            googleAccount.available
    }

    /**
     * Can this user reach the shared-key TTS path right now? It needs Google
     * sign-in (SPEC.md → "Accounts and the developer-funded paths"). The
     * Voice settings UI and the daily worker OR this against
     * `geminiKeyConfigured` so a signed-in user without a BYOK key still
     * gets Gemini. Read at the moment of use; the UI follows
     * [sharedTtsAvailableFlow].
     */
    val sharedTtsAvailable: Boolean
        get() = sharedTtsConfigured && googleAccount.isSignedIn()

    /** [sharedTtsAvailable], tracked for the UI. */
    val sharedTtsAvailableFlow: Flow<Boolean> by lazy {
        googleAccount.account.map { sharedTtsConfigured && it != null }
    }

    /**
     * Optional Sign in with Google. The web client ID is the
     * `default_web_client_id` string the google-services plugin generates
     * from `google-services.json`; looked up by name because builds without
     * that file (CI, forks) have no such resource, and sign-in is then
     * unavailable rather than a compile error.
     */
    val googleAccount: GoogleAccount by lazy {
        GoogleAccount(
            firebaseAvailable = ::firebaseAvailable,
            webClientId = resources
                .getIdentifier("default_web_client_id", "string", packageName)
                .takeIf { it != 0 }
                ?.let { getString(it) },
        )
    }

    /**
     * The weather proxy sits beside the TTS proxy: the same Cloud Functions
     * host, function `weather`. Null on builds without the TTS proxy URL.
     */
    private val googleWeatherProxyHost: String? by lazy {
        BuildConfig.GEMINI_PROXY_URL.takeIf { it.isNotBlank() }?.let { url ->
            try {
                AppCheckGeminiCallPlanner.parseProxyEndpoint(url).host
            } catch (e: IllegalArgumentException) {
                DiagLog.w("GoogleWeather", e, "Proxy URL unusable; no weather proxy")
                null
            } catch (e: IllegalStateException) {
                DiagLog.w("GoogleWeather", e, "Proxy URL unusable; no weather proxy")
                null
            }
        }
    }

    /** Is the Google forecast proxy built into this app (and sign-in with it)? */
    val googleWeatherProxyConfigured: Boolean by lazy {
        sharedTtsConfigured && googleWeatherProxyHost != null
    }

    /**
     * How to reach Google's forecast right now, with the cache fingerprint to
     * file the result under: the user's own key if they've set one, else the
     * proxy while signed in with Google, else neither. A key that can't be
     * read (corrupt ciphertext after a Keystore reset) counts as unset. The
     * proxy's fingerprint is a constant, so moving between the routes (adding
     * a key, signing in or out) invalidates the cached series.
     */
    suspend fun googleWeatherAccessWithFingerprint(): Pair<GoogleWeatherAccess?, Int?> {
        val (key, fingerprint) = try {
            secureKeyStore.getGoogleApiKeyWithFingerprint()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            DiagLog.w("GoogleWeather", e, "Google API key unavailable")
            null to null
        }
        if (!key.isNullOrBlank()) return GoogleWeatherAccess.OwnKey(key) to fingerprint
        val host = googleWeatherProxyHost
        if (googleWeatherProxyConfigured && host != null && googleAccount.isSignedIn()) {
            return GoogleWeatherAccess.Proxy(
                host = host,
                path = WEATHER_PROXY_FUNCTION,
                authorize = { authorizeForProxy(it) },
            ) to PROXY_FINGERPRINT
        }
        return null to null
    }

    /**
     * [googleWeatherAccessWithFingerprint]'s fingerprint without decrypting
     * the key: the key's ciphertext hash, else the proxy's constant while
     * signed in, else null.
     */
    private suspend fun googleWeatherFingerprint(): Int? {
        val keyFingerprint = try {
            secureKeyStore.googleApiKeyFingerprint()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            // Best-effort, like the access lookup: a key-store failure must not
            // block the Open-Meteo forecast this key also guards.
            DiagLog.w("GoogleWeather", e, "Google API key fingerprint unavailable")
            null
        }
        return keyFingerprint
            ?: PROXY_FINGERPRINT.takeIf { googleWeatherProxyConfigured && googleAccount.isSignedIn() }
    }

    /**
     * Whether Google's forecast can be fetched right now, through the same
     * decrypting check the fetch uses: a key whose ciphertext can't be read
     * (Keystore reset, restore) counts as unset here too, so a pick leaning on
     * Google falls back to Auto on the first fetch rather than the second.
     */
    private suspend fun googleWeatherReachable(): Boolean =
        googleWeatherAccessWithFingerprint().first != null

    private fun firebaseAvailable(): Boolean =
        com.google.firebase.FirebaseApp.getApps(this).isNotEmpty()

    /**
     * Picks the Gemini backend per call: BYOK direct to Google when the
     * user has set their own key, otherwise the developer's Cloud Function
     * proxy. Constructed lazily so a CI build without `google-services.json`
     * still assembles — `sharedPathEnabled` is evaluated here against the
     * live `FirebaseApp` registry, and a missing proxy URL falls back to
     * BYOK semantics.
     */
    private val geminiCallPlanner: AppCheckGeminiCallPlanner by lazy {
        AppCheckGeminiCallPlanner(
            secureKeyStore = secureKeyStore,
            proxyBaseUrl = BuildConfig.GEMINI_PROXY_URL,
            sharedPathEnabled = { sharedTtsAvailable },
        )
    }

    /**
     * Optional Smart Home / Home Assistant bridge. Off until the user enables
     * it in Settings → Smart Home; the worker calls
     * [MqttPublisher.publishIfEnabled] after each delivered insight, and the
     * publisher itself gates on the runtime config — so the lazy stays cheap
     * for users who never opt in.
     */
    val mqttPublisher: MqttPublisher by lazy {
        MqttPublisher(
            preferences = settingsRepository.preferences,
            passwordProvider = { secureKeyStore.getMqttPassword() },
            onDiscoveryTopicsChanged = { add, remove, host, port ->
                settingsRepository.updateMqttDiscoveryTopics(add = add, remove = remove, host = host, port = port)
            },
        )
    }

    /**
     * mDNS / DNS-SD discovery for the Smart Home settings page's "Scan local
     * network" affordance. Stateless — each subscription starts its own pair
     * of NsdManager listeners and tears them down on unsubscribe — so a
     * single shared instance is fine.
     */
    val homeAssistantDiscovery: HomeAssistantDiscovery by lazy {
        NsdHomeAssistantDiscovery(this)
    }

    /**
     * Cast SDK entry point. Returns `null` when Google Play Services isn't
     * available (Cast-less emulators, AOSP / GMS-free builds); Settings
     * → Smart Home → Cast hides the section in that case rather than
     * crashing on [com.google.android.gms.cast.framework.CastContext.getSharedInstance].
     */
    val castContext: CastContext? by lazy {
        try {
            CastContext.getSharedInstance(this)
        } catch (t: Throwable) {
            DiagLog.w(TAG, t, "CastContext.getSharedInstance failed; Cast disabled")
            null
        }
    }

    /**
     * Orchestrates "cast today's insight" — synth + WAV-wrap + LAN-host
     * the outfit PNG + load into the active session. Null whenever
     * [castContext] is, so the UI can skip wiring listeners on Cast-less
     * builds.
     */
    val castInsightController: CastInsightController? by lazy {
        castContext?.let {
            CastInsightController(
                context = this,
                castContext = it,
                ttsClient = geminiTtsClient,
            )
        }
    }

    /** MediaRouter wrapper for the Settings → Cast picker. */
    val castRouteDiscovery: CastRouteDiscovery by lazy { CastRouteDiscovery(this) }

    private val httpClient: HttpClient by lazy {
        HttpClient(OkHttp) {
            // No default timeouts; lets a request (Gemini TTS) set its own.
            install(HttpTimeout)
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
        }
    }

    // Shared across all network clients so every Open-Meteo / Gemini call
    // emits one Firebase Analytics `api_call` event with status + latency.
    // The wrapper drops "device is offline" failures so the resulting stream
    // is a clean read on rate limits and transient server issues.
    private val apiCallLogger: ApiCallLogger by lazy { TelemetryApiCallLogger(this) }

    // Google's Maps-Platform Weather client. Folded into the consensus blend as
    // an equal-weight peer alongside the Open-Meteo models, but only when the
    // user has a Gemini key configured — Google's AIza keys are project-scoped,
    // so the same key calls weather.googleapis.com when that project has the
    // Weather API enabled and billing on. Best-effort: a 403 (Weather API not
    // enabled) or any failure drops Google from the blend, never the forecast.
    val googleWeatherClient: GoogleWeatherModelClient by lazy {
        GoogleWeatherModelClient(
            httpClient = httpClient,
            logger = ConfidenceFetchLogger { message, throwable ->
                DiagLog.w("GoogleWeather", throwable, "%s", message)
            },
            apiCallLogger = apiCallLogger,
        )
    }

    /**
     * The alerts the ingester publishes (docs/ALERTS.md → The published
     * files), from the build's bucket; null on a build without one.
     */
    private val servedAlertsClient: ServedAlertsClient? by lazy {
        val baseUrl = alertsBaseUrl(BuildConfig.ALERTS_BASE_URL, BuildConfig.GEMINI_PROXY_URL)
        if (baseUrl == null) {
            DiagLog.i("WeatherAlerts", "No alerts bucket in this build; alerts read as unavailable.")
            return@lazy null
        }
        ServedAlertsClient(
            httpClient = httpClient,
            baseUrl = baseUrl,
            logger = ConfidenceFetchLogger { message, throwable ->
                DiagLog.w("WeatherAlerts", throwable, "%s", message)
            },
            apiCallLogger = apiCallLogger,
        )
    }

    /**
     * The countries the alerts sources cover, for Settings → Alerts: the
     * index only, never a tile or a location. Null when unavailable.
     */
    suspend fun alertsCoverage(): AlertsCoverage? = servedAlertsClient?.coveredCountries()

    val weatherAlertsStore: WeatherAlertsStore by lazy { WeatherAlertsStore.create(this) }

    /** Decides the alert notifications from the store and settings; see [WeatherAlertShade]. */
    val weatherAlertShade: WeatherAlertShade by lazy {
        WeatherAlertShade(
            store = weatherAlertsStore,
            notifier = WeatherAlertNotifier(this),
            preferences = { settingsRepository.preferences.first() },
            scheduleWake = { at -> WeatherAlertsScheduler.wakeAt(this, at) },
        )
    }

    val weatherAlertsRefresher: WeatherAlertsRefresher by lazy {
        WeatherAlertsRefresher(
            store = weatherAlertsStore,
            // ClothesCast's own files only: no Google (maintainer, 2026-10-23).
            // A build with no bucket reads every place as unsupported.
            lookup = { location, language ->
                servedAlertsClient?.lookup(location, language) ?: AlertsLookup.Unsupported
            },
            onChanged = {
                weatherAlertShade.reconcile()
                updateAllClothesCastWidgets(this)
            },
            stillEnabled = { settingsRepository.preferences.first().weatherAlerts },
        )
    }

    val weatherRepository: WeatherRepository by lazy {
        // Wrap the network client in a 1 h in-memory cache so a manual
        // refresh on the Today screen — or back-to-back worker fires — reuse
        // a fresh forecast instead of re-hitting Open-Meteo each time. The
        // cache keys on location rounded to ~1 km, so small GPS jitter still
        // hits and a real move (different suburb / city) misses.
        CachingWeatherRepository(
            delegate = OpenMeteoClient(
                httpClient = httpClient,
                confidenceLogger = ConfidenceFetchLogger { message, throwable ->
                    DiagLog.w("ConfidenceFetcher", throwable, "%s", message)
                },
                apiCallLogger = apiCallLogger,
                // Read the user's Forecasters selection on every fetch so a
                // settings change takes effect on the next manual refresh
                // without rebuilding the client. When the user is on Auto
                // (stored selection is null), resolve a location-aware
                // default trio via [ForecastModel.defaultsFor] — so a UK
                // user gets UKMO + ECMWF + ICON without ever opening the
                // picker, a North American gets GEM + ECMWF + ICON, etc.
                // DataStore caches the latest emission, so this is a memory
                // read after the first call.
                confidenceModelsProvider = { location ->
                    val prefs = settingsRepository.preferences.first()
                    // Google unreachable counts as off, so a one-model pick
                    // beside it fetches as Auto rather than a lone model.
                    val effective = prefs.effectiveForecastModels(
                        location,
                        googleReachable = googleWeatherReachable(),
                    )
                    // Google isn't an Open-Meteo model — openMeteoIds() drops it
                    // so it never reaches the `models=` param (which would 400).
                    ForecastModel.openMeteoIds(effective)
                },
                // Fetch Google's forecast only when the user has enabled the
                // Google forecaster on the Forecasters page AND can reach it:
                // a Google API key of their own (a project-scoped Cloud key with
                // the Weather API enabled — separate from the Gemini TTS key), or
                // the ClothesCast weather proxy while signed in with Google. Not
                // selected or neither route → no Google series → today's
                // Open-Meteo consensus exactly.
                extraModelHourly = { location ->
                    val prefs = settingsRepository.preferences.first()
                    if (!prefs.googleForecast) {
                        null
                    } else {
                        // Read the route and its fingerprint from one snapshot so a
                        // key edit racing this fetch can't cache the old key's
                        // series under the new key's fingerprint.
                        val (access, fingerprint) = googleWeatherAccessWithFingerprint()
                        access?.let {
                            fetchGoogleSeries(location, it, fingerprint)
                                ?.let(ExtraModelForecast::Available)
                                ?: ExtraModelForecast.Failed
                        }
                    }
                },
            ),
            // Make the cache invalidate when the *effective* Forecasters set
            // changes — otherwise a Settings edit (or a move to a different
            // region while on Auto) followed by a Today refresh within the
            // 1 h TTL would silently return the previous model set's bundle.
            // Resolving the same null-or-Set chain as confidenceModelsProvider
            // means an Auto user crossing regions invalidates the cache,
            // and an explicit-pick user's invalidation is unaffected by
            // location.
            freshnessKeyProvider = { location ->
                val prefs = settingsRepository.preferences.first()
                val models = prefs.effectiveForecastModels(
                    location,
                    googleReachable = googleWeatherReachable(),
                )
                // Fold in the Google key's fingerprint (null when unset) so
                // adding, clearing, OR replacing it invalidates the cache
                // instead of waiting out the 1 h TTL — otherwise the blend would
                // keep including (or excluding) Google until expiry, and swapping
                // a key that 403'd the Weather API for a working one wouldn't
                // take effect on a manual refresh.
                // Google now always contributes the same extended (7-day) series
                // — gated only by GoogleForecastCache's TTL, not by who's fetching
                // — so the bundle's Google depth no longer varies with the caller
                // and the freshness key only needs the model set + key fingerprint.
                models to googleWeatherFingerprint()
            },
        )
    }
    val geocodingClient: OpenMeteoGeocodingClient by lazy {
        OpenMeteoGeocodingClient(httpClient, apiCallLogger = apiCallLogger)
    }

    val generateDailyInsight: GenerateDailyInsight by lazy {
        GenerateDailyInsight(
            weatherRepository = weatherRepository,
            deriveInsight = deriveInsight,
            calendarEventReader = calendarEventReader,
        )
    }

    // Process-lifetime scope for fire-and-forget work that must outlive the
    // component that started it — e.g. a DataStore write kicked off as a screen
    // is being torn down. Injected into collaborators (CastInsightController,
    // Telemetry) and read by the nav layer for the onboarding-skip write.
    internal val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Text-size writes, in the order they were made; see [OrderedWrites]. */
    internal val fontSizeWrites by lazy { app.clothescast.data.OrderedWrites(applicationScope, "FontSize") }

    /**
     * The startup coroutine that reconciles the two alarm slots and the widget
     * refresh chain against stored preferences.
     *
     * Exposed so a test can join it. Its side effects land on whatever the test
     * has already arranged unless the test waits for it first, and waiting by
     * polling for those side effects cannot tell "not finished yet" from
     * "finished, and had nothing to do" — which is the ordinary case, since
     * both delivery slots are off by default and the reconcile then only
     * cancels. Null until [onCreate] has run.
     */
    @Volatile
    internal var initialSchedulingJob: Job? = null
        private set

    /**
     * The morning and tonight boundary times the schedule-time observer in
     * [onCreate] has finished handling: the value it starts from, then each
     * edit once its widget-chain reconcile has run. Null until its first
     * emission.
     *
     * Exposed so a test that edits the schedule can wait for that reconcile
     * rather than race it. With no widget placed the reconcile *cancels* the
     * chain, so one landing after the test has armed an alarm wipes it — and,
     * like [initialSchedulingJob], its usual effect (cancelling what is
     * already cancelled) leaves nothing to poll for.
     */
    private val _scheduleBoundariesHandled = MutableStateFlow<Pair<LocalTime, LocalTime>?>(null)
    internal val scheduleBoundariesHandled: StateFlow<Pair<LocalTime, LocalTime>?> =
        _scheduleBoundariesHandled.asStateFlow()

    // Weak handle on the currently-resumed Activity, maintained by the
    // lifecycle callbacks registered in [onCreate]. Lets long-lived lambdas
    // (e.g. ViewModel factory closures, which outlive any one Activity across
    // config changes) act on the *live* Activity at call time — the locale
    // switch's recreate() on API 31/32 — without retaining a destroyed
    // instance. WeakReference so this never extends an Activity's lifetime.
    @Volatile
    private var resumedActivity: WeakReference<Activity>? = null

    /** The Activity currently in the resumed state, or null when none is. */
    fun currentResumedActivity(): Activity? = resumedActivity?.get()

    /**
     * A new region takes effect: the app's locale, and the visible Activity recreated in it, as API 31/32
     * has no LocaleManager to recreate it. On the main thread. Settings calls it before saving the region,
     * and settings sync after taking one in from another device.
     */
    @MainThread
    fun applyRegion(region: Region) {
        AppLocale.apply(this, region)
        // Resolved at call time: a captured Activity could be a destroyed pre-rotation instance, whose
        // recreate() is a no-op.
        currentResumedActivity()?.recreate()
    }

    /**
     * Weather alerts were turned on or off, from Settings or by settings sync: the hourly check starts or
     * stops, and turning them off forgets the alerts and clears the shade now rather than at a next
     * periodic run that no longer comes.
     */
    fun weatherAlertsChanged(enabled: Boolean) {
        WeatherAlertsScheduler.sync(this, enabled)
        if (enabled) {
            WeatherAlertsScheduler.refreshOnScreen(this)
        } else {
            applicationScope.launch {
                try {
                    weatherAlertsRefresher.turnedOff()
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    // The next app start clears them (MainActivity.onStart).
                    DiagLog.w(TAG, e, "Clearing weather alerts failed")
                }
            }
        }
    }

    /**
     * Resolves the Google forecaster's contribution to one consensus blend.
     *
     * The full 7-day walk ([GoogleWeatherModelClient.EXTENDED_HOURS]) is
     * expensive (~7 paginated, billed calls), so it's rate-limited behind
     * [GoogleForecastCache] (a ~12 h TTL) rather than gated per caller: a fresh
     * cached series serves *every* refresh path — app opens and background
     * refreshes (scheduled alarms, widget self-heals) alike — and a cache miss
     * walks the horizon once and persists it. Net effect: the walk runs at most
     * ~twice a day, and every surface that needs the week-ahead — the Today
     * screen's week pages, the home-screen 7-day widget (rendered in the
     * background), the evening tomorrow pre-render — gets Google's vote, not just
     * surfaces the user happens to have open.
     *
     * Returns null (Google sits out of the blend) on any fetch failure —
     * best-effort, never fails the surrounding forecast.
     */
    private suspend fun fetchGoogleSeries(
        location: Location,
        access: GoogleWeatherAccess,
        fingerprint: Int?,
    ): ZonedHourlySeries? {
        // [fingerprint] is read atomically with [apiKey] by the caller and keys
        // the cache the same way the outer freshness key does, so a swap to a key
        // that 403s the Weather API drops the old key's series rather than serving
        // it for the rest of the TTL.
        googleForecastCache.fresh(location, fingerprint)?.let { return it }

        return googleWeatherClient.fetchHourly(location, access)?.also { series ->
            // Persist only a (near-)complete walk — a transient mid-walk page
            // failure truncates the result to a near-length series, and freezing
            // that into the 12 h cache would keep week-ahead Google missing for the
            // whole TTL. The partial still feeds *this* blend; the next refresh
            // retries the full walk.
            if (series.hours.size >= MIN_CACHEABLE_EXTENDED_HOURS) {
                googleForecastCache.put(location, fingerprint, series)
            }
        }
    }

    override fun attachBaseContext(base: Context) {
        // Re-apply the persisted per-app locale before the framework caches a
        // Resources reference for the Application context (used by the worker
        // and any non-Activity component). On API 33+ this is a no-op — the
        // system honours LocaleManager.setApplicationLocales without our help.
        super.attachBaseContext(AppLocale.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumedActivity = WeakReference(activity)
            }
            override fun onActivityPaused(activity: Activity) {
                // Identity check rather than a blind clear: the standard
                // ordering pauses the old Activity before resuming the new
                // one, so a blind clear also works today — but the check
                // costs nothing and stays correct if a future flow ever
                // pauses an already-superseded instance late.
                if (resumedActivity?.get() === activity) resumedActivity = null
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                SettingsSync.onForeground(this@ClothesCastApplication, applicationScope)
            }
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        DiagLog.install(this)
        // Why the previous processes ended. Off the main thread because it is
        // an ActivityManager IPC and onCreate is a startup path; after
        // DiagLog.install so the lines land in the log this run writes.
        applicationScope.launch(Dispatchers.IO) { logRecentProcessExits(this@ClothesCastApplication) }
        initAppCheck()
        googleAccount.start()
        googleAccount.deleteAccountData = { SettingsSync.deleteRemoteData(this) }
        googleAccount.afterDeleteAccount = { SettingsSync.resumeAfterAccountDeletion() }
        SettingsSync.start(this, applicationScope)
        // Bridge the user's Privacy toggle to Firebase. No-ops on builds
        // assembled without google-services.json (CI). Crashlytics's own
        // UncaughtExceptionHandler is auto-installed by FirebaseInitProvider
        // before Application.onCreate runs, so it sits between the OS handler
        // and DiagLog's wrapper above — no manual chaining needed here.
        Telemetry.start(this, settingsRepository, applicationScope)
        NotificationChannelRegistrar.register(this)
        FetchAndNotifyWorker.cleanupLegacyQueues(this)
        // Register the Cast session-end listener so [CastMediaServer.stop]
        // fires whenever a cast session ends — user-initiated disconnect on
        // the receiver, network failure, route switch — and the LAN HTTP
        // server doesn't keep serving the last WAV / PNG until process
        // death. Process-scoped on purpose: every cast session-end runs
        // through this listener regardless of which screen is active.
        // No-op when Cast SDK init failed (null controller on Cast-less
        // builds, see [castContext] above).
        castInsightController?.bind()
        applicationScope.launch {
            // One-shot wipe of the home-pin coordinates that the now-removed
            // GPS-based at-home gate used to persist. Runs every launch but
            // is idempotent — removes by key name and no-ops when absent —
            // so the cost on fresh installs / repeat runs is one DataStore
            // edit's worth of disk I/O.
            runCatching { settingsRepository.clearLegacyHomePreferences() }
                .onFailure { DiagLog.w(TAG, it, "Legacy home-pref cleanup failed") }
        }
        applicationScope.launch {
            // Publish live Android 15+ widget-picker previews on startup so a
            // user who opens the picker before any forecast refresh or settings
            // change still sees previews styled with their current forecast,
            // theme, palette, and clothes rules. No-op on API < 35 and
            // throttled/deduped by WidgetPreviewCoordinator.
            try {
                publishWidgetPreviewsIfNeeded(this@ClothesCastApplication)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                DiagLog.w(TAG, t, "Initial widget preview publish failed")
            }
        }
        applicationScope.launch {
            // Repaint placed home-screen widgets whenever a setting they render
            // changes. Glance widgets don't observe the preferences flow (they
            // render from a one-shot snapshot), so a single observer here is the
            // one place that pokes the launcher — the settings setters just
            // write. distinctUntilChanged on the widget-relevant slice (see
            // WidgetInputs) avoids needless repaints on unrelated edits; drop(1)
            // skips the value present at process start (the widgets already show
            // it). Settings only change while the app is foregrounded, so this
            // process-scoped collector reliably catches every edit.
            settingsRepository.preferences
                .map { it.toWidgetInputs() }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    try {
                        updateAllClothesCastWidgets(this@ClothesCastApplication)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        // A repaint failure (e.g. Glance host transiently
                        // unavailable) shouldn't kill the observer; the next
                        // change — or the scheduled worker — repaints anyway.
                        DiagLog.w(TAG, t, "Widget refresh after settings change failed")
                    }
                }
        }
        applicationScope.launch {
            // Re-arm the widget-only refresh chain when a schedule boundary
            // time changes. WidgetInputs deliberately excludes the schedule (a
            // schedule edit doesn't repaint the launcher), so the repaint
            // observer above never sees it — but the chain's armed alarm would
            // otherwise sit on the *old* boundary until its next fire, and
            // with delivery disabled a widget could miss the newly configured
            // boundary entirely. Same process-scoped pattern as above:
            // schedule edits only happen while the app is foregrounded.
            settingsRepository.preferences
                .distinctUntilChangedBy { it.schedule.time to it.tonightSchedule.time }
                .withIndex()
                .collect { (index, prefs) ->
                    // The first value is the schedule as it stands at start,
                    // which the initial scheduling pass below reconciles.
                    if (index > 0) try {
                        // Whatever is armed points at the *old* boundary time,
                        // so it is replaced — unless one is genuinely in flight
                        // right now, which the reconcile measures against the
                        // times just chosen. That alarm fires within moments and
                        // re-arms itself on the new schedule, so preserving it
                        // costs nothing and canceling it would drop the fetch
                        // for the window it was about to open.
                        reconcileWidgetRefreshChain(this@ClothesCastApplication, prefs)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        // Non-fatal: the chain re-arms itself from fresh prefs
                        // on its next fire, render, or app start anyway.
                        DiagLog.w(TAG, t, "Widget refresh chain re-arm after schedule change failed")
                    }
                    _scheduleBoundariesHandled.value = prefs.schedule.time to prefs.tonightSchedule.time
                }
        }
        applicationScope.launch {
            // Alerts follow the forecast: each new forecast (a refresh, or one
            // for another place) asks for an alerts check under the on-screen
            // rule, so alerts are never staler than the forecast beside them
            // (docs/ALERTS.md → Cadence, Location). The refresher decides: a
            // new place is due at once, which also clears the old place's
            // notifications; the same place only once the last check is an
            // hour old. An app open can check before the new forecast lands;
            // this catches the forecast when it does.
            combine(
                settingsRepository.preferences.map { it.weatherAlerts },
                insightCache.thisPeriod.map { snapshot -> snapshot?.let { it.location to it.generatedAt } },
            ) { on, forecast -> on to forecast }
                .distinctUntilChanged()
                .collect { (on, forecast) ->
                    try {
                        if (on && forecast?.first != null) {
                            WeatherAlertsScheduler.refreshOnScreen(this@ClothesCastApplication)
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        // The hourly check picks the new place up anyway.
                        DiagLog.w(TAG, t, "Alerts check after a new forecast failed to start")
                    }
                }
        }
        applicationScope.launch {
            // The alert settings are one of the shade's inputs: turning alerts
            // on or off, or a new "Notify me for", settles it at once
            // (WeatherAlertShade). Runs at start too, which covers a process
            // that died between a store write and its reconcile.
            settingsRepository.preferences
                .map { Triple(it.weatherAlerts, it.weatherAlertsNotifyLevel, it.timeFormat) }
                .distinctUntilChanged()
                .collect {
                    try {
                        weatherAlertShade.reconcile()
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        // The next check or app resume settles it anyway.
                        DiagLog.w(TAG, t, "Weather alert notifications after a settings change failed")
                    }
                }
        }
        initialSchedulingJob = applicationScope.launch {
            try {
                val prefs = settingsRepository.preferences.first()
                // Reconcile Locale.setDefault (process-scoped, lost on cold
                // start) and the API 33+ LocaleManager state with the
                // persisted Region. The pre-API-33 SharedPreferences cache is
                // already consulted by attachBaseContext above.
                AppLocale.apply(this@ClothesCastApplication, prefs.region)
                if (prefs.dailyEnabled) {
                    dailyAlarmScheduler.schedule(prefs.schedule, ForecastPeriod.TODAY)
                } else {
                    dailyAlarmScheduler.cancel(ForecastPeriod.TODAY)
                }
                if (prefs.tonightEnabled) {
                    dailyAlarmScheduler.schedule(prefs.tonightSchedule, ForecastPeriod.TONIGHT)
                } else {
                    dailyAlarmScheduler.cancel(ForecastPeriod.TONIGHT)
                }
                // The widget-only refresh chain rides the same schedule times
                // but is gated on widgets being placed, not on the delivery
                // toggles — see WidgetRefreshScheduler.
                reconcileWidgetRefreshChain(this@ClothesCastApplication, prefs)
                // The hourly weather alerts check runs only while alerts are on.
                WeatherAlertsScheduler.sync(this@ClothesCastApplication, prefs.weatherAlerts)
            } catch (t: Throwable) {
                DiagLog.e(TAG, t, "Initial alarm scheduling failed")
            }
        }
    }

    /**
     * Register a Firebase App Check provider so the TTS proxy can verify
     * that requests come from a genuine install of this app.
     *
     * The actual factory — Play Integrity in release, Firebase Debug
     * provider in debug — comes from [provideAppCheckProviderFactory],
     * which has variant-specific implementations in `app/src/debug/...`
     * and `app/src/release/...`. Keeps the debug-only
     * `firebase-appcheck-debug` class off the release compile classpath
     * (where it isn't available, since that dep is `debugImplementation`).
     *
     * Skipped entirely when FirebaseApp didn't initialise (CI builds
     * without `google-services.json`); in that case the planner also
     * sees `sharedPathEnabled = false` and falls back to BYOK semantics,
     * so a missing provider never surfaces at request time.
     */
    private fun initAppCheck() {
        if (com.google.firebase.FirebaseApp.getApps(this).isEmpty()) return
        try {
            com.google.firebase.appcheck.FirebaseAppCheck.getInstance()
                .installAppCheckProviderFactory(provideAppCheckProviderFactory(this))
        } catch (t: Throwable) {
            // Don't crash startup if App Check init fails (e.g. Play Integrity
            // unavailable on a GMS-less device). The planner's SHARED path
            // will then surface the SDK's own error at TTS request time,
            // which the Settings Test Voice catch-all already toasts.
            DiagLog.w(TAG, t, "App Check init failed; shared TTS may not work")
        }
    }

    companion object {
        private const val TAG = "ClothesCastApplication"

        // Only freeze a (near-)complete extended walk into GoogleForecastCache.
        // requestAllPages returns the pages gathered so far if a page fails
        // partway (PR #1084), so a transient mid-walk failure yields a
        // near-length series; caching that would keep week-ahead Google missing
        // for the whole 12 h TTL. 5 days clears a healthy 7-day walk (and a walk
        // that lost only its last page or two) while rejecting an early
        // truncation. A genuine sub-5-day success just re-walks on the next
        // refresh — safe.
        private const val MIN_CACHEABLE_EXTENDED_HOURS = 120

        private const val WEATHER_PROXY_FUNCTION = "weather"

        // Caches the proxy's series apart from any key's (whose fingerprint is
        // its ciphertext hash); any constant that isn't null does.
        private const val PROXY_FINGERPRINT = 0x50524f58
    }
}
