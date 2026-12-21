package app.clothescast.diag

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import app.clothescast.BuildConfig
import app.clothescast.ClothesCastApplication
import app.clothescast.R
import app.clothescast.core.domain.model.AccessoriesFormat
import app.clothescast.core.domain.model.PrecipTimeFormat
import app.clothescast.core.domain.model.BottomsFormat
import app.clothescast.core.domain.model.ClothesFormat
import app.clothescast.core.domain.model.ClothesRule
import app.clothescast.core.domain.model.ForecastSnapshot
import app.clothescast.core.domain.model.Insight
import app.clothescast.core.domain.model.Location
import app.clothescast.core.domain.model.PreambleVisibility
import app.clothescast.core.domain.model.RangeFormat
import app.clothescast.core.domain.model.Region
import app.clothescast.core.domain.model.TemperatureUnit
import app.clothescast.core.domain.model.UserPreferences
import app.clothescast.core.domain.model.symbol
import app.clothescast.core.domain.util.coRunCatching
import app.clothescast.data.SettingsRepository
import app.clothescast.insight.InsightFormatter
import com.mikelward.androidlog.DebugLog
import com.mikelward.androidlog.android.CollectedReport
import com.mikelward.androidlog.android.DebugReport
import com.mikelward.androidlog.android.ProcessExits
import com.mikelward.androidlog.android.ReportScreenshot
import com.mikelward.androidlog.android.ShareOutcome
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Builds a "paste-into-Claude" bug-report payload (version, device, settings,
 * the latest cached this-period + next-period ClothesCasts, recent log lines)
 * and hands it to the shared `androidlog` library's [DebugReport], which shares
 * it via the system chooser — with the current screen attached as a screenshot
 * — and copies the text to the clipboard as the paste fallback. The library
 * appends the previous run's log (the last crash, if any), holds the whole
 * report to a size that survives being pasted, and deletes nothing on a share.
 */
object BugReport {
    private const val FILE_PROVIDER_AUTHORITY_SUFFIX = ".fileprovider"
    private val TIMESTAMP_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z").withZone(ZoneId.systemDefault())

    /** Cap for an exception message quoted into the collection-failure fallback. */
    private const val MAX_FAILURE_MESSAGE_CHARS = 300

    /** Room kept beside the log's lines for its heading and the truncation line. */
    private const val SECTION_FRAMING_CHARS = 200

    /** The least room the newest log lines keep beside a whole process-exit batch. */
    private const val MIN_RECENT_LOG_CHARS = 1_000

    /**
     * Ceiling for the structured section (build, device, settings, ClothesCasts),
     * so a long clothes-rule list can't crowd the log out. It degrades most
     * gracefully — a settings dump reads fine truncated, a truncated log tail
     * loses events.
     *
     * The library holds a whole report to [DebugReport.MAX_REPORT_CHARS], which
     * is what survives being pasted, and this app's section to
     * [DebugReport.APP_SECTION_CHARS] of it; past that the section is cut from
     * the middle, which here would be the end of the settings and the start of
     * the log. So the head is bounded here and the log takes the room it
     * leaves ([assembleSection]).
     *
     * Derived, not fixed, so the log always holds a whole process-exit batch
     * (`ProcessExits.maxBatchChars()`, about 8,300 once an ANR's stuck frames
     * are pinned) and some recent lines beside it, however long the settings run
     * (Codex, PR #1277). That leaves the head about 4,500; the usual one runs
     * 3-4 KB, so this cuts only an outlier. Read only on the normal path, never
     * by the collection-failure fallback.
     */
    private val maxStructuredChars: Int by lazy {
        DebugReport.APP_SECTION_CHARS - SECTION_FRAMING_CHARS - ProcessExits.maxBatchChars() - MIN_RECENT_LOG_CHARS
    }

    /**
     * Room kept for the collection-failure fallback's own lines ahead of its
     * log: version, Android and the clipped failure.
     */
    private const val FALLBACK_HEAD_CHARS = 1_000

