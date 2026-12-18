package app.clothescast.ui.settings

import app.clothescast.data.AlertsCheckOutcome
import app.clothescast.data.SignedInGoogleAccount
import androidx.compose.foundation.layout.Box
import java.time.Instant
import app.clothescast.sync.SettingsSyncView
import app.clothescast.sync.SettingsSyncStatus
import app.clothescast.data.WeatherAlertsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import app.clothescast.core.domain.model.DEFAULT_APP_FONT_SCALE
import com.mikelward.androidzoom.FontSizeSettings
import com.mikelward.androidzoom.compose.rememberFontSizeState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.clothescast.R
import app.clothescast.core.data.weather.AlertsCoverage
import app.clothescast.core.data.weather.GoogleWeatherProbe
import app.clothescast.core.domain.model.BandClause
import app.clothescast.core.domain.model.AccessoriesFormat
import app.clothescast.core.domain.model.PrecipTimeFormat
import app.clothescast.core.domain.model.AlertNotifyLevel
import app.clothescast.core.domain.model.BottomsFormat
import app.clothescast.core.domain.model.ClothesClause
import app.clothescast.core.domain.model.ClothesFormat
import app.clothescast.core.domain.model.DeltaFormat
import app.clothescast.core.domain.model.ClothesMentionMode
import app.clothescast.core.domain.model.ClothesRule
import app.clothescast.core.domain.model.ColorPalette
import app.clothescast.core.domain.model.HomeSection
import app.clothescast.core.domain.model.DeliveryMode
import app.clothescast.core.domain.model.DeltaClause
import app.clothescast.core.domain.model.EventKind
import app.clothescast.core.domain.model.ForecastPeriod
import app.clothescast.core.domain.model.Garment
import app.clothescast.core.domain.model.WindSpeedUnit
import app.clothescast.core.domain.model.WindSpeedUnitSetting
import app.clothescast.core.domain.model.ForecastModel
import app.clothescast.core.domain.model.HolidayCatalog
import app.clothescast.core.domain.model.HolidayCountrySelection
import app.clothescast.core.domain.model.HolidayId
import app.clothescast.core.domain.model.HolidayOverride
import app.clothescast.core.domain.model.InsightSummary
import app.clothescast.core.domain.model.Location
import app.clothescast.core.domain.model.OutfitSuggestion
import app.clothescast.core.domain.model.PrecipClause
import app.clothescast.core.domain.model.PrecipLikelihood
import app.clothescast.core.domain.model.PreambleVisibility
import app.clothescast.core.domain.model.RangeFormat
import app.clothescast.core.domain.model.Region
import app.clothescast.core.domain.model.Schedule
import app.clothescast.core.domain.model.TemperatureBand
import app.clothescast.core.domain.model.TemperatureUnit
import app.clothescast.core.domain.model.TemperatureUnitSetting
import app.clothescast.core.domain.model.ThemeMode
import app.clothescast.core.domain.model.TimeFormat
import app.clothescast.core.domain.model.TimeFormatSetting
import app.clothescast.core.domain.model.TtsEngine
import app.clothescast.core.domain.model.TtsStyle
import app.clothescast.core.domain.model.UpcomingCalendarEvent
import app.clothescast.core.domain.model.UserPreferences
import app.clothescast.core.domain.model.VoiceLocale
import app.clothescast.core.domain.model.WeatherCondition
import app.clothescast.discovery.DiscoveredService
import app.clothescast.discovery.ServiceType
import app.clothescast.ui.theme.ClothesCastTheme
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.util.withJson
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

//
// Preview wrappers for the Settings screens. Same pattern as `TodayPreviews.kt`:
// each `@Preview internal fun` is rendered both in Studio's design pane and in
// the Roborazzi snapshot test in `app/src/test`.
//
// One preview per sub-page in its default state. The settings sub-pages don't
// have many distinct visual states worth capturing (most variation is text
// copy and pickers nested in dialogs), so the snapshots here are first and
// foremost a layout-regression net for the cards / rows / FlowRow chip wraps.
//

@Composable
private fun SettingsFrame(fontScale: Float? = null, content: @Composable () -> Unit) {
    // Inspection mode, exactly as Android Studio's @Preview pane does it and as
    // Today's preview frame already did. It is what the banner wrappers' own
    // LocalInspectionMode guards are for: a banner that collects lifecycle-aware
    // flows has no main dispatcher to collect on inside a preview capture, and
    // without this the settings root became uncapturable the moment one was
    // mounted on it. The stateless *Card variants carry no guard, so the banner
    // previews that render those directly are unaffected.
    CompositionLocalProvider(LocalInspectionMode provides true) {
        // A text-size state only where a preview asks for one, so the Display
        // card's slider shows and every other preview is drawn exactly as before.
        val fontSize = fontScale?.let {
            rememberFontSizeState(FontSizeSettings(scale = it), {}, {})
        }
        ClothesCastTheme(dynamicColor = false, fontSize = fontSize) {
            Surface { content() }
        }
    }
}

@Preview(name = "Settings · root list", widthDp = 360)
@Composable
internal fun SettingsRootPreview() {
    SettingsFrame {
        SettingsRoot(
            useDeviceLocation = false,
            scheduleEnabled = true,
            items = SettingsDest.entries.map { dest ->
                SettingsMenuItem(dest.titleRes, dest.subtitleRes) {}
            },
            padding = PaddingValues(0.dp),
            onOpenLocation = {},
        )
    }
}

@Preview(name = "Settings · signed in, settings synced", widthDp = 360)
@Composable
internal fun SettingsAccountSyncPreview() {
    SettingsFrame {
        Box(Modifier.padding(16.dp)) {
            GoogleAccountSection(
                account = SignedInGoogleAccount(email = "alice@example.com"),
                signedOutReason = R.string.settings_google_sign_in,
                enabled = true,
                onSignIn = {},
                onSignOut = {},
                onDeleteAccount = {},
                syncSwitch = {
                    SettingsSyncRow(
                        view = SettingsSyncView(
                            on = true,
                            status = SettingsSyncStatus.Synced(Instant.parse("2026-01-01T14:15:00Z")),
                        ),
                        enabled = true,
                        onChange = {},
                    )
                },
            )
        }
    }
}