    /**
     * Captures the screen, builds the text payload, and hands both to the shared
     * library's [DebugReport] to copy to the clipboard and fire the share-sheet
     * chooser. When [includeScreenshot] is true (the default) the current window
     * is grabbed and passed as a PNG `content://` URI so the report shows what
     * the user was looking at; when it's false (or the capture fails) the report
     * shares text-only. The library holds the whole report to a size that
     * survives being pasted ([assembleSection] fits this app's part of it).
     *
     * The library reads and appends the previous run's log to the report and
     * deletes nothing on a share: `ACTION_SEND` gives no delivery or selection
     * callback, so whether the report was sent is unknowable, and the runs stay
     * under the log's own retention. Once the copy lands on the clipboard, which
     * the user can still get at, the library lowers the post-crash banner (via
     * [DiagLog.unacknowledgedCrash]); a share that reached nobody leaves it up
     * for a retry — the banner is driven by the library's crash state, not by
     * this return.
     *
     * Returns whether a delivery route landed at all (`SHARED` or `COPIED_ONLY`,
     * not `FAILED`), used only to decide whether to warn the user that nothing
     * happened. It is **not** a retention signal: `SHARED` reports a launched
     * chooser even if the clipboard write failed, so callers that need "the user
     * can still get at this" must read the library's crash state, not this.
     *
     * [mainDispatcher], [payloadCollect], [screenshotCapture], [collectReport]
     * and [deliverReport] are injectable test seams (production uses the
     * defaults): the payload build, the screenshot capture and the delivery each
     * fail on their own, and every one has to be drivable in a test without a
     * real window, `ClipboardManager`, or share target.
     */
    internal suspend fun share(
        activity: Activity,
        includeScreenshot: Boolean = true,
        mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
        payloadCollect: suspend (Context, ClothesCastApplication) -> String = ::buildPayload,
        screenshotCapture: suspend (Activity) -> Uri? = ::captureAndPersistScreenshot,
        collectReport: (buildText: () -> String) -> CollectedReport = ::collectViaLibrary,
        deliverReport: (Context, CollectedReport, Uri?) -> ShareOutcome = ::deliverViaLibrary,
    ): Boolean {
        val app = activity.application as? ClothesCastApplication
        val report: CollectedReport = withContext(Dispatchers.IO) {
            // Off the main thread: the payload reads preferences, the insight
            // cache and settings from disk, and collectReport reads the prior
            // run's files — and share() is launched from a UI tap, where blocking
            // janks the frame the share sheet animates in over.
            //
            // The whole collection is contained — this app's own build *and* the
            // library hand-off that reads the prior run — so a failure while
            // inspecting that state can never itself crash the application-scope
            // coroutine this share runs in. A report is most useful after
            // something has already gone wrong; the reporting must not become the
            // next wrong thing. coRunCatching rethrows cancellation.
            coRunCatching {
                val section =
                    if (app == null) error("no ClothesCastApplication") else payloadCollect(activity, app)
                // The library appends the prior run itself, so the report it
                // carries and the crash banner it lowers on a landed copy cannot
                // come apart.
                collectReport { section }
            }.getOrElse { t ->
                DiagLog.w("BugReport", t, "report collection failed")
                // Last resort with no sink: the library never reads a prior run
                // it was not given, so this cannot repeat a failure that came
                // from reading one. Still carries the in-memory log tail, which
                // is the diagnostic the report exists for.
                DebugReport.collect(DiagLog.log, sink = null) { buildFallbackPayload(t) }
            }
        }
        // The clipboard / chooser hand-off touches the Activity, so it is pinned to the main
        // thread — the payload build above hopped to IO and its continuation must not leave this
        // on a worker thread. The screenshot capture is called from here but hops to IO itself
        // (the shared helper is blocking), so it doesn't hold the main thread.
        return withContext(mainDispatcher) {
            val screenshotUri: Uri? = if (includeScreenshot) screenshotCapture(activity) else null
            // Guarded: deliverReport is an injectable seam, and share() runs in a
            // caller's coroutine scope where an escaping throwable would take the
            // app down with it — the one thing a bug-report path must never do.
            val outcome = runCatching { deliverReport(activity, report, screenshotUri) }
                .onFailure { DiagLog.w("BugReport", it, "report delivery threw") }
                .getOrDefault(ShareOutcome.FAILED)
            // Neither route landed: the tap would otherwise do nothing visible at
            // all — no chooser, nothing on the clipboard — and the user would
            // retry into the same silence. Say so instead.
            if (outcome == ShareOutcome.FAILED) notifyShareFailed(activity)
            // Whether anything was delivered at all — not a retention signal (see
            // the doc). The library lowers the crash banner on the clipboard copy
            // alone.
            outcome != ShareOutcome.FAILED
        }
    }

    /**
     * Builds the [CollectedReport] the library delivers, from [DiagLog]'s
     * recording core and its persisted sink: the library reads and appends the
     * previous run, and lowers the crash banner once the copy lands. A
     * test with no installed sink appends nothing, which is the right answer
     * there. A seam so a test can build a report without touching disk.
     */
    private fun collectViaLibrary(buildText: () -> String): CollectedReport =
        DebugReport.collect(
            log = DiagLog.log,
            sink = DiagLog.files,
            heading = "--- Previous run (last crash, if any) ---",
            buildPayload = buildText,
        )

    /**
     * Hands the report and its optional screenshot to the shared library, which
     * copies the text to the clipboard, opens the chooser, and lowers the crash
     * banner once the copy lands. The subject, chooser title and clipboard
     * label are this app's own strings — the library takes them as arguments, so
     * it needs no resources of its own.
     *
     * The share runs on the application scope, so it can outlive the screen that
     * started it. Starting an activity from a torn-down one targets a dead
     * token, so a finished [Activity] is swapped for the application context —
     * the library launches the chooser with `NEW_TASK` regardless, so it still
     * opens. [context] is the reporting [Activity] in production.
     */
    private fun deliverViaLibrary(context: Context, report: CollectedReport, screenshot: Uri?): ShareOutcome {
        val launchContext =
            (context as? Activity)?.takeUnless { it.isFinishing || it.isDestroyed }
                ?: context.applicationContext
        return DebugReport.deliver(
            context = launchContext,
            log = DiagLog.log,
            report = report,
            subject = "ClothesCast bug report — ${BuildConfig.VERSION_NAME}",
            chooserTitle = "Share bug report",
            clipboardLabel = "ClothesCast bug report",
            screenshot = screenshot,
        )
    }

    /**
     * The report to fall back on when collecting the real one threw. Deliberately
     * tiny and dependency-free — it reads nothing off disk, because a disk read
     * is what most plausibly just failed — but it still carries the in-memory log
     * tail, which is the diagnostic the report exists for. Without it the
     * fallback would be four lines that say nothing about what went wrong, on the
     * one path that only runs when something already has.
     */
    private fun buildFallbackPayload(failure: Throwable): String = buildString {
        appendLine("ClothesCast bug report")
        appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        // The message is clipped: an exception can carry a whole response body
        // or a serialized value, and an unbounded fallback would blow the very
        // ceiling this path exists to stay under — on the one path that runs
        // when the normal report couldn't even be built.
        val why = failure.message?.take(MAX_FAILURE_MESSAGE_CHARS)
        appendLine("Report collection failed: ${failure.javaClass.name}" + (why?.let { ": $it" } ?: ""))
        // If reading the log fails too — plausible, since the same storage
        // problem could be behind both — say so in the report. Falling through
        // to the empty-log sentinel would tell the reader "nothing was logged"
        // when the truth is "the log couldn't be read," and lose the second
        // failure entirely.
        val recent = runCatching { reportLogLines(budgetChars = DebugReport.APP_SECTION_CHARS - FALLBACK_HEAD_CHARS) }
            .onFailure {
                DiagLog.w("BugReport", it, "log snapshot failed while building the fallback report")
                appendLine("Recent log unavailable: ${it.javaClass.name}")
            }
            .getOrDefault(emptyList())
        append(renderRecentLog(recent))
    }

    /** Tells the user a share reached neither the chooser nor the clipboard. */
    private fun notifyShareFailed(context: Context) {
        // Logged, not swallowed: this is the last user-visible fallback after
        // both delivery routes already failed, so if it throws too the tap does
        // nothing at all — and the log is then the only place that can say why.
        runCatching {
            Toast.makeText(context, R.string.bug_report_share_failed, Toast.LENGTH_LONG).show()
        }.onFailure { DiagLog.w("BugReport", it, "share-failed notice could not be shown") }
    }