@Preview(name = "Settings · Schedule", widthDp = 360)
@Composable
internal fun SettingsSchedulePreview() {
    SettingsFrame { ScheduleContentSample() }
}

// Same screen as SettingsSchedulePreview, but its snapshot is captured with
// POST_NOTIFICATIONS denied (see PreviewSnapshots) so it covers the
// permission-blocked state: the notification channel toggles read off
// regardless of the stored delivery mode. The recoverable-grant banner now
// lives in the Today banner stack, not here.
@Preview(name = "Settings · Schedule (notifications blocked)", widthDp = 360)
@Composable
internal fun SettingsScheduleNotificationsBlockedPreview() {
    SettingsFrame { ScheduleContentSample() }
}

// Schedule preview surfacing the smart-home delivery sections: the MQTT bridge
// on and Cast on with a display picked, so the snapshot covers the Cast + MQTT
// toggle blocks that now appear on this page when their master switches are
// enabled in Smart Home settings.
@Preview(name = "Settings · Schedule (smart home)", widthDp = 360)
@Composable
internal fun SettingsScheduleSmartHomePreview() {
    SettingsFrame { ScheduleContentSample(smartHome = true) }
}

@Composable
private fun ScheduleContentSample(smartHome: Boolean = false) {
    ScheduleContent(
        time = LocalTime.of(7, 0),
        days = Schedule.EVERY_DAY,
        dailyEnabled = true,
        tonightTime = LocalTime.of(19, 0),
        tonightDays = Schedule.EVERY_DAY,
        tonightEnabled = true,
        tonightNotifyOnlyOnEvents = false,
        dailyMentionEveningEvents = false,
        deliveryMode = DeliveryMode.NOTIFICATION_ONLY,
        tonightDeliveryMode = DeliveryMode.NOTIFICATION_ONLY,
        speechConfigured = false,
        useDeviceLocation = false,
        location = null,
        padding = PaddingValues(0.dp),
        onSetSchedule = { _, _ -> },
        onSetDailyEnabled = {},
        onSetTonightSchedule = { _, _ -> },
        onSetTonightEnabled = {},
        onSetUseDeviceLocation = {},
        onSetTonightNotifyOnlyOnEvents = {},
        onSetDailyMentionEveningEvents = {},
        onSetDeliveryMode = {},
        onSetTonightDeliveryMode = {},
        onSetUpSpeech = {},
        mqttBridgeEnabled = smartHome,
        castAvailable = smartHome,
        castEnabled = smartHome,
        castRouteName = if (smartHome) "Living-room display" else null,
    )
}

@Preview(name = "Settings · Format", widthDp = 360)
@Composable
internal fun SettingsFormatPreview() {
    SettingsFrame {
        FormatContent(
            rangeFormat = RangeFormat.BANDS,
            clothesFormat = ClothesFormat.ITEMS,
            bottomsFormat = BottomsFormat.IF_GARMENTS,
            accessoriesFormat = AccessoriesFormat.ALWAYS,
            precipTimeFormat = PrecipTimeFormat.NONE,
            deltaThresholdC = 3.0,
            deltaFormat = DeltaFormat.DEGREES,
            clothesMentionMode =ClothesMentionMode.ALWAYS,
            region = Region.SYSTEM,
            temperatureUnit = TemperatureUnit.CELSIUS,
            padding = PaddingValues(0.dp),
            onSetRangeFormat = {},
            onSetClothesFormat = {},
            onSetBottomsFormat = {},
            onSetAccessoriesFormat = {},
            onSetPrecipTimeFormat = {},
            onSetDeltaThresholdC = {},
            onSetDeltaFormat = {},
            onSetClothesMentionMode = {},
            periodPreamble = PreambleVisibility.SPEECH_ONLY,
            wearPreamble = PreambleVisibility.ALWAYS,
            onSetPeriodPreamble = {},
            onSetWearPreamble = {},
        )
    }
}

// Covers the mode gating: with NEVER the preview drops the "Wear a sweater."
// clause so it matches what the generated insight would actually say.
@Preview(name = "Settings · Format (clothes never)", widthDp = 360)
@Composable
internal fun SettingsFormatClothesNeverPreview() {
    SettingsFrame {
        FormatContent(
            rangeFormat = RangeFormat.BANDS,
            clothesFormat = ClothesFormat.ITEMS,
            bottomsFormat = BottomsFormat.IF_GARMENTS,
            accessoriesFormat = AccessoriesFormat.ALWAYS,
            precipTimeFormat = PrecipTimeFormat.NONE,
            deltaThresholdC = 3.0,
            deltaFormat = DeltaFormat.DEGREES,
            clothesMentionMode =ClothesMentionMode.NEVER,
            region = Region.SYSTEM,
            temperatureUnit = TemperatureUnit.CELSIUS,
            padding = PaddingValues(0.dp),
            onSetRangeFormat = {},
            onSetClothesFormat = {},
            onSetBottomsFormat = {},
            onSetAccessoriesFormat = {},
            onSetPrecipTimeFormat = {},
            onSetDeltaThresholdC = {},
            onSetDeltaFormat = {},
            onSetClothesMentionMode = {},
            periodPreamble = PreambleVisibility.SPEECH_ONLY,
            wearPreamble = PreambleVisibility.ALWAYS,
            onSetPeriodPreamble = {},
            onSetWearPreamble = {},
        )
    }
}