    private suspend fun buildPayload(context: Context, app: ClothesCastApplication): String {
        // coRunCatching, not runCatching: these reads suspend, and the stdlib
        // form would swallow a cancellation of the sharing coroutine and keep
        // building (and then sharing) a gutted report from a cancelled scope.
        val prefs = coRunCatching { app.settingsRepository.preferences.first() }.getOrNull()
        val geminiKeyConfigured = coRunCatching {
            app.secureKeyStore.geminiKeyConfiguredFlow.first()
        }.getOrDefault(false)
        val mqttPasswordConfigured = coRunCatching {
            app.secureKeyStore.mqttPasswordConfiguredFlow.first()
        }.getOrDefault(false)
        val mqttPublishStatus = coRunCatching {
            app.settingsRepository.mqttPublishStatus.first()
        }.getOrNull()
        val castStatus = coRunCatching {
            app.settingsRepository.castStatus.first()
        }.getOrNull()
        val thisSnapshot = coRunCatching {
            app.insightCache.thisPeriod.first()
        }.getOrNull()
        val nextSnapshot = coRunCatching {
            app.insightCache.nextPeriod.first()
        }.getOrNull()
        val thisPeriod = if (thisSnapshot != null && prefs != null) {
            coRunCatching { app.deriveInsight(thisSnapshot, prefs).insight }.getOrNull()
        } else null
        val nextPeriod = if (nextSnapshot != null && prefs != null) {
            coRunCatching { app.deriveInsight(nextSnapshot, prefs).insight }.getOrNull()
        } else null
        val now = TIMESTAMP_FORMAT.format(Instant.now())

        val head = buildString {
            appendLine("ClothesCast bug report")
            appendLine("Captured: $now")
            appendLine()
            appendLine("--- Build ---")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Build type: ${BuildConfig.BUILD_TYPE}")
            appendLine("Application id: ${BuildConfig.APPLICATION_ID}")
            appendLine()
            appendLine("--- Device ---")
            appendLine("Model: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Locale: ${Locale.getDefault().stripExtensions().toLanguageTag()}")
            appendLine()
            appendLine("--- Settings ---")
            if (prefs == null) {
                appendLine("(failed to read preferences)")
            } else {
                appendPreferences(prefs, mqttPasswordConfigured, mqttPublishStatus, castStatus)
            }
            appendLine("API keys: Gemini=${if (geminiKeyConfigured) "set" else "unset"}")
            appendLine()
            appendLine("--- Current ClothesCasts ---")
            val region = prefs?.region ?: Region.SYSTEM
            val tempUnit = prefs?.temperatureUnit ?: TemperatureUnit.CELSIUS
            val rangeFormat = prefs?.rangeFormat ?: RangeFormat.DEGREES
            val clothesFormat = prefs?.clothesFormat ?: ClothesFormat.ITEMS
            val bottomsFormat = prefs?.bottomsFormat ?: BottomsFormat.IF_GARMENTS
            val accessoriesFormat = prefs?.accessoriesFormat ?: AccessoriesFormat.ALWAYS
            val precipTimeFormat = prefs?.precipTimeFormat ?: PrecipTimeFormat.NONE
            val periodPreamble = prefs?.periodPreamble ?: PreambleVisibility.ALWAYS
            val wearPreamble = prefs?.wearPreamble ?: PreambleVisibility.ALWAYS
            appendInsight("This period", thisPeriod, thisSnapshot, prefs, context, region, tempUnit, rangeFormat, clothesFormat, bottomsFormat, accessoriesFormat, precipTimeFormat, periodPreamble, wearPreamble)
            appendInsight("Next period", nextPeriod, nextSnapshot, prefs, context, region, tempUnit, rangeFormat, clothesFormat, bottomsFormat, accessoriesFormat, precipTimeFormat, periodPreamble, wearPreamble)
        }
        return assembleSection(head)
    }

    /**
     * Joins this app's own sections — the structured head, bounded to
     * [maxStructuredChars], and then the recent log in whatever room the head
     * left of [DebugReport.APP_SECTION_CHARS]. The previous run's log is
     * appended after this by the shared library, inside its own share of the
     * report.
     *
     * Prefix-truncating the assembled section would drop the log — appended last
     * — exactly when a long settings dump is what pushed it over, losing the
     * diagnostic the report exists for. Visible for tests.
     */
    internal fun assembleSection(head: String, log: DebugLog = DiagLog.log): String {
        val boundedHead = if (head.length > maxStructuredChars) {
            head.take(maxStructuredChars) + "\n…(details truncated to keep the report shareable)\n"
        } else {
            head
        }
        val logBudget = DebugReport.APP_SECTION_CHARS - boundedHead.length - SECTION_FRAMING_CHARS
        return boundedHead + renderRecentLog(reportLogLines(log, logBudget))
    }

    /**
     * This run's log as both report paths read it, in one read: the ring's
     * newest lines, preceded by the pinned lines they no longer carry, within
     * [budgetChars] together ([DebugReport.logLines]).
     *
     * The pinned lines are the start-up record of why earlier processes ended
     * ([logRecentProcessExits]). They are written once, so a busy run evicts
     * them from the ring long before the user shares a report; reading the ring
     * alone would lose exactly the lines written to explain a death. The
     * library holds room for a whole process-exit batch ahead of the recent
     * lines; this app logs its exits with the library's defaults, so the
     * library's own reserve is the right one (it grew past the 3,000 this app
     * once fixed when it began pinning an ANR's stuck main-thread frames).
     */
    internal fun reportLogLines(
        log: DebugLog = DiagLog.log,
        budgetChars: Int = DebugReport.APP_SECTION_CHARS,
    ): List<String> = DebugReport.logLines(log, budgetChars)

    /**
     * The "Recent log" section, from lines [reportLogLines] has already
     * bounded. Shared with the collection-failure fallback, which needs it most.
     */
    private fun renderRecentLog(recent: List<String>): String = buildString {
        appendLine(
            "--- Recent log (${recent.size} lines, newest last; older lines are dropped " +
                "to keep the report shareable) ---",
        )
        if (recent.isEmpty()) {
            appendLine("(no captured log lines)")
        } else {
            recent.forEach { appendLine(it) }
        }
    }

    private fun StringBuilder.appendPreferences(
        prefs: UserPreferences,
        mqttPasswordConfigured: Boolean,
        mqttPublishStatus: SettingsRepository.MqttPublishStatus?,
        castStatus: SettingsRepository.CastStatus?,
    ) {
        appendLine("Region: ${prefs.region.name} (${prefs.region.bcp47 ?: "system"})")
        appendLine("Temperature unit: ${prefs.temperatureUnit.name}")
        appendLine("Wind speed unit: ${prefs.windSpeedUnit.name}")
        appendLine("Daily enabled: ${prefs.dailyEnabled}")
        appendLine("Schedule: ${prefs.schedule.time} ${prefs.schedule.days.sorted()} (${prefs.schedule.zoneId})")
        appendLine("Tonight enabled: ${prefs.tonightEnabled}")
        appendLine("Tonight schedule: ${prefs.tonightSchedule.time} ${prefs.tonightSchedule.days.sorted()}")
        appendLine("Tonight notify only on events: ${prefs.tonightNotifyOnlyOnEvents}")
        appendLine("Daily mention evening events: ${prefs.dailyMentionEveningEvents}")
        appendLine("Clothes mention mode: ${prefs.clothesMentionMode}")
        appendLine("Range format: ${prefs.rangeFormat}")
        appendLine("Bottoms format: ${prefs.bottomsFormat}")
        appendLine("Accessories format: ${prefs.accessoriesFormat}")
        appendLine("Precipitation time: ${prefs.precipTimeFormat}")
        appendLine("Delta threshold: ${prefs.deltaThresholdC?.let { "${it}C" } ?: "off"}")
        appendLine("Delta format: ${prefs.deltaFormat}")
        appendLine("Delivery (morning): ${prefs.deliveryMode}")
        appendLine("Delivery (tonight): ${prefs.tonightDeliveryMode}")
        appendLine("TTS engine: ${prefs.ttsEngine}")
        appendLine("Voice locale: ${prefs.voiceLocale}")
        appendLine("Gemini voice: ${prefs.geminiVoice}")
        appendLine("TTS style: ${prefs.ttsStyle}")
        appendLine("Device voice: ${prefs.deviceVoice ?: "(auto)"}")
        appendLine("Use device location: ${prefs.useDeviceLocation}")
        val locDesc = prefs.location?.let(::locationDescription) ?: "(unset)"
        appendLine("Location: $locDesc")
        appendLine("Calendar access: ${prefs.calendarEnabled}")
        appendLine("Use calendar events: ${prefs.useCalendarEvents}")
        appendLine("Clothes rules (${prefs.clothesRules.size}):")
        prefs.clothesRules.forEach { appendLine("  - ${describeRule(it)}") }
        appendMqttSettings(prefs, mqttPasswordConfigured, mqttPublishStatus)
        appendCastSettings(prefs, castStatus)
    }