// Covers the second preview card with a populated current forecast — the
// example card stays synthetic, the current-forecast card renders a real
// cached summary through the same formatter the Today screen uses.
@Preview(name = "Settings · Format (current forecast)", widthDp = 360)
@Composable
internal fun SettingsFormatCurrentForecastPreview() {
    SettingsFrame {
        FormatContent(
            rangeFormat = RangeFormat.DEGREES,
            clothesFormat = ClothesFormat.ITEMS,
            bottomsFormat = BottomsFormat.IF_GARMENTS,
            accessoriesFormat = AccessoriesFormat.ALWAYS,
            precipTimeFormat = PrecipTimeFormat.NONE,
            deltaThresholdC = 3.0,
            deltaFormat = DeltaFormat.DEGREES,
            clothesMentionMode =ClothesMentionMode.ALWAYS,
            region = Region.SYSTEM,
            temperatureUnit = TemperatureUnit.CELSIUS,
            currentInsightSummary = InsightSummary(
                period = ForecastPeriod.TONIGHT,
                band = BandClause(
                    low = TemperatureBand.COLD,
                    high = TemperatureBand.COOL,
                    feelsLikeMinC = 6.0,
                    feelsLikeMaxC = 11.0,
                ),
                delta = DeltaClause(degrees = 4, direction = DeltaClause.Direction.COOLER),
                clothes = ClothesClause(items = listOf("jacket")),
                precip = PrecipClause(WeatherCondition.RAIN, LocalTime.of(21, 0), PrecipLikelihood.LIKELY),
            ),
            padding = PaddingValues(0.dp),
            onSetRangeFormat = {},
            onSetClothesFormat = {},
            onSetBottomsFormat = {},
            onSetAccessoriesFormat = {},
            onSetPrecipTimeFormat = {},
            onSetDeltaThresholdC = {},
            onSetDeltaFormat = {},
            onSetClothesMentionMode = {},
            periodPreamble = PreambleVisibility.SPEECH_ONLY,
            wearPreamble = PreambleVisibility.ALWAYS,
            onSetPeriodPreamble = {},
            onSetWearPreamble = {},
        )
    }
}

@Preview(name = "Settings · Clothes rules", widthDp = 360)
@Composable
internal fun SettingsClothesPreview() {
    SettingsFrame {
        ClothesContent(
            rules = ClothesRule.DEFAULTS,
            defaultBottom = OutfitSuggestion.Bottom.LONG_PANTS,
            defaultTop = OutfitSuggestion.Top.TSHIRT,
            temperatureUnit = TemperatureUnit.CELSIUS,
            outfitTopColors = emptyMap(),
            outfitBottomColors = emptyMap(),
            outfitHandsColors = emptyMap(),
            outfitCarriedColors = emptyMap(),
            outfitOuterColors = emptyMap(),
            outfitHeadColors = emptyMap(),
            padding = PaddingValues(0.dp),
            onAdd = {},
            onReplace = { _, _ -> },
            onDelete = {},
            onSetDefaultBottom = {},
            onSetDefaultTop = {},
            onSetOutfitTopColor = { _, _ -> },
            onSetOutfitBottomColor = { _, _ -> },
            onSetOutfitHandsColor = { _, _ -> },
            onSetOutfitCarriedColor = { _, _ -> },
            onSetOutfitOuterColor = { _, _ -> },
            onSetOutfitHeadColor = { _, _ -> },
        )
    }
}

// Fahrenheit view of a mixed-unit list: the °C-typed defaults (sweater 16°C,
// jacket 10°C, shorts 23°C) render as "16°C (61°F)" etc. — current unit first,
// original parenthesised. The fourth rule was set in °F, so it shows just
// "75°F" without parens because rule unit == display unit. This is the
// Fahrenheit user's regression net: the Settings → Clothes editor used to lie
// to them with hardcoded °C output regardless of preference.
@Preview(name = "Settings · Clothes rules · Fahrenheit", widthDp = 360)
@Composable
internal fun SettingsClothesFahrenheitPreview() {
    SettingsFrame {
        ClothesContent(
            rules = ClothesRule.DEFAULTS + ClothesRule(
                Garment.TSHIRT,
                ClothesRule.TemperatureAbove(75.0, TemperatureUnit.FAHRENHEIT),
            ),
            defaultBottom = OutfitSuggestion.Bottom.LONG_PANTS,
            defaultTop = OutfitSuggestion.Top.TSHIRT,
            temperatureUnit = TemperatureUnit.FAHRENHEIT,
            outfitTopColors = emptyMap(),
            outfitBottomColors = emptyMap(),
            outfitHandsColors = emptyMap(),
            outfitCarriedColors = emptyMap(),
            outfitOuterColors = emptyMap(),
            outfitHeadColors = emptyMap(),
            padding = PaddingValues(0.dp),
            onAdd = {},
            onReplace = { _, _ -> },
            onDelete = {},
            onSetDefaultBottom = {},
            onSetDefaultTop = {},
            onSetOutfitTopColor = { _, _ -> },
            onSetOutfitBottomColor = { _, _ -> },
            onSetOutfitHandsColor = { _, _ -> },
            onSetOutfitCarriedColor = { _, _ -> },
            onSetOutfitOuterColor = { _, _ -> },
            onSetOutfitHeadColor = { _, _ -> },
        )
    }
}

// Pre-selects the first preset (red) so the snapshot also covers the
// selection-ring styling, not just the swatch grid layout. The label and
// `currentArgb` are the only two visible inputs to the dialog — picking a
// recognisable colour and a short garment name keeps the snapshot small
// and the regression net obvious.
@Preview(name = "Settings · Garment colour picker", widthDp = 360)
@Composable
internal fun SettingsGarmentColorPickerPreview() {
    SettingsFrame {
        GarmentColorPickerDialog(
            garmentLabel = "T-shirt",
            currentArgb = Color(0xFFE53935).toArgb().toLong() and 0xFFFFFFFFL,
            onPick = {},
            onDismiss = {},
        )
    }
}

// The per-rule edit dialog (rendered as a card — see ClothesRuleEditPreviewCard
// for why it isn't the real AlertDialog). Captures the garment field, the
// color swatch under it (the "edit color" affordance — sweater's default
// brown here), the condition radios, and the pre-filled threshold field, so the
// editor's layout is a reviewable image diff.
@Preview(name = "Settings · Clothes rule dialog", widthDp = 360)
@Composable
internal fun SettingsClothesRuleDialogPreview() {
    SettingsFrame {
        ClothesRuleEditPreviewCard()
    }
}