    /**
     * The effective topic and where it comes from: a typed override (no
     * suffix), the Smart Home name, or the default when neither is set.
     */
    /**
     * "lat, lon — name", with a "(mock)" suffix when the fix came from a
     * mock-location app, since a mocked fix explains forecasts and "than
     * yesterday" deltas for a place the user isn't.
     */
    internal fun locationDescription(loc: Location): String {
        val name = loc.displayName ?: "(unnamed)"
        val mock = if (loc.isMock) " (mock)" else ""
        return "%.2f, %.2f — %s%s".format(Locale.US, loc.latitude, loc.longitude, name, mock)
    }

    internal fun mqttTopicLine(prefs: UserPreferences): String {
        val source = when {
            prefs.mqttTopicOverride != null -> ""
            prefs.customName != null -> " (from name)"
            else -> " (default)"
        }
        return "MQTT topic: ${prefs.mqttTopic}$source"
    }

    private fun StringBuilder.appendMqttSettings(
        prefs: UserPreferences,
        mqttPasswordConfigured: Boolean,
        mqttPublishStatus: SettingsRepository.MqttPublishStatus?,
    ) {
        appendLine("MQTT bridge enabled: ${prefs.mqttBridgeEnabled}")
        appendLine("MQTT skip phone speech: ${prefs.mqttSkipPhoneSpeech}")
        val hostLine = prefs.mqttHost?.takeIf { it.isNotBlank() }?.let { "$it:${prefs.mqttPort}" }
            ?: "(unset)"
        appendLine("MQTT broker: $hostLine")
        appendLine("MQTT TLS: ${prefs.mqttUseTls}")
        appendLine(mqttTopicLine(prefs))
        appendLine("MQTT username: ${if (!prefs.mqttUsername.isNullOrBlank()) "set" else "unset"}")
        appendLine("MQTT password: ${if (mqttPasswordConfigured) "set" else "unset"}")
        val statusLine = when {
            mqttPublishStatus == null -> "(no publish attempted)"
            mqttPublishStatus.errorMessage == null -> "success at ${formatTimestamp(mqttPublishStatus.recordedAtMs)}"
            else -> "failed at ${formatTimestamp(mqttPublishStatus.recordedAtMs)} — ${mqttPublishStatus.errorMessage}"
        }
        appendLine("MQTT last publish: $statusLine")
        if (mqttPublishStatus != null &&
            mqttPublishStatus.errorMessage != null &&
            mqttPublishStatus.lastSuccessAtMs > 0L
        ) {
            appendLine("MQTT last success: ${formatTimestamp(mqttPublishStatus.lastSuccessAtMs)}")
        }
    }

    private fun StringBuilder.appendCastSettings(
        prefs: UserPreferences,
        castStatus: SettingsRepository.CastStatus?,
    ) {
        appendLine("Cast enabled: ${prefs.castEnabled}")
        appendLine("Cast morning: ${prefs.castMorning}")
        appendLine("Cast tonight: ${prefs.castTonight}")
        appendLine("Cast skip phone speech: ${prefs.castSkipPhoneSpeech}")
        val display = prefs.castRouteName?.takeIf { it.isNotBlank() }
            ?: prefs.castRouteId?.let { "(unnamed, id=$it)" }
            ?: "(unset)"
        appendLine("Cast display: $display")
        val statusLine = when {
            castStatus == null -> "(no cast attempted)"
            castStatus.errorMessage == null -> "fetched at ${formatTimestamp(castStatus.recordedAtMs)}"
            else -> "failed at ${formatTimestamp(castStatus.recordedAtMs)} — ${castStatus.errorMessage}"
        }
        appendLine("Cast last attempt: $statusLine")
        // Both highwater timestamps are reported independently so a
        // triage reader can immediately see "published at X but the
        // display never fetched (fetched stays at 0 or stale)" — the
        // firewall-between-display-and-phone failure mode the in-app
        // status row now surfaces.
        if (castStatus != null && castStatus.lastPublishedAtMs > 0L) {
            appendLine("Cast last published: ${formatTimestamp(castStatus.lastPublishedAtMs)}")
        }
        if (castStatus != null && castStatus.lastFetchedAtMs > 0L) {
            appendLine("Cast last fetched: ${formatTimestamp(castStatus.lastFetchedAtMs)}")
        }
    }