// The precip ("Threshold (%)") variant of the rule editor — guards the rain
// threshold label, which renders its percent sign without format args.
@Preview(name = "Settings · Clothes rule dialog (rain)", widthDp = 360)
@Composable
internal fun SettingsClothesRulePrecipDialogPreview() {
    SettingsFrame {
        ClothesRuleEditPreviewCard(precip = true)
    }
}

@Preview(name = "Settings · Region & Units", widthDp = 360)
@Composable
internal fun SettingsRegionPreview() {
    SettingsFrame {
        RegionContent(
            region = Region.SYSTEM,
            temperatureUnitSetting = TemperatureUnitSetting.AUTO,
            windSpeedUnitSetting = WindSpeedUnitSetting.AUTO,
            timeFormatSetting = TimeFormatSetting.AUTO,
            resolvedTemperatureUnit = TemperatureUnit.CELSIUS,
            resolvedWindSpeedUnit = WindSpeedUnit.KMH,
            resolvedTimeFormat = TimeFormat.TWENTY_FOUR_HOUR,
            padding = PaddingValues(0.dp),
            onSetRegion = {},
            onSetTemperatureUnit = {},
            onSetWindSpeedUnit = {},
            onSetTimeFormat = {},
        )
    }
}

@Preview(name = "Settings · Display", widthDp = 360)
@Composable
internal fun SettingsDisplayPreview() {
    SettingsFrame(fontScale = DEFAULT_APP_FONT_SCALE) {
        DisplayContent(
            themeMode = ThemeMode.SYSTEM,
            colorPalette = ColorPalette.RAINBOW,
            homeSectionOrder = HomeSection.DEFAULTS,
            padding = PaddingValues(0.dp),
            onSetThemeMode = {},
            onSetColorPalette = {},
            onReorderHomeSection = { _, _ -> },
        )
    }
}

// The Display screen as it draws itself mid-drag at the top of the range: the
// slider resizes the screen it sits on.
@Preview(name = "Settings · Display · text 160%", widthDp = 360)
@Composable
internal fun SettingsDisplayLargeTextPreview() {
    SettingsFrame(fontScale = 1.6f) {
        DisplayContent(
            themeMode = ThemeMode.SYSTEM,
            colorPalette = ColorPalette.RAINBOW,
            homeSectionOrder = HomeSection.DEFAULTS,
            padding = PaddingValues(0.dp),
            onSetThemeMode = {},
            onSetColorPalette = {},
            onReorderHomeSection = { _, _ -> },
        )
    }
}

@Preview(name = "Settings · Voice (device engine)", widthDp = 360)
@Composable
internal fun SettingsVoiceDevicePreview() {
    SettingsFrame {
        VoiceContent(
            selected = TtsEngine.DEVICE,
            geminiVoice = UserPreferences.DEFAULT_GEMINI_VOICE,
            ttsStyle = TtsStyle.WEATHER_FORECASTER,
            deviceVoice = null,
            deviceVoices = emptyList(),
            effectiveDeviceVoice = null,
            geminiKeyConfigured = false,
            sharedTtsAvailable = false,
            voiceLocale = VoiceLocale.SYSTEM,
            region = Region.SYSTEM,
            temperatureUnit = TemperatureUnit.CELSIUS,
            rangeFormat = RangeFormat.DEGREES,
            clothesFormat = ClothesFormat.ITEMS,
            bottomsFormat = BottomsFormat.IF_GARMENTS,
            accessoriesFormat = AccessoriesFormat.ALWAYS,
            precipTimeFormat = PrecipTimeFormat.NONE,
            periodPreamble = PreambleVisibility.ALWAYS,
            wearPreamble = PreambleVisibility.ALWAYS,
            currentInsight = null,
            padding = PaddingValues(0.dp),
            onSetTtsEngine = {},
            onSetGeminiVoice = {},
            onSetTtsStyle = {},
            onSetDeviceVoice = {},
            onSetVoiceLocale = {},
            onSetGeminiKey = {},
            onClearGeminiKey = {},
            onPairFromPhone = {},
        )
    }
}

@Preview(name = "Settings · Voice (Gemini engine)", widthDp = 360)
@Composable
internal fun SettingsVoiceGeminiPreview() {
    SettingsFrame {
        VoiceContent(
            selected = TtsEngine.GEMINI,
            geminiVoice = UserPreferences.DEFAULT_GEMINI_VOICE,
            ttsStyle = TtsStyle.WEATHER_FORECASTER,
            deviceVoice = null,
            deviceVoices = emptyList(),
            effectiveDeviceVoice = null,
            geminiKeyConfigured = true,
            sharedTtsAvailable = false,
            voiceLocale = VoiceLocale.SYSTEM,
            region = Region.SYSTEM,
            temperatureUnit = TemperatureUnit.CELSIUS,
            rangeFormat = RangeFormat.DEGREES,
            clothesFormat = ClothesFormat.ITEMS,
            bottomsFormat = BottomsFormat.IF_GARMENTS,
            accessoriesFormat = AccessoriesFormat.ALWAYS,
            precipTimeFormat = PrecipTimeFormat.NONE,
            periodPreamble = PreambleVisibility.ALWAYS,
            wearPreamble = PreambleVisibility.ALWAYS,
            currentInsight = null,
            padding = PaddingValues(0.dp),
            onSetTtsEngine = {},
            onSetGeminiVoice = {},
            onSetTtsStyle = {},
            onSetDeviceVoice = {},
            onSetVoiceLocale = {},
            onSetGeminiKey = {},
            onClearGeminiKey = {},
            onPairFromPhone = {},
        )
    }
}

// Gemini selected but no key configured: the Test Voice button is disabled so
// we never play the device-voice fallback dressed up as Gemini. Captures the
// "enter a key first" state alongside the key-set Gemini preview above.
@Preview(name = "Settings · Voice (Gemini, no key)", widthDp = 360)
@Composable
internal fun SettingsVoiceGeminiNoKeyPreview() {
    SettingsFrame {
        VoiceContent(
            selected = TtsEngine.GEMINI,
            geminiVoice = UserPreferences.DEFAULT_GEMINI_VOICE,
            ttsStyle = TtsStyle.WEATHER_FORECASTER,
            deviceVoice = null,
            deviceVoices = emptyList(),
            effectiveDeviceVoice = null,
            geminiKeyConfigured = false,
            sharedTtsAvailable = false,
            voiceLocale = VoiceLocale.SYSTEM,
            region = Region.SYSTEM,
            temperatureUnit = TemperatureUnit.CELSIUS,
            rangeFormat = RangeFormat.DEGREES,
            clothesFormat = ClothesFormat.ITEMS,
            bottomsFormat = BottomsFormat.IF_GARMENTS,
            accessoriesFormat = AccessoriesFormat.ALWAYS,
            precipTimeFormat = PrecipTimeFormat.NONE,
            periodPreamble = PreambleVisibility.ALWAYS,
            wearPreamble = PreambleVisibility.ALWAYS,
            currentInsight = null,
            padding = PaddingValues(0.dp),
            onSetTtsEngine = {},
            onSetGeminiVoice = {},
            onSetTtsStyle = {},
            onSetDeviceVoice = {},
            onSetVoiceLocale = {},
            onSetGeminiKey = {},
            onClearGeminiKey = {},
            onPairFromPhone = {},
        )
    }
}

// Gemini selected, no BYOK key, signed in with Google, so the shared-key proxy
// is reachable: the account row shows who is signed in, the Test Voice button
// is enabled and the key field reframes itself as optional. Companion to
// SettingsVoiceGeminiNoKeyPreview and SettingsVoiceGeminiSignedOutPreview.
@Preview(name = "Settings · Voice (Gemini, no key, shared)", widthDp = 360)
@Composable
internal fun SettingsVoiceGeminiNoKeySharedPreview() {
    SettingsFrame {
        VoiceContent(
            selected = TtsEngine.GEMINI,
            geminiVoice = UserPreferences.DEFAULT_GEMINI_VOICE,
            ttsStyle = TtsStyle.WEATHER_FORECASTER,
            deviceVoice = null,
            deviceVoices = emptyList(),
            effectiveDeviceVoice = null,
            geminiKeyConfigured = false,
            sharedTtsAvailable = true,
            voiceLocale = VoiceLocale.SYSTEM,
            region = Region.SYSTEM,
            temperatureUnit = TemperatureUnit.CELSIUS,
            rangeFormat = RangeFormat.DEGREES,
            clothesFormat = ClothesFormat.ITEMS,
            bottomsFormat = BottomsFormat.IF_GARMENTS,
            accessoriesFormat = AccessoriesFormat.ALWAYS,
            precipTimeFormat = PrecipTimeFormat.NONE,
            periodPreamble = PreambleVisibility.ALWAYS,
            wearPreamble = PreambleVisibility.ALWAYS,
            currentInsight = null,
            padding = PaddingValues(0.dp),
            onSetTtsEngine = {},
            onSetGeminiVoice = {},
            onSetTtsStyle = {},
            onSetDeviceVoice = {},
            onSetVoiceLocale = {},
            onSetGeminiKey = {},
            onClearGeminiKey = {},
            onPairFromPhone = {},
            googleSignInAvailable = true,
            googleAccount = SignedInGoogleAccount(email = "alice@example.com"),
        )
    }
}

// Gemini selected, no BYOK key, on a build with the shared voice but signed
// out: the free voice needs Google sign-in, so the account row asks for it and
// Test Voice stays disabled until then.
@Preview(name = "Settings · Voice (Gemini, no key, signed out)", widthDp = 360)
@Composable
internal fun SettingsVoiceGeminiSignedOutPreview() {
    SettingsFrame {
        VoiceContent(
            selected = TtsEngine.GEMINI,
            geminiVoice = UserPreferences.DEFAULT_GEMINI_VOICE,
            ttsStyle = TtsStyle.WEATHER_FORECASTER,
            deviceVoice = null,
            deviceVoices = emptyList(),
            effectiveDeviceVoice = null,
            geminiKeyConfigured = false,
            sharedTtsAvailable = false,
            voiceLocale = VoiceLocale.SYSTEM,
            region = Region.SYSTEM,
            temperatureUnit = TemperatureUnit.CELSIUS,
            rangeFormat = RangeFormat.DEGREES,
            clothesFormat = ClothesFormat.ITEMS,
            bottomsFormat = BottomsFormat.IF_GARMENTS,
            accessoriesFormat = AccessoriesFormat.ALWAYS,
            precipTimeFormat = PrecipTimeFormat.NONE,
            periodPreamble = PreambleVisibility.ALWAYS,
            wearPreamble = PreambleVisibility.ALWAYS,
            currentInsight = null,
            padding = PaddingValues(0.dp),
            onSetTtsEngine = {},
            onSetGeminiVoice = {},
            onSetTtsStyle = {},
            onSetDeviceVoice = {},
            onSetVoiceLocale = {},
            onSetGeminiKey = {},
            onClearGeminiKey = {},
            onPairFromPhone = {},
            googleSignInAvailable = true,
            googleAccount = null,
        )
    }
}

// Render with device-location ON and a stored fallback city: this exercises
// both the "currently using" path (the card displays the cached city) and —
// because the Robolectric host has no ACCESS_BACKGROUND_LOCATION grant —
// surfaces the warning banner that's the new primary CTA. Captures the
// regression net for the redesigned page in one snapshot.
@Preview(name = "Settings · Location", widthDp = 360)
@Composable
internal fun SettingsLocationPreview() {
    SettingsFrame {
        LocationContent(
            location = Location(
                latitude = 51.5074,
                longitude = -0.1278,
                displayName = "London",
                // Mirrors what ReverseGeocoder.dropFirstAddressComponent
                // would produce for a central London reverse geocode —
                // exercises the address-detail line on the page.
                addressDetail = "Westminster, London SW1A 2AA, UK",
            ),
            useDeviceLocation = true,
            // A schedule is on, so the always-on warning banner shows — that's
            // the state this snapshot is meant to cover.
            scheduleEnabled = true,
            padding = PaddingValues(0.dp),
            onSetUseDeviceLocation = {},
            onSelectLocation = {},
            onClearLocation = {},
            onSearchLocations = { emptyList() },
        )
    }
}