    private fun formatTimestamp(epochMs: Long): String =
        TIMESTAMP_FORMAT.format(Instant.ofEpochMilli(epochMs))

    /**
     * Humanises age relative to now so a glance at the bug report tells you
     * whether the prose was rendered fresh during this run (seconds old) or
     * served from cache (hours / days). Stops at days because anything older
     * is already obviously stale.
     */
    internal fun humanAge(generatedAt: Instant, now: Instant = Instant.now()): String {
        val d = Duration.between(generatedAt, now)
        if (d.isNegative) return "in the future"
        val seconds = d.seconds
        return when {
            seconds < 60 -> "${seconds}s ago"
            seconds < 3600 -> "${d.toMinutes()}m ago"
            seconds < 86_400 -> "${d.toHours()}h ago"
            else -> "${d.toDays()}d ago"
        }
    }

    private fun describeRule(rule: ClothesRule): String =
        "${rule.item.itemKey} when ${describeCondition(rule.condition)}"

    private fun describeCondition(c: ClothesRule.Condition): String = when (c) {
        is ClothesRule.TemperatureBelow -> "feelsLikeMin < ${c.value}${c.unit.symbol()}"
        is ClothesRule.TemperatureAbove -> "feelsLikeMax > ${c.value}${c.unit.symbol()}"
        is ClothesRule.PrecipitationProbabilityAbove -> "precipMaxPct > ${c.percent}"
        is ClothesRule.SnowProbabilityAbove -> "precipMaxPct > ${c.percent} && snow"
    }

    private fun StringBuilder.appendInsight(
        label: String,
        insight: Insight?,
        snapshot: ForecastSnapshot?,
        prefs: UserPreferences?,
        context: Context,
        region: Region,
        temperatureUnit: TemperatureUnit,
        rangeFormat: RangeFormat,
        clothesFormat: ClothesFormat,
        bottomsFormat: BottomsFormat,
        accessoriesFormat: AccessoriesFormat,
        precipTimeFormat: PrecipTimeFormat,
        periodPreamble: PreambleVisibility,
        wearPreamble: PreambleVisibility,
    ) {
        appendLine("$label:")
        if (insight == null) {
            appendLine("  (no cached insight)")
        } else {
            val prose = runCatching {
                InsightFormatter.forRegion(context, region, temperatureUnit, rangeFormat, clothesFormat, bottomsFormat, accessoriesFormat, precipTimeFormat, periodPreamble, wearPreamble)
                    .format(insight.summary)
            }
                .getOrElse { "(prose render failed: ${it.javaClass.simpleName})" }
            appendLine("  Prose: $prose")
            appendLine("  Generated: ${insight.generatedAt} (${humanAge(insight.generatedAt)})")
            appendLine("  For date: ${insight.forDate}")
            insight.confidence?.let {
                appendLine("  Confidence: ${it.level} (tempSpread=${it.tempSpreadC}°C, " +
                    "precipSpread=${it.precipSpreadPp}pp, ${it.modelsConsulted.size} models)")
            }
            if (insight.googleForecastFailed) appendLine("  Google forecast: request failed")
            insight.outfit?.let { appendLine("  Outfit: ${it.top} + ${it.bottom}") }
            insight.nextOutfit?.let { appendLine("  Next outfit: ${it.top} + ${it.bottom}") }
            appendLine("  Has events: ${insight.hasEvents}")
            if (insight.recommendedItems.isNotEmpty()) {
                appendLine("  Recommended items: ${insight.recommendedItems.joinToString(", ")}")
            }
            if (insight.hourly.isNotEmpty()) {
                appendLine("  Hourly (${insight.hourly.size} entries) feels-like min/max: " +
                    "%.1f / %.1f °C".format(
                        Locale.US,
                        insight.hourly.minOf { it.feelsLikeC },
                        insight.hourly.maxOf { it.feelsLikeC },
                    ))
            }
        }
        snapshot?.let { appendSnapshotDebug(it, prefs) }
        appendLine()
    }