// Captures the bottom "Done" bar chrome that SettingsScaffold shows when a
// sub-page is opened from outside the Settings root menu (a Today promo/banner,
// or another settings page's setup jump). Driven by LocalSettingsDoneAction;
// menu-originated pages render the same scaffold without the bar. Hosted on the
// Location page as a representative sub-page.
@Preview(name = "Settings · Done bar", widthDp = 360)
@Composable
internal fun SettingsDoneBarPreview() {
    SettingsFrame {
        CompositionLocalProvider(LocalSettingsDoneAction provides {}) {
            SettingsScaffold(R.string.settings_page_location, onBack = {}) { padding ->
                LocationContent(
                    location = Location(
                        latitude = 51.5074,
                        longitude = -0.1278,
                        displayName = "London",
                        addressDetail = "Westminster, London SW1A 2AA, UK",
                    ),
                    useDeviceLocation = true,
                    scheduleEnabled = true,
                    padding = padding,
                    onSetUseDeviceLocation = {},
                    onSelectLocation = {},
                    onClearLocation = {},
                    onSearchLocations = { emptyList() },
                )
            }
        }
    }
}

// Manual / forward-geocoded pick: device-location off, no addressDetail.
// Captures the summary-as-tap-target affordance for the manual flow,
// which the GPS-path preview above can't exercise because addressDetail
// shadows it there.
@Preview(name = "Settings · Location · manual", widthDp = 360)
@Composable
internal fun SettingsLocationManualPreview() {
    SettingsFrame {
        LocationContent(
            location = Location(
                latitude = -37.81,
                longitude = 144.96,
                displayName = "Carlton",
            ),
            useDeviceLocation = false,
            padding = PaddingValues(0.dp),
            onSetUseDeviceLocation = {},
            onSelectLocation = {},
            onClearLocation = {},
            onSearchLocations = { emptyList() },
        )
    }
}

// London anchors the location-aware Auto default so the preview shows a
// stable, recognisable region (UKMO in the resolved trio) rather than
// shifting with hardware locale. Custom mode also exercises the disabled-
// row paths (BOM and below-cap unchecked rows).
@Preview(name = "Settings · Forecasters", widthDp = 360)
@Composable
internal fun SettingsForecastersPreview() {
    SettingsFrame {
        ForecastersContent(
            forecastModels = setOf(
                ForecastModel.ECMWF_IFS025,
                ForecastModel.GFS_SEAMLESS,
                ForecastModel.ICON_SEAMLESS,
                ForecastModel.UKMO_SEAMLESS,
            ),
            location = Location(
                latitude = 51.5074,
                longitude = -0.1278,
            ),
            padding = PaddingValues(0.dp),
            onSetForecastModels = {},
        )
    }
}

// Google selected with a blocked key — exercises the probe status line's
// error path (the 403 "enable the Weather API" guidance) and the "Check
// again" affordance.
@Preview(name = "Settings · Forecasters · Google blocked", widthDp = 360)
@Composable
internal fun SettingsForecastersGoogleBlockedPreview() {
    SettingsFrame {
        ForecastersContent(
            forecastModels = setOf(
                ForecastModel.ECMWF_IFS025,
                ForecastModel.UKMO_SEAMLESS,
            ),
            location = Location(
                latitude = 51.5074,
                longitude = -0.1278,
            ),
            padding = PaddingValues(0.dp),
            onSetForecastModels = {},
            googleForecast = true,
            googleApiKeyConfigured = true,
            googleProbeResult = GoogleWeatherProbe.Forbidden,
        )
    }
}

// Google on but no Google key — the carried-over-without-carry-over state.
// The Google row must stay ENABLED (solid checkbox) so the user can turn the
// non-contributing forecaster off without first pasting a key.
@Preview(name = "Settings · Forecasters · Google no key", widthDp = 360)
@Composable
internal fun SettingsForecastersGoogleNoKeyPreview() {
    SettingsFrame {
        ForecastersContent(
            forecastModels = setOf(
                ForecastModel.ECMWF_IFS025,
                ForecastModel.UKMO_SEAMLESS,
            ),
            location = Location(
                latitude = 51.5074,
                longitude = -0.1278,
            ),
            padding = PaddingValues(0.dp),
            onSetForecastModels = {},
            googleForecast = true,
            googleApiKeyConfigured = false,
        )
    }
}

// The Google forecast proxy, signed out: no key of the user's own, so the
// Google row can't be added yet and the account section asks for sign-in.
@Preview(name = "Settings · Forecasters · Google signed out", widthDp = 360)
@Composable
internal fun SettingsForecastersGoogleSignedOutPreview() {
    SettingsFrame {
        ForecastersContent(
            forecastModels = setOf(ForecastModel.ECMWF_IFS025, ForecastModel.UKMO_SEAMLESS),
            location = Location(latitude = 51.5074, longitude = -0.1278),
            padding = PaddingValues(0.dp),
            onSetForecastModels = {},
            googleApiKeyConfigured = false,
            googleWeatherProxyConfigured = true,
            googleSignInAvailable = true,
            googleAccount = null,
        )
    }
}

// The Google forecast proxy, signed in and Google turned on alongside Auto,
// still without a key of the user's own: Google contributes through the proxy.
@Preview(name = "Settings · Forecasters · Google signed in", widthDp = 360)
@Composable
internal fun SettingsForecastersGoogleSignedInPreview() {
    SettingsFrame {
        ForecastersContent(
            forecastModels = null,
            location = Location(latitude = 51.5074, longitude = -0.1278),
            padding = PaddingValues(0.dp),
            onSetForecastModels = {},
            googleForecast = true,
            googleApiKeyConfigured = false,
            googleProbeResult = GoogleWeatherProbe.Reachable(hours = 168),
            googleWeatherProxyConfigured = true,
            googleAccount = SignedInGoogleAccount(email = "alice@example.com"),
        )
    }
}

// The merged Calendar page: the permission master + feature toggles on top,
// then the curated celebration sources and catalogue with a representative
// mix of enabled / disabled rows so the snapshot covers both per-country and
// per-holiday dropdown states. France carries an explicit ON country override
// (the user pinned it from abroad); Japan an explicit OFF (muted even if it
// matched location); Australia is the locale + weather country and shows
// Auto (on); everything else shows Auto (off). Bastille Day is force-on at
// the holiday tier; MLK Day is force-off.
@Preview(name = "Settings · Calendar", widthDp = 360)
@Composable
internal fun SettingsCalendarPreview() {
    SettingsFrame {
        CalendarContent(
            holidayCountrySelection = HolidayCountrySelection(
                countryOverrides = mapOf(
                    "FR" to HolidayOverride.ON,
                    "JP" to HolidayOverride.OFF,
                ),
            ),
            holidayOverrides = mapOf(
                HolidayId.BASTILLE_DAY to HolidayOverride.ON,
                HolidayId.MLK_DAY to HolidayOverride.OFF,
            ),
            effectiveEnabledHolidayCountries = setOf("AU", "FR", HolidayCatalog.GLOBAL_COUNTRY, HolidayCatalog.FUNNY),
            localeCountry = "AU",
            weatherLocationCountry = "AU",
            calendarEnabled = true,
            useCalendarEvents = true,
            themeFromCalendarHolidays = true,
            themeFromCalendarBirthdays = false,
            calendarCelebrations = null,
            availableCalendars = null,
            calendarOverrides = emptyMap(),
            padding = PaddingValues(0.dp),
            onSetCalendarEnabled = {},
            onSetUseCalendarEvents = {},
            onSetCountryHome = {},
            onSetCountryCurrent = {},
            onSetCountryGlobal = {},
            onSetCountryFunny = {},
            onSetCountryChristian = {},
            onSetCountryOrthodox = {},
            onSetCountryAll = {},
            onSetCountryOverride = { _, _ -> },
            onSetHolidayOverride = { _, _ -> },
            onSetThemeFromCalendarHolidays = {},
            onSetThemeFromCalendarBirthdays = {},
            onCalendarPermissionRechecked = {},
            onLoadCalendarCelebrations = {},
            onLoadAvailableCalendars = {},
            onSetCalendarOverride = { _, _ -> },
            onNavigateToRegionSettings = {},
            onNavigateToLocationSettings = {},
        )
    }
}

// The calendar-sourced listing sections expanded with sample data and
// permission granted — the populated state the device shows once READ_CALENDAR
// is granted. The on-screen default (collapsed, permission-gated) is captured by
// the Holidays preview above; this one demonstrates the actual event listing.
@Preview(name = "Settings · Calendar celebrations", widthDp = 360)
@Composable
internal fun SettingsCalendarCelebrationsPreview() {
    val today = LocalDate.of(2026, 5, 21)
    SettingsFrame {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CalendarCelebrationsSection(
                title = stringResource(R.string.settings_calendar_birthdays),
                rememberKey = "preview-calendar-birthdays",
                calendarEnabled = true,
                permissionGranted = true,
                events = listOf(
                    UpcomingCalendarEvent(today.plusDays(9), "Alex’s birthday", EventKind.BIRTHDAY),
                    UpcomingCalendarEvent(today.plusMonths(2), "Sam’s birthday", EventKind.BIRTHDAY),
                ),
                emptyMessage = stringResource(R.string.settings_holidays_calendar_no_birthdays),
                uiLocale = Locale.US,
                onRequestPermission = {},
                onEnableCalendar = {},
                initiallyExpanded = true,
            )
            CalendarCelebrationsSection(
                title = stringResource(R.string.settings_calendar_public_holidays),
                rememberKey = "preview-calendar-holidays",
                calendarEnabled = true,
                permissionGranted = true,
                events = listOf(
                    UpcomingCalendarEvent(today.plusDays(4), "Victoria Day", EventKind.PUBLIC_HOLIDAY),
                    UpcomingCalendarEvent(today.plusMonths(1).plusDays(10), "Canada Day", EventKind.PUBLIC_HOLIDAY),
                    UpcomingCalendarEvent(today.plusMonths(7), "Christmas Day", EventKind.PUBLIC_HOLIDAY),
                ),
                emptyMessage = stringResource(R.string.settings_holidays_calendar_no_holidays),
                uiLocale = Locale.US,
                onRequestPermission = {},
                onEnableCalendar = {},
                initiallyExpanded = true,
            )
        }
    }
}

// Pinned to a year where the last Monday of May is the 25th, so the
// preview shows a real same-day collision (Spring Bank Holiday + Towel Day)
// composed banner rather than a lone theme.
@Preview(name = "Settings · Developer", widthDp = 360)
@Composable
internal fun SettingsDeveloperPreview() {
    SettingsFrame {
        DeveloperContent(
            region = Region.SYSTEM,
            holidayOverrides = emptyMap(),
            enabledCountries = setOf("GB", HolidayCatalog.FUNNY),
            padding = PaddingValues(0.dp),
            onSpeak = {},
            initialDate = LocalDate.of(2026, 5, 25),
        )
    }
}

@Preview(name = "Settings · Privacy", widthDp = 360)
@Composable
internal fun SettingsPrivacyPreview() {
    SettingsFrame {
        PrivacyContent(
            telemetryEnabled = true,
            padding = PaddingValues(0.dp),
            onSetTelemetryEnabled = {},
        )
    }
}