    private fun StringBuilder.appendSnapshotDebug(
        snapshot: ForecastSnapshot,
        prefs: UserPreferences?,
    ) {
        snapshot.location?.let { loc ->
            appendLine("  Snapshot location: ${locationDescription(loc)}")
        }
        val historic = snapshot.historicYesterday
        if (historic != null) {
            val expected = snapshot.bundle.today.date.minusDays(1)
            val freshness = if (historic.date == expected) "matches" else "stale (expected $expected)"
            appendLine("  Historic yesterday (${historic.date}, $freshness) feels-like min/max: " +
                "%.1f / %.1f °C".format(
                    Locale.US, historic.feelsLikeMinC, historic.feelsLikeMaxC,
                ))
        } else {
            appendLine("  Historic yesterday: (none recorded — delta falls back to upstream)")
        }
        val yesterday = snapshot.bundle.yesterday
        appendLine("  Yesterday (${yesterday.date}) feels-like min/max: " +
            "%.1f / %.1f °C (24h aggregate)".format(
                Locale.US, yesterday.feelsLikeMinC, yesterday.feelsLikeMaxC,
            ))
        if (yesterday.hourly.isEmpty()) {
            appendLine("  Yesterday hourly: 0 entries")
        } else {
            appendLine("  Yesterday hourly: ${yesterday.hourly.size} entries, " +
                "${yesterday.hourly.first().time}..${yesterday.hourly.last().time}, " +
                "feels-like min/max %.1f / %.1f °C".format(
                    Locale.US,
                    yesterday.hourly.minOf { it.feelsLikeC },
                    yesterday.hourly.maxOf { it.feelsLikeC },
                ))
            val morningStart = prefs?.schedule?.time
            val eveningEnd = prefs?.tonightSchedule?.time
            if (morningStart != null && eveningEnd != null && morningStart.isBefore(eveningEnd)) {
                val slice = yesterday.hourly.filter { it.time >= morningStart && it.time < eveningEnd }
                if (slice.isEmpty()) {
                    appendLine("    daytime [$morningStart..$eveningEnd) slice: 0 entries " +
                        "(delta falls back to 24h aggregate)")
                } else {
                    appendLine("    daytime [$morningStart..$eveningEnd) slice: ${slice.size} entries, " +
                        "feels-like min/max %.1f / %.1f °C".format(
                            Locale.US,
                            slice.minOf { it.feelsLikeC },
                            slice.maxOf { it.feelsLikeC },
                        ))
                }
            }
        }
    }

    private suspend fun captureAndPersistScreenshot(activity: Activity): Uri? =
        withContext(Dispatchers.IO) {
            // The shared androidlog ReportScreenshot does the PixelCopy shot of the Activity's own
            // window (which excludes the consent/other dialogs' separate windows), the off-main
            // buffer, the age-based prune of older captures, and the recycle — returning the PNG
            // file, or null (a finished window, a failed copy, a persist error) for a text-only
            // report. It is blocking, so it runs off the main thread here.
            val file = ReportScreenshot.capture(
                activity,
                File(activity.cacheDir, SCREENSHOT_DIR_NAME),
                DiagLog.log,
            ) ?: return@withContext null
            // The app mints the FileProvider URI — the provider and its authority are the app's.
            bugReportScreenshotUri(file, DiagLog.log) {
                FileProvider.getUriForFile(activity, activity.packageName + FILE_PROVIDER_AUTHORITY_SUFFIX, it)
            }
        }

    /**
     * Turns a captured screenshot [file] into a shareable `content://` URI, degrading to `null` — a
     * text-only report, never a dropped share — rather than letting a `FileProvider` failure escape
     * the application-scoped share coroutine and crash it. The app mints the URI (the provider and
     * its authority are the app's), so this guard lives here rather than in the shared capture that
     * replaced the app-local one. [mint] is `FileProvider.getUriForFile` in production, injected so
     * the fallback is testable without a real provider; the orphaned PNG is best-effort deleted (the
     * shared capture's age-prune is the backstop). Visible for tests.
     */
    internal fun bugReportScreenshotUri(file: File, log: DebugLog, mint: (File) -> Uri): Uri? =
        try {
            mint(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warning("bug report: screenshot URI could not be built: %s", e.javaClass.simpleName)
            file.delete()
            null
        }

}

/** Cache subdirectory holding the captures attached to bug reports; see `@xml/file_paths`. */
private const val SCREENSHOT_DIR_NAME = "bug-reports"

/** Walks the [ContextWrapper] chain to find the host [Activity], or returns null. */
fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