// MQTT bridge enabled with a live scan that's already surfaced two hits
// (a Home Assistant advert and a Mosquitto MQTT advert on the same host).
// This covers the discovery picker + the existing host / port / TLS /
// password / topic form rows in one frame so the regression net catches
// layout changes to either band.
@Preview(name = "Settings · Smart Home", widthDp = 360)
@Composable
internal fun SettingsSmartHomePreview() {
    SettingsFrame {
        SmartHomeContent(
            bridgeEnabled = true,
            host = "homeassistant.local",
            port = 1883,
            useTls = false,
            username = "clothescast",
            topicOverride = null,
            customName = "Alex's",
            passwordSet = true,
            lastError = null,
            lastErrorAt = 0L,
            lastPublishAt = 0L,
            publishing = false,
            mqttSkipPhoneSpeech = true,
            discoveryRunning = true,
            discoveredServices = listOf(
                DiscoveredService(
                    type = ServiceType.HOME_ASSISTANT,
                    name = "Home Assistant",
                    host = "192.168.1.20",
                    port = 8123,
                ),
                DiscoveredService(
                    type = ServiceType.MQTT,
                    name = "mosquitto",
                    host = "192.168.1.20",
                    port = 1883,
                ),
            ),
            castAvailable = true,
            castRouteName = "Living-room display",
            castPickerOpen = false,
            castDiscoveredRoutes = emptyList(),
            castInProgress = false,
            castLastError = null,
            castLastErrorAt = 0L,
            castLastPublishedAt = 0L,
            castLastFetchedAt = 0L,
            castEnabled = true,
            castMorning = true,
            castTonight = true,
            castSkipPhoneSpeech = true,
            ttsEngine = TtsEngine.DEVICE,
            geminiKeyConfigured = false,
            sharedTtsAvailable = false,
            padding = PaddingValues(0.dp),
            onSetBridgeEnabled = {},
            onSaveConfig = { _, _, _, _, _, _ -> },
            onClearPassword = {},
            onPublishNow = {},
            onStartDiscovery = {},
            onStopDiscovery = {},
            onUseDiscoveredService = {},
            onOpenCastPicker = {},
            onCloseCastPicker = {},
            onPickCastRoute = {},
            onClearCastRoute = {},
            onCastNow = {},
            onSetCastEnabled = {},
            onSetCastMorning = {},
            onSetCastTonight = {},
            onSetCastSkipPhoneSpeech = {},
            onSetMqttSkipPhoneSpeech = {},
            onSetCustomName = {},
            onSetUpSpeech = {},
        )
    }
}

// The attribution list, built from the same committed
// res/raw/aboutlibraries.json the page reads at runtime — so the snapshot moves
// exactly when the bundled dependency set does, which is worth seeing on a PR.
// Built synchronously here rather than through `produceLibraries`, whose
// background parse would leave the capture racing an empty first frame.
@Preview(name = "Settings · Licenses", widthDp = 360)
@Composable
internal fun SettingsLicensesPreview() {
    val context = LocalContext.current
    val libraries = remember { Libs.Builder().withJson(context, R.raw.aboutlibraries).build() }
    SettingsFrame {
        LicensesContent(libraries = libraries, padding = PaddingValues(0.dp))
    }
}

// The dialog a component row opens: version, who wrote it, and each license as
// a link out to its full text. Pinned to one fixed library rather than "the
// first in the list" so a dependency change can't silently re-point the
// snapshot.
@Preview(name = "Settings · License details", widthDp = 360)
@Composable
internal fun SettingsLicenseDetailsPreview() {
    val context = LocalContext.current
    val library = remember {
        Libs.Builder().withJson(context, R.raw.aboutlibraries).build()
            .libraries.first { it.uniqueId == "androidx.activity:activity" }
    }
    SettingsFrame {
        LibraryDetailsDialog(library = library, onOpenLicenseUrl = {}, onDismiss = {})
    }
}

// AboutContent intentionally not previewed: it reads BuildConfig.VERSION_NAME
// and VERSION_CODE, both derived from `git rev-list --count` + short SHA, so a
// snapshot would re-record on every commit and drown PR diffs in unrelated
// version-string churn. The screen is mostly static text + link buttons —
// low layout-regression risk to begin with.

// Alerts on where no source covers the place: the status line says so
// rather than reading as all clear.
@Preview(name = "Settings · Alerts", widthDp = 360)
@Composable
internal fun SettingsAlertsPreview() {
    SettingsFrame {
        AlertsContent(
            enabled = true,
            notifyLevel = AlertNotifyLevel.DEFAULT,
            status = WeatherAlertsState(outcome = AlertsCheckOutcome.UNSUPPORTED),
            coverage = AlertsCoverageState.Idle,
            padding = PaddingValues(0.dp),
            onSetEnabled = {},
            onSetNotifyLevel = {},
            onOpenCoverage = {},
        )
    }
}

// The default: off, so no status line.
@Preview(name = "Settings · Alerts off", widthDp = 360)
@Composable
internal fun SettingsAlertsOffPreview() {
    SettingsFrame {
        AlertsContent(
            enabled = false,
            notifyLevel = AlertNotifyLevel.DEFAULT,
            status = WeatherAlertsState(),
            coverage = AlertsCoverageState.Idle,
            padding = PaddingValues(0.dp),
            onSetEnabled = {},
            onSetNotifyLevel = {},
            onOpenCoverage = {},
        )
    }
}

// The "Current countries and regions" list opened, with the index's countries in.
@Preview(name = "Settings · Alerts countries", widthDp = 360)
@Composable
internal fun SettingsAlertsCountriesPreview() {
    SettingsFrame {
        AlertsContent(
            enabled = false,
            notifyLevel = AlertNotifyLevel.DEFAULT,
            status = WeatherAlertsState(),
            coverage = AlertsCoverageState.Loaded(
                AlertsCoverage(
                    asOf = java.time.Instant.parse("2026-10-23T15:11:01Z"),
                    countries = listOf("DE", "GB", "NO", "SE", "US"),
                ),
            ),
            padding = PaddingValues(0.dp),
            onSetEnabled = {},
            onSetNotifyLevel = {},
            onOpenCoverage = {},
            initiallyShowCoverage = true,
            // Fixed, so the snapshot's "as of" time doesn't follow the machine's zone.
            zone = java.time.ZoneOffset.UTC,
        )
    }
}
