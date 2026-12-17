package app.clothescast.core.domain.model

enum class TemperatureUnit { CELSIUS, FAHRENHEIT }

/** User-facing unit preference, including [AUTO] to follow the device/region locale. */
enum class TemperatureUnitSetting { AUTO, CELSIUS, FAHRENHEIT }

/** Resolved clock-format the UI renders ("14:00" vs "2 PM"). */
enum class TimeFormat { TWELVE_HOUR, TWENTY_FOUR_HOUR }

/** User-facing clock-format preference, including [AUTO] to follow the device/region locale. */
enum class TimeFormatSetting { AUTO, TWELVE_HOUR, TWENTY_FOUR_HOUR }

/**
 * Wind-speed display unit. [KMH] / [MPH] are the everyday-forecast units (metric
 * vs. imperial); [KNOTS] and [MS] serve users who think in marine / aviation
 * (knots) or scientific / Nordic-public (metres per second) terms. See
 * `Double.toWindSpeedUnit` / `WindSpeedUnit.symbol` in Units.kt.
 */
enum class WindSpeedUnit { KMH, MPH, KNOTS, MS }

/**
 * User-facing wind-speed unit preference. [AUTO] follows the device/region
 * locale (km/h for metric, mph for US/UK); the explicit values let a sailor /
 * pilot pick [KNOTS] or [MS] regardless of locale. No locale resolves to
 * [KNOTS] or [MS] under [AUTO] — they're opt-in only.
 */
enum class WindSpeedUnitSetting { AUTO, KMH, MPH, KNOTS, MS }

/**
 * Which delivery channels the ClothesCast surfaces on:
 *
 *  - [NOTIFICATION_ONLY] — notification post, no TTS playback.
 *  - [TTS_ONLY] — TTS playback, no notification post.
 *  - [NOTIFICATION_AND_TTS] — both.
 *  - [SILENT] — neither. The worker still runs (fetch, cache, insight
 *    generation, widget refresh), but nothing is surfaced to the user. Useful
 *    when the user wants the home-screen widget / Today screen to stay fresh
 *    on schedule without a notification or audio interruption.
 *
 * In the Settings UI this is represented as two independent toggles
 * (Notification, Spoken aloud) that compose into the four values; the enum
 * is the on-disk shape.
 */
enum class DeliveryMode { NOTIFICATION_ONLY, TTS_ONLY, NOTIFICATION_AND_TTS, SILENT }

/** True for the two modes that post a phone notification. */
val DeliveryMode.postsNotification: Boolean
    get() = this == DeliveryMode.NOTIFICATION_ONLY || this == DeliveryMode.NOTIFICATION_AND_TTS

/** True for the two modes that speak the briefing aloud on the phone. */
val DeliveryMode.playsSpeech: Boolean
    get() = this == DeliveryMode.TTS_ONLY || this == DeliveryMode.NOTIFICATION_AND_TTS

/**
 * Per-holiday firing state, with [AUTO] the default and [ON] / [OFF] as
 * explicit overrides:
 *
 *  - [AUTO] — derived from the country picker. The holiday fires only
 *    when at least one of its [HolidayTheme.countries] is in the user's
 *    effective enabled-country set.
 *  - [ON] — force on regardless of country picker (a user can pin
 *    Bastille Day even though they live in Australia).
 *  - [OFF] — force off regardless of country picker (a user can hide
 *    their own country's Anzac Day if they don't want the theme).
 *
 * The Settings UI presents this as a dropdown whose [AUTO] label
 * includes the currently-resolved value in parentheses ("Auto (on)" /
 * "Auto (off)") so the user can see what the country picker is doing
 * without flipping to the holiday's row in their head.
 */
enum class HolidayOverride { AUTO, ON, OFF }

/**
 * Country picker state. Two layers stack: top-level buckets ([home] /
 * [current] / [global] / [all]) drive each country's *auto* resolution,
 * and [countryOverrides] lets the user force an individual country on
 * or off regardless of those buckets.
 *
 *  - [home] — when on, the user's locale country (e.g. en-GB → "GB")
 *    resolves to effective-on under AUTO.
 *  - [current] — when on, the weather location's country (reverse-
 *    geocoded from the active forecast pin) resolves to effective-on
 *    under AUTO.
 *  - [global] — when on, the universal-holiday bucket
 *    ([HolidayCatalog.GLOBAL_COUNTRY]: Christmas, New Year's,
 *    Valentine's, Halloween) resolves to effective-on under AUTO.
 *    Peer to [home] / [current] rather than riding along
 *    automatically, so a user can mute every global holiday as a
 *    group without flipping per-holiday rows.
 *  - [funny] — when on, the Funny bucket
 *    ([HolidayCatalog.FUNNY]: Talk Like a Pirate Day) resolves to
 *    effective-on under AUTO. A peer toggle like [global], on by
 *    default, so a user can mute the playful observances as a group.
 *  - [christian] — when on, the Christian bucket
 *    ([HolidayCatalog.CHRISTIAN]: Ash Wednesday, Mardi Gras / Shrove
 *    Tuesday, Palm Sunday, Maundy Thursday, Ascension Day, Pentecost,
 *    Whit Monday, Corpus Christi) resolves to effective-on under AUTO.
 *    **Default-off** — these are religious-tradition observances
 *    rather than universal civic days, so we don't push them onto
 *    every user. Users in Christian-tradition countries with public
 *    holidays still get the relevant entries via their `home`
 *    country: each holiday is tagged BOTH with the CHRISTIAN
 *    sentinel AND with the ISO codes where it's a public holiday
 *    (e.g. Ascension fires for FR/DE/AT users via their home country
 *    without flipping this toggle). Opt in to extend coverage to
 *    the strictly-liturgical days (Ash Wed, Palm Sun, Maundy Thu)
 *    that aren't public holidays anywhere.
 *  - [orthodox] — when on, the Orthodox-Christian bucket
 *    ([HolidayCatalog.ORTHODOX]: Orthodox Christmas Jan 7) resolves to
 *    effective-on under AUTO. Default-off — most users aren't in the
 *    Orthodox Christian tradition, and a Russian / Greek / Serbian
 *    user picks it up automatically via their `home` country anyway.
 *  - [all] — short-circuits every country (including
 *    [HolidayCatalog.GLOBAL_COUNTRY]) to effective-on under AUTO.
 *    Per-country [HolidayOverride.OFF] still wins (a user can opt
 *    out of a single country even with All on).
 *  - [countryOverrides] — explicit per-country overrides. Missing /
 *    [HolidayOverride.AUTO] entries follow the buckets above;
 *    [HolidayOverride.ON] forces the country on regardless;
 *    [HolidayOverride.OFF] forces it off regardless. Keys are
 *    ISO 3166-1 alpha-2 uppercase, or [HolidayCatalog.GLOBAL_COUNTRY]
 *    for the universal-holiday bucket.
 *
 * Default ([home]=true, [current]=true, [global]=true,
 * [funny]=true) matches the previous "Auto" behaviour: locale +
 * weather location + universal holidays + playful observances.
 * [christian] and [orthodox] are opt-in religious buckets.
 */
data class HolidayCountrySelection(
    val home: Boolean = true,
    val current: Boolean = true,
    val global: Boolean = true,
    val funny: Boolean = true,
    val christian: Boolean = false,
    val orthodox: Boolean = false,
    val all: Boolean = false,
    val countryOverrides: Map<String, HolidayOverride> = emptyMap(),
) {
    /**
     * Effective state a country would have if its [HolidayOverride] were
     * [HolidayOverride.AUTO] — i.e. whether the [home] / [current] /
     * [all] buckets pick it up. Used to label the per-country dropdown's
     * `Auto` option as "Auto (on)" / "Auto (off)".
     */
    fun countryAutoEffective(
        code: String,
        localeCountry: String?,
        weatherLocationCountry: String?,
    ): Boolean {
        if (all) return true
        val normalised = code.trim().takeIf { it.isNotEmpty() }?.uppercase() ?: return false
        if (normalised == HolidayCatalog.GLOBAL_COUNTRY) return global
        if (normalised == HolidayCatalog.FUNNY) return funny
        if (normalised == HolidayCatalog.CHRISTIAN) return christian
        if (normalised == HolidayCatalog.ORTHODOX) return orthodox
        if (home && normalised == localeCountry?.trim()?.takeIf { it.isNotEmpty() }?.uppercase()) {
            return true
        }
        if (current && normalised == weatherLocationCountry?.trim()?.takeIf { it.isNotEmpty() }?.uppercase()) {
            return true
        }
        return false
    }

    /**
     * Effective state for a country, honouring [countryOverrides] first
     * and falling through to [countryAutoEffective] when the override is
     * [HolidayOverride.AUTO] or absent.
     */
    fun countryEffective(
        code: String,
        localeCountry: String?,
        weatherLocationCountry: String?,
    ): Boolean {
        val normalised = code.trim().takeIf { it.isNotEmpty() }?.uppercase() ?: return false
        return when (countryOverrides[normalised] ?: HolidayOverride.AUTO) {
            HolidayOverride.ON -> true
            HolidayOverride.OFF -> false
            HolidayOverride.AUTO -> countryAutoEffective(normalised, localeCountry, weatherLocationCountry)
        }
    }

    /**
     * Resolves the effective enabled-country set used by [HolidayResolver]
     * (and by the Settings UI to render the per-holiday Auto subtitle).
     * Centralised so SettingsViewModel and TodayViewModel compute the same
     * thing from the same inputs.
     *
     * Country codes are ISO 3166-1 alpha-2 uppercase plus the sentinel
     * [HolidayCatalog.GLOBAL_COUNTRY]. [localeCountry] and
     * [weatherLocationCountry] are case-insensitive — null or blank values
     * are ignored. [HolidayCatalog.GLOBAL_COUNTRY] is gated by its own
     * [global] bucket, and [HolidayCatalog.FUNNY] by its own [funny]
     * bucket (or an explicit [countryOverrides] entry), the same
     * way ISO codes are gated by [home] / [current].
     */
    fun resolveEnabledCountries(
        localeCountry: String?,
        weatherLocationCountry: String?,
        allCountries: Set<String>,
    ): Set<String> = buildSet {
        for (code in allCountries) {
            if (countryEffective(code, localeCountry, weatherLocationCountry)) add(code)
        }
        // Pick up ON-override countries that aren't in `allCountries` (e.g.
        // a forward-compat catalog entry we haven't shipped yet). OFF entries
        // are never added.
        for ((code, override) in countryOverrides) {
            if (override == HolidayOverride.ON) add(code)
        }
    }
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * How the insight prose renders the temperature-range clause ("…it will be …").
 *
 *  - [NONE] drops the range sentence entirely, folding its "Today" / "Tonight"
 *    lead into the next clause ("Today, wear a sweater."). This is the old
 *    `omitTemperatureRange = true` behaviour.
 *  - [DEGREES] (default) renders the numeric feels-like range in the user's unit
 *    ("Today, it will be 14° to 20°.").
 *  - [BANDS] renders the [TemperatureBand] classification as words
 *    ("Today, it will be cool to mild.").
 */
enum class RangeFormat { NONE, DEGREES, BANDS }

/**
 * How the insight prose renders the "…warmer/cooler than yesterday" change
 * clause.
 *
 *  - [DEGREES] (default) renders the numeric feels-like delta in the user's
 *    unit ("5° warmer than yesterday."), gated by the
 *    [UserPreferences.deltaThresholdC] significant-change threshold.
 *  - [BANDS] names today's feels-like-high [TemperatureBand] absolutely,
 *    replacing the temperature sentence with "Today, it will be hot." whenever
 *    it lands in a different band than yesterday's — no relative comparison,
 *    just the new band the day has moved into. The degree threshold doesn't
 *    gate it, since a band boundary crossing is the signal; when today's high
 *    stays in the same band the callout is omitted and the normal range
 *    sentence stands. See
 *    [app.clothescast.core.domain.usecase.RenderInsightSummary].
 */
enum class DeltaFormat { DEGREES, BANDS }

/**
 * How the insight prose renders the clothes clause ("Wear …").
 *
 *  - [ITEMS] (default) names each triggered garment — the historical
 *    behaviour: "Wear a sweater.", "Wear a sweater and shorts."
 *  - [LAYER_COUNT] collapses the top garments to a perceived-warmth count
 *    (see [Garment.layerCount]) and renders "Wear 2 layers." Bottoms are
 *    suppressed in this mode — the whole point is a single warmth signal,
 *    so a trailing "and shorts" adds noise. The wear clause is dropped
 *    entirely when only a bottom rule fires (no top to count). The count
 *    is the *max* layer count across firing tops, not a sum — wearing a
 *    sweater (2) under a jacket (3) lands at 3 because the jacket defines
 *    the warmth tier, not 5.
 */
enum class ClothesFormat { ITEMS, LAYER_COUNT }

/**
 * Controls whether bottoms (shorts / pants / skirts / jeans) appear in the
 * spoken clothes clause.
 *
 *  - [ALWAYS] — bottoms appear regardless of [ClothesFormat]. In layer-count
 *    mode the wear clause becomes "Wear 2 layers and shorts." rather than
 *    suppressing the bottoms.
 *  - [IF_GARMENTS] (default) — bottoms appear only when [ClothesFormat] is
 *    [ClothesFormat.ITEMS]. In layer-count mode bottoms are dropped, matching
 *    the historical behaviour: a single warmth signal isn't usefully followed
 *    by "and shorts."
 *  - [NEVER] — bottoms never appear in the wear clause, even in items mode.
 *    A shorts-only firing emits no wear clause at all.
 *
 * Affects the spoken / prose wear clause only — the outfit card icon and the
 * "Why this outfit?" rationale still show the bottom the user is wearing
 * regardless.
 */
enum class BottomsFormat { ALWAYS, IF_GARMENTS, NEVER }

/**
 * Controls whether carried accessories (the umbrella) are *spoken* in the
 * insight prose.
 *
 *  - [ALWAYS] (default) — when a rain accessory is carried and the condition
 *    warrants it (RAIN / DRIZZLE / THUNDERSTORM), the prose names it: "Rain,
 *    bring an umbrella." / "Tonight, rain, bring an umbrella."
 *  - [NEVER] — the accessory never appears in the spoken / prose clause. Rain
 *    still surfaces ("Rain.") and the umbrella icon still shows on the outfit
 *    card; only the spoken mention is dropped. Lets the user see the umbrella
 *    without hearing it read aloud.
 *
 * Affects the spoken / prose clause only — the outfit card icon and the
 * recommended-items list still show the carried umbrella regardless. The
 * umbrella itself is still driven by the opt-in precip-keyed clothes rule.
 */
enum class AccessoriesFormat { ALWAYS, NEVER }

/**
 * Whether the insight prose says when precipitation is most likely.
 *
 *  - [NONE] (default) names the condition only: "Rain." / "Tonight, rain,
 *    bring a jacket." A single forecast hour can claim more precision than the
 *    hourly data backs, so this stays the default.
 *  - [WINDOW] says when, from the hours at or above the LIKELY bar (50%):
 *    one hour "at 2pm", one stretch "from 2 to 6pm", two spells "at 2 and
 *    6pm" (or "from 8 to 10am and at 6pm"), three or more "on and off from
 *    8am to 6pm", most of the period "all day" / "all night". Rain that never
 *    reaches 50% names its peak hour ("Chance of rain at 2pm."); rain only in
 *    the early hours (00:00–04:59) says "overnight".
 *
 * The post-midnight "overnight" on the evening rain heads-up shows either way.
 * [WINDOW] was stored as `PEAK_HOUR` before it covered more than the peak.
 */
enum class PrecipTimeFormat { NONE, WINDOW }

/**
 * Controls whether the morning insight's spoken clothes clause ("Wear a
 * jacket.") is emitted.
 *
 *  - [ALWAYS] (default) names the triggered clothing every morning — the
 *    historical behaviour.
 *  - [IF_CHANGED] names clothing only when today's recommended items differ
 *    from yesterday's, so an unchanged forecast stays silent on clothes.
 *  - [NEVER] never puts clothing in the morning prose.
 *
 * Affects the spoken/prose clause only — the outfit card, recommended items,
 * and "Why this outfit?" rationale are unaffected. Morning ([ForecastPeriod.TODAY])
 * only: yesterday's overnight data isn't available for a tonight comparison,
 * so the tonight insight always names clothing.
 */
enum class ClothesMentionMode { ALWAYS, IF_CHANGED, NEVER }

/**
 * Where a leading sentence fragment is allowed to survive. Used by two
 * independent insight controls:
 *  - the **period preamble** ("Today, it will be" / "Tonight, it will be") that
 *    fronts the temperature sentence, and
 *  - the **wear preamble** ("Wear " plus the leading article) that fronts the
 *    clothes clause — dropping it turns "Wear a sweater." into "Sweater."
 *
 *  - [ALWAYS] keeps the fragment on every surface — visual (Today card,
 *    notification, cast card, MQTT, bug report) and spoken (TTS).
 *  - [SPEECH_ONLY] keeps it only on the spoken (TTS) path and drops it from
 *    every visual/text surface. For the period preamble this generalises the
 *    long-standing Today-card behaviour (the card has its own period header) to
 *    all visual surfaces. The Format-settings preview shows the dropped
 *    fragment in parentheses — "(Today, it will be) 14° to 20°." — to signal
 *    "spoken, but hidden on screen."
 *  - [NEVER] drops it everywhere, spoken included.
 *
 * Honoured for English only (see `InsightFormatter.supportsNoLead`): other
 * locales fuse the lead into the sentence ("Heute wird es …") and have no
 * no-lead / bare templates, so they always render the full forms regardless of
 * this setting.
 */
enum class PreambleVisibility { ALWAYS, SPEECH_ONLY, NEVER }

/**
 * Where the spoken-aloud audio comes from.
 *
 * - [DEVICE] uses Android's on-device TextToSpeech engine. Free, fully offline once
 *   voices are installed, but quality varies by vendor.
 * - [GEMINI] uses Gemini's audio-output model (`gemini-3.8-flash-lite-tts`) over
 *   the BYOK Gemini key. Near-human quality, requires network at speak-time, costs
 *   a small amount per character. Falls back to [DEVICE] if the call fails.
 */
enum class TtsEngine { DEVICE, GEMINI }

/**
 * Steers the delivery style Gemini TTS sends with every request.
 *
 * - [WEATHER_FORECASTER] reads the briefing as a news weather presenter. Default.
 *   In English it is warm and natural (an American evening-news anchor for
 *   en-US, a composed national-news presenter elsewhere); other languages keep
 *   the national-news broadcast register — deliberate cadence, sentence-final
 *   lift, gentle emphasis on clothing advice.
 * - [SCIENCE_TEACHER], [HISTORIAN], [SPORTSCASTER], [STADIUM_ANNOUNCER],
 *   [STORYTELLER], [FITNESS_INSTRUCTOR], [MORNING_PRESENTER] — persona
 *   registers that shape *delivery* without rewriting the text.
 * - [PIRATE], [COWBOY] and [SCIFI_NARRATOR] are non-seasonal novelty
 *   registers; the playful ones permit brief in-character exclamations
 *   ("Arrr", "Howdy") and [SCIFI_NARRATOR] is a dry, deadpan British
 *   science-fiction guidebook voice (no named IP — just the register).
 * - [FATHER_CHRISTMAS], [VAMPIRE], [NEW_YEARS_HOST], [LEPRECHAUN],
 *   [KING], [QUEEN] and [PRESIDENT] are seasonal novelty registers ([VAMPIRE]
 *   is a classic-horror Transylvanian count for Halloween; [KING] /
 *   [QUEEN] evoke King Charles III / Queen Elizabeth II for occasions with a
 *   royal in the name; [PRESIDENT] evokes the solemn oratory of George
 *   Washington / Abraham Lincoln for Presidents' Day and the like). They're
 *   always available in the picker, and `holidayTtsStyle` (see HolidayVoice.kt)
 *   auto-selects the matching one around its holiday (Christmas, Halloween,
 *   New Year's, St Patrick's Day, the King's birthday, Presidents' Day, plus
 *   Talk Like a Pirate Day and Towel Day) for users who haven't picked a
 *   deliberate non-default style.
 *
 * Only consulted when [TtsEngine] == [TtsEngine.GEMINI]; the on-device engine
 * doesn't accept style prompts.
 */
enum class TtsStyle {
    WEATHER_FORECASTER,
    SCIENCE_TEACHER,
    HISTORIAN,
    SPORTSCASTER,
    STADIUM_ANNOUNCER,
    STORYTELLER,
    FITNESS_INSTRUCTOR,
    MORNING_PRESENTER,
    PIRATE,
    COWBOY,
    SCIFI_NARRATOR,
    FATHER_CHRISTMAS,
    VAMPIRE,
    NEW_YEARS_HOST,
    LEPRECHAUN,
    KING,
    QUEEN,
    PRESIDENT,
}

/**
 * User-selectable accent / language preference for spoken playback. Used by
 * each engine as best fits its capabilities:
 *
 *  - [TtsEngine.DEVICE] picks the actual voice to speak in (the Android
 *    TextToSpeech engine has separate en-US / en-GB / en-AU voices).
 *  - [TtsEngine.GEMINI] passes the locale through: for an English forecast as
 *    the request's `languageCode`, otherwise as a natural-language accent
 *    directive in its delivery style. Gemini's prebuilt voices are
 *    language-agnostic personalities and follow either.
 *
 * [SYSTEM] means "follow the phone's locale" — the right default for almost
 * everyone, since their device language already encodes their accent
 * preference. The explicit en-* options are for users whose phone locale
 * doesn't match the accent they want to hear (e.g. an en-AU speaker on an
 * en-US phone).
 */
enum class VoiceLocale(val bcp47: String?) {
    SYSTEM(null),
    EN_US("en-US"),
    EN_GB("en-GB"),
    EN_AU("en-AU"),
    EN_CA("en-CA"),
    DE_DE("de-DE"),
    DE_AT("de-AT"),
    DE_CH("de-CH"),
    FR_FR("fr-FR"),
    FR_CA("fr-CA"),
    IT_IT("it-IT"),
    ES_ES("es-ES"),
    ES_MX("es-MX"),
    CA_ES("ca-ES"),
    RU_RU("ru-RU"),
    PL_PL("pl-PL"),
    HR_HR("hr-HR"),
    SL_SI("sl-SI"),
    SR_RS("sr-Latn-RS"),
    SR_CYRL_RS("sr-Cyrl-RS"),
    BG_BG("bg-BG"),
    CS_CZ("cs-CZ"),
    SK_SK("sk-SK"),
    HU_HU("hu-HU"),
    RO_RO("ro-RO"),
    EL_GR("el-GR"),
    UK_UA("uk-UA"),
    PT_BR("pt-BR"),
    PT_PT("pt-PT"),
    NL_NL("nl-NL"),
    SV_SE("sv-SE"),
    DA_DK("da-DK"),
    NB_NO("nb-NO"),
    FI_FI("fi-FI"),
    ET_EE("et-EE"),
    LV_LV("lv-LV"),
    LT_LT("lt-LT"),
    TR_TR("tr-TR"),
    EN_ZA("en-ZA"),
    ID_ID("id-ID"),
    MS_MY("ms-MY"),
    FIL_PH("fil-PH"),
    SW_KE("sw-KE"),
    VI_VN("vi-VN"),
    TH_TH("th-TH"),
    ZH_CN("zh-CN"),
    ZH_TW("zh-TW"),
    HI_IN("hi-IN"),
    BN_BD("bn-BD"),
    JA_JP("ja-JP"),
    KO_KR("ko-KR"),
    AR_SA("ar-SA"),
    AR_EG("ar-EG"),
    AR_AE("ar-AE"),
    AR_MA("ar-MA"),
    HE_IL("he-IL"),
    FA_IR("fa-IR"),
    SQ_AL("sq-AL"),
    AM_ET("am-ET"),
}

/**
 * The user's region — drives the language used for rendered insight text and
 * the *default* unit choices for users who haven't explicitly picked units yet.
 *
 * [SYSTEM] (the default) means "follow the phone's locale": the right answer
 * for almost everyone, since their device language already encodes where they
 * are. The explicit en-* options are for users on a phone whose locale doesn't
 * match the region they want the app to behave as (e.g. an en-AU traveller on
 * an en-US phone).
 *
 * Distinct from [VoiceLocale]: that one is specifically about the *spoken
 * accent* of the audio playback — you might be in Australia but prefer a US
 * voice, or vice versa. Region is the higher-level "where am I" setting.
 */
enum class Region(val bcp47: String?) {
    SYSTEM(null),
    EN_US("en-US"),
    EN_GB("en-GB"),
    EN_AU("en-AU"),
    EN_CA("en-CA"),
    DE_DE("de-DE"),
    DE_AT("de-AT"),
    DE_CH("de-CH"),
    FR_FR("fr-FR"),
    FR_CA("fr-CA"),
    IT_IT("it-IT"),
    ES_ES("es-ES"),
    ES_MX("es-MX"),
    CA_ES("ca-ES"),
    RU_RU("ru-RU"),
    PL_PL("pl-PL"),
    HR_HR("hr-HR"),
    SL_SI("sl-SI"),
    SR_RS("sr-Latn-RS"),
    SR_CYRL_RS("sr-Cyrl-RS"),
    BG_BG("bg-BG"),
    CS_CZ("cs-CZ"),
    SK_SK("sk-SK"),
    HU_HU("hu-HU"),
    RO_RO("ro-RO"),
    EL_GR("el-GR"),
    UK_UA("uk-UA"),
    PT_BR("pt-BR"),
    PT_PT("pt-PT"),
    NL_NL("nl-NL"),
    SV_SE("sv-SE"),
    DA_DK("da-DK"),
    NB_NO("nb-NO"),
    FI_FI("fi-FI"),
    ET_EE("et-EE"),
    LV_LV("lv-LV"),
    LT_LT("lt-LT"),
    TR_TR("tr-TR"),
    EN_ZA("en-ZA"),
    ID_ID("id-ID"),
    MS_MY("ms-MY"),
    FIL_PH("fil-PH"),
    SW_KE("sw-KE"),
    VI_VN("vi-VN"),
    TH_TH("th-TH"),
    ZH_CN("zh-CN"),
    ZH_TW("zh-TW"),
    HI_IN("hi-IN"),
    BN_BD("bn-BD"),
    JA_JP("ja-JP"),
    KO_KR("ko-KR"),
    AR_SA("ar-SA"),
    HE_IL("he-IL"),
    FA_IR("fa-IR"),
    SQ_AL("sq-AL"),
    AM_ET("am-ET"),
}

data class UserPreferences(
    val schedule: Schedule,
    val deliveryMode: DeliveryMode,
    val region: Region = Region.SYSTEM,
    val temperatureUnit: TemperatureUnit,
    val windSpeedUnit: WindSpeedUnit,
    val temperatureUnitSetting: TemperatureUnitSetting = TemperatureUnitSetting.AUTO,
    val windSpeedUnitSetting: WindSpeedUnitSetting = WindSpeedUnitSetting.AUTO,
    val timeFormat: TimeFormat = TimeFormat.TWENTY_FOUR_HOUR,
    val timeFormatSetting: TimeFormatSetting = TimeFormatSetting.AUTO,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val clothesRules: List<ClothesRule>,
    /**
     * Which bottom garment the home-screen outfit picker falls back to when no
     * shorts / skirt / jeans rule fires — i.e. the user's "standard" trousers.
     * Defaults to [OutfitSuggestion.Bottom.LONG_PANTS]; the Settings "If no
     * rules match" card lets the user pick any of the [OutfitSuggestion.Bottom]
     * tiers so the home-screen icon matches what they actually wear when no
     * rule fires.
     */
    val defaultBottom: OutfitSuggestion.Bottom = OutfitSuggestion.Bottom.LONG_PANTS,
    /**
     * Which top garment the home-screen outfit picker falls back to when no
     * cold-weather rule fires. Defaults to [OutfitSuggestion.Top.TSHIRT]; the
     * Settings "If no rules match" card lets the user pick any of the
     * [OutfitSuggestion.Top] tiers (e.g. a polo-shirt-everyday user can flip
     * the fallback to [OutfitSuggestion.Top.POLO]).
     */
    val defaultTop: OutfitSuggestion.Top = OutfitSuggestion.Top.TSHIRT,
    /**
     * Top-to-bottom order of the reorderable home-screen sections (outfit /
     * insight). Always a complete, normalized list — see [HomeSection.normalize]
     * — so consumers can iterate it directly. Defaults to [HomeSection.DEFAULTS].
     */
    val homeSectionOrder: List<HomeSection> = HomeSection.DEFAULTS,
    /**
     * The fixed location to fetch weather for when [useDeviceLocation] is false (or as a
     * fallback when device location can't be resolved). Null when the user has not
     * configured one.
     */
    val location: Location? = null,
    /**
     * When true, the worker tries to read the device's coarse location at notify time
     * (network provider — no GPS hardware fix needed) and falls back to [location] /
     * platform default if the read fails or permission is not granted.
     */
    val useDeviceLocation: Boolean = false,
    val ttsEngine: TtsEngine = TtsEngine.DEVICE,
    /**
     * Prebuilt Gemini voice name (e.g. "Erinome", "Kore"). Only consulted when
     * [ttsEngine] == [TtsEngine.GEMINI]. Stored as a free-form string so adding
     * voices doesn't require a domain enum migration.
     */
    val geminiVoice: String = DEFAULT_GEMINI_VOICE,
    /**
     * Steers the style preamble for Gemini TTS. Default is
     * [TtsStyle.WEATHER_FORECASTER] — national-news broadcast delivery.
     * Users can switch to any of the character registers (pirate, cowboy,
     * etc.). Only consulted when [ttsEngine] == [TtsEngine.GEMINI].
     */
    val ttsStyle: TtsStyle = TtsStyle.WEATHER_FORECASTER,
    /**
     * On-device TextToSpeech voice ID (e.g. "en-us-x-tpc-network"). Only
     * consulted when [ttsEngine] == [TtsEngine.DEVICE]. `null` (the default)
     * means "auto-pick the highest-quality voice for [voiceLocale]" — the
     * existing behaviour for installs that predate the device-voice picker.
     * Stored as a free-form string so the device's installed-voice catalogue
     * doesn't have to round-trip through a domain enum.
     */
    val deviceVoice: String? = null,
    val voiceLocale: VoiceLocale = VoiceLocale.SYSTEM,
    /**
     * Master switch for all calendar access. When off, nothing reads the
     * device calendar regardless of the per-feature toggles below — event
     * mentions, holiday / birthday theming, and the Celebrations listing all
     * stay dark. The `READ_CALENDAR` prompt hangs off this toggle (on the
     * Calendar settings page). Off by default for fresh installs; the
     * repository derives `true` on read for existing installs that already had
     * any per-feature toggle on, so an upgrade never silently disables a
     * calendar feature the user had enabled. The per-feature toggles
     * ([useCalendarEvents], [themeFromCalendarHolidays],
     * [themeFromCalendarBirthdays]) are only consulted when this is on — see
     * [calendarEventMentionsActive] and friends. Turning the master off clears
     * those toggles (atomically, in the repository) so that re-enabling one
     * feature later — which flips the master back on — doesn't silently revive
     * the others.
     */
    val calendarEnabled: Boolean = false,
    /**
     * When true, the worker reads today's calendar events (via `READ_CALENDAR`)
     * and feeds them into the insight summary so the rendered string can
     * surface a heads-up motivated by an upcoming event (e.g. "Bring an
     * umbrella." when rain peaks during an event window). Event titles and
     * times never appear in the rendered prose — they only gate emission —
     * because the prose flows to Gemini TTS off-device. Gated by
     * [calendarEnabled] — see [calendarEventMentionsActive]. Off by default —
     * the user must both enable the toggle and grant the runtime permission
     * for events to actually be read.
     */
    val useCalendarEvents: Boolean = false,
    /**
     * Opt-in: theme the Today screen on holidays detected in synced Google
     * calendars (Diwali, Eid, Lunar New Year, etc. — gaps in the curated
     * [HolidayCatalog]). Curated holiday theming is unaffected and keeps
     * firing by default; this toggle only controls Google-calendar
     * augmentation. Reading the calendar requires `READ_CALENDAR`, prompted
     * by the toggle on the Holiday settings screen.
     */
    val themeFromCalendarHolidays: Boolean = false,
    /**
     * Opt-in: theme the Today screen on birthdays detected in synced
     * calendars (Google's auto-Birthdays calendar, the new Birthday event
     * type, or user-entered "<name>'s birthday" events). Off by default.
     * Like [themeFromCalendarHolidays], requires `READ_CALENDAR`.
     */
    val themeFromCalendarBirthdays: Boolean = false,
    /**
     * Set to true once the user dismisses the Today-screen "Celebration
     * themes" promo card via its X button. Hides the card permanently even
     * if both theming toggles remain off — same pattern as
     * [telemetryNoticeAcked]. The card also auto-hides when either theming
     * toggle is on.
     */
    val celebrationCardDismissed: Boolean = false,
    /**
     * Set to true once the user dismisses (or follows through on) the
     * Today-screen "Customize your clothes" promo card, which points the
     * user at Clothes settings so they know the per-temperature rules
     * are theirs to tune. The card also auto-hides the moment
     * [clothesRules] diverges from [ClothesRule.DEFAULTS] — the user
     * has clearly found the thing the card was pointing at, so the
     * promo's done its job regardless of this flag.
     */
    val clothesPromoCardDismissed: Boolean = false,
    /**
     * Set to true once the user acts on the Today-screen "Automatic
     * ClothesCasts" promo card — either dismissing it via the X button or
     * following its CTA into the schedule page. Either action retires the card
     * for good; it no longer keys off the schedule switches (so the promo still
     * surfaces when no slot is enabled — the default now — instead of being
     * hidden before the user ever saw it). Same "dismiss or follow through"
     * pattern as [clothesPromoCardDismissed].
     */
    val scheduleCardDismissed: Boolean = false,
    /**
     * Set to true once the user dismisses the Today-screen "Preview your daily
     * ClothesCast now" promo card via its X button. Unlike
     * [scheduleCardDismissed], this card *appears* once a schedule slot is
     * enabled (it points at the play button for the cast they just scheduled),
     * so only the explicit dismissal hides it.
     */
    val playCardDismissed: Boolean = false,
    /**
     * Set to true once the user acts on the Today-screen "Try high quality
     * voices" promo card — either dismissing it via the X button or following
     * its CTA into Voice settings. The card nudges users without a Gemini API
     * key toward setting one up so casts can use the higher-quality Gemini
     * voices; it's *additionally* gated on no key being configured (so it
     * never shows once the user has Gemini set up), but this flag makes the
     * dismissal stick even before then. Same "dismiss or follow through"
     * pattern as [clothesPromoCardDismissed].
     */
    val geminiPromoCardDismissed: Boolean = false,
    /**
     * True once the user has dismissed the Today-screen Google forecast promo
     * card or followed it to Forecasters settings. The card shows to everyone
     * until then (maintainer, 2026-10-19).
     */
    val googleForecastPromoCardDismissed: Boolean = false,
    /**
     * True once the user has dismissed the Today-screen weather alerts promo
     * card or followed it to Alerts settings. It shows only with alerts off,
     * where a source covers the forecast place's country (docs/ALERTS.md →
     * Settings).
     */
    val weatherAlertsPromoCardDismissed: Boolean = false,
    /**
     * True once the scheduled run has told a signed-out user that the free
     * Gemini voice now needs Google sign-in (and spoke with the device voice
     * instead). Shown once, so the notice doesn't repeat every run; reset by
     * signing in, so a later sign-out gets told again.
     */
    val geminiSignInNoticeShown: Boolean = false,
    /**
     * Bumped to `System.currentTimeMillis()` whenever the user re-grants
     * `READ_CALENDAR` via the in-app permission flow. Exists purely to
     * force the [SettingsRepository.preferences] flow to re-emit so any
     * downstream consumer that derives state from a calendar read (today
     * the [HolidayResolver]+[ThemeForToday] combine in `TodayViewModel`)
     * picks up the new permission state immediately, instead of waiting
     * for the next pref edit or midnight rollover. Carries no other
     * semantic — readers should not branch on its value.
     */
    val calendarPermissionRecheckTick: Long = 0L,
    /**
     * Master switch for the morning / "daily" insight. Off by default — both
     * scheduled slots are opt-in now that there's no first-run onboarding to
     * gather the notification permission upfront. The user turns the slot on
     * from the schedule page, which is where the just-in-time POST_NOTIFICATIONS
     * prompt fires (see ScheduleSettings), so we never schedule a morning
     * notification the user was never asked to allow. The Today-screen
     * "Automatic ClothesCasts" promo points them there. When off the worker
     * skips the entire morning pipeline (no fetch, no notification, no TTS, no
     * widget refresh from that path). Like [tonightEnabled], also opt-in.
     */
    val dailyEnabled: Boolean = false,
    /**
     * When the evening / "tonight" insight should fire. Distinct from [schedule]
     * (the morning slot) so the user can keep the morning at 07:00 and still
     * tweak the evening time independently. Default is 19:00 every day.
     */
    val tonightSchedule: Schedule = Schedule.defaultTonight(schedule.zoneId),
    /**
     * Master switch for the evening / "tonight" insight. Off by default —
     * unlike [dailyEnabled], the evening cast stays opt-in; the user enables
     * (and disables) it from the schedule page.
     */
    val tonightEnabled: Boolean = false,
    /**
     * Delivery mode for the evening / "tonight" insight. Distinct from
     * [deliveryMode] (the morning slot) so the user can keep the morning as a
     * silent notification and have the evening read itself out, or vice versa.
     * The repository falls the stored tonight value back to [deliveryMode] when
     * absent so existing installs keep their old "shared mode" behaviour until
     * the user explicitly diverges them.
     */
    val tonightDeliveryMode: DeliveryMode = deliveryMode,
    /**
     * When true, the nightly insight only posts a notification (and only speaks
     * via TTS) on evenings with calendar events; on event-free evenings it
     * still refreshes silently — caches the insight and updates the widget /
     * Today card — but skips the notification entirely. When false (default),
     * the silent notification channel still posts a no-sound notification on
     * empty evenings, which is what the existing tonight notifier did.
     */
    val tonightNotifyOnlyOnEvents: Boolean = false,
    /**
     * When true, the morning insight tacks on a clothing tip keyed to any
     * evening calendar event's *evening* forecast slice — e.g. "Tonight, bring
     * a jacket." The event itself is never named in the prose (it stays on
     * device). The tip is gated on [useCalendarEvents] (no events without
     * that), and only fires when at least one clothes rule triggers against
     * the evening hourly slice. Off by default — even with calendar events
     * enabled, the morning insight stays focused on the day ahead until the
     * user opts the evening extras in.
     */
    val dailyMentionEveningEvents: Boolean = false,
    /**
     * Whether — and when — the morning insight names the clothing its rules
     * trigger. See [ClothesMentionMode]. Morning ([ForecastPeriod.TODAY]) and
     * prose only; defaults to [ClothesMentionMode.ALWAYS] to preserve the
     * existing behaviour.
     */
    val clothesMentionMode: ClothesMentionMode = ClothesMentionMode.ALWAYS,
    /**
     * How the insight prose renders the temperature-range clause: dropped
     * ([RangeFormat.NONE]), numeric ([RangeFormat.DEGREES], default), or band
     * words ([RangeFormat.BANDS]). The numbers still show beside the thermometer
     * on the smart-display outfit card regardless — those come straight from the
     * hourly forecast, not the prose. See [InsightFormatter] for the rendering.
     */
    val rangeFormat: RangeFormat = RangeFormat.DEGREES,
    /**
     * How the insight prose renders the clothes clause: list of items
     * ([ClothesFormat.ITEMS], default — "Wear a sweater.") or perceived
     * layer count ([ClothesFormat.LAYER_COUNT] — "Wear 2 layers."). The
     * outfit card and item icons are unaffected — only the prose changes.
     * See [InsightFormatter] and [Garment.layerCount].
     */
    val clothesFormat: ClothesFormat = ClothesFormat.ITEMS,
    /**
     * Controls whether bottoms appear in the prose wear clause. See
     * [BottomsFormat]. Defaults to [BottomsFormat.IF_GARMENTS] — preserves the
     * historical behaviour: bottoms are shown in items mode and dropped in
     * layer-count mode.
     */
    val bottomsFormat: BottomsFormat = BottomsFormat.IF_GARMENTS,
    /**
     * Controls whether the carried umbrella is spoken in the prose. See
     * [AccessoriesFormat]. Defaults to [AccessoriesFormat.ALWAYS] — the
     * historical behaviour, where rain folds the umbrella into the precip
     * clause. [AccessoriesFormat.NEVER] drops the spoken mention while the
     * outfit-card icon still shows it.
     */
    val accessoriesFormat: AccessoriesFormat = AccessoriesFormat.ALWAYS,
    /** Whether the prose says when precipitation is most likely. See [PrecipTimeFormat]. */
    val precipTimeFormat: PrecipTimeFormat = PrecipTimeFormat.NONE,
    /**
     * Where the period preamble ("Today, it will be" / "Tonight, it will be")
     * fronting the temperature sentence is allowed to survive. See
     * [PreambleVisibility]. Defaults to [PreambleVisibility.ALWAYS] for now — the
     * drop is English-only, so until the other locales are translated the
     * shipped default keeps the full lead-in everywhere and users opt in to
     * trimming it. See [InsightFormatter].
     */
    val periodPreamble: PreambleVisibility = PreambleVisibility.ALWAYS,
    /**
     * Where the wear preamble ("Wear " plus the leading article) fronting the
     * clothes clause is allowed to survive — dropping it turns "Wear a sweater."
     * into "Sweater." See [PreambleVisibility]. Defaults to
     * [PreambleVisibility.ALWAYS] so existing installs see byte-identical prose.
     * English-only; see [InsightFormatter].
     */
    val wearPreamble: PreambleVisibility = PreambleVisibility.ALWAYS,
    /**
     * Feels-like delta (in °C) the day must differ from yesterday by before the
     * "…warmer/cooler than yesterday" clause is emitted. `null` turns the clause
     * off entirely. Defaults to 3.0°C, the historical hard-coded threshold. See
     * [app.clothescast.core.domain.usecase.RenderInsightSummary].
     */
    val deltaThresholdC: Double? = 3.0,
    /**
     * How the change clause is phrased: a numeric degree delta ([DeltaFormat.DEGREES],
     * default) or a [TemperatureBand] transition ([DeltaFormat.BANDS]). In band
     * mode the clause fires on a band boundary crossing of the feels-like high
     * rather than the [deltaThresholdC] degree threshold. See
     * [app.clothescast.core.domain.usecase.RenderInsightSummary].
     */
    val deltaFormat: DeltaFormat = DeltaFormat.DEGREES,
    /**
     * Master switch for sending Firebase Analytics + Crashlytics payloads off
     * device. Default on so crash reports for the long tail of installs reach
     * the developer without each user finding the toggle, but a non-blocking
     * banner on Today on first launch surfaces the setting and a one-tap path
     * to flip it off (see Privacy in Settings). The contract for what may /
     * may not appear in those payloads is in PRIVACY.md — calendar event
     * data, location, insight prose, and API keys are all out of scope.
     */
    val telemetryEnabled: Boolean = true,
    /**
     * True once the user has dismissed the one-time telemetry-notice banner on
     * Today. The banner exists to make the default-on choice transparent — it
     * disappears for good after a single tap, regardless of whether the user
     * left telemetry on or flipped it off in Settings. Stored separately from
     * [telemetryEnabled] so a user who turns telemetry off and on again
     * doesn't see the banner re-surface; once they've seen it once, it's done.
     */
    val telemetryNoticeAcked: Boolean = false,
    /**
     * Which app-specific colour palette to use for the per-model chart
     * overlays and the confidence-chip / low-confidence-callout backgrounds.
     * Defaults to [ColorPalette.RAINBOW] — the existing pink / orange /
     * green model lines and Material teal / red confidence tints. The user
     * can pick [ColorPalette.ACCESSIBLE] in Display settings to swap both
     * for an Okabe-Ito-derived palette that stays distinguishable under
     * deuteranopia, protanopia, and tritanopia.
     */
    val colorPalette: ColorPalette = ColorPalette.RAINBOW,
    /**
     * The app's own text size, as a multiplier on top of the system font
     * scale: 1.0 is the system's size. Applied through mikelward/androidzoom,
     * which owns the range and clamps whatever is stored here, so a corrupt
     * value can't size text to nothing.
     */
    val fontScale: Float = DEFAULT_APP_FONT_SCALE,
    /** Whether a two-finger pinch anywhere in the app adjusts [fontScale]. */
    val pinchFontSize: Boolean = true,
    /**
     * User overrides for the fill colour of each top-garment icon (the
     * shirt / sweater / jacket pictures shown on Today, the home-screen
     * widget, and notification large icons). Keyed by [OutfitSuggestion.Top]
     * since that's the rendered icon tier — `Garment` (the rule-list
     * catalogue) has entries like `hoodie` and `shirt` that share an icon
     * with `sweater` / `polo`, so colouring per icon is what matches the
     * user's mental model of "the jacket icon."
     *
     * Stored as packed ARGB ([Int.toLong] of an ARGB int — a `Long` so the
     * top byte's alpha doesn't sign-extend). A missing entry means "use the
     * baked-in default colour from the XML," so existing installs read empty
     * and render byte-identical to today. The stroke is auto-derived as a
     * darker shade of the chosen fill at render time; only the fill is
     * persisted.
     */
    val outfitTopColors: Map<OutfitSuggestion.Top, Long> = emptyMap(),
    /** Sibling of [outfitTopColors] for the bottom-garment icons. */
    val outfitBottomColors: Map<OutfitSuggestion.Bottom, Long> = emptyMap(),
    /** Sibling of [outfitTopColors] for the optional gloves (hands) overlay. */
    val outfitHandsColors: Map<OutfitSuggestion.Hands, Long> = emptyMap(),
    /** Sibling of [outfitTopColors] for the optional carried umbrella overlay. */
    val outfitCarriedColors: Map<OutfitSuggestion.Carried, Long> = emptyMap(),
    /** Sibling of [outfitTopColors] for the optional rain-jacket outer overlay. */
    val outfitOuterColors: Map<OutfitSuggestion.Outer, Long> = emptyMap(),
    /** Sibling of [outfitTopColors] for the optional beanie (head) overlay. */
    val outfitHeadColors: Map<OutfitSuggestion.Head, Long> = emptyMap(),
    /**
     * Holiday themes the user wants to participate in. When today matches an
     * enabled holiday's date predicate, the Today screen recolours the outfit
     * preview to the holiday palette and shows a small banner. Default is
     * all-on — every holiday surfaces until the user opts out; the per-holiday
     * checkboxes in Settings → Holidays make the list discoverable so a user
     * who only cares about Christmas can pare it down to one. No region gate:
     * the toggle is the user's signal, not their locale.
     *
     * Stored as the enum-name [Set] (DataStore stringSet); unknown names on
     * read are dropped silently so a forward-compat downgrade doesn't crash
     * the flow. Missing key on first read seeds the default (all on).
     */
    /**
     * Country picker for the holiday filter. Default ([home]=true,
     * [current]=true) shows locale + weather-location country + universal
     * holidays. Per-country ON / OFF overrides
     * ([HolidayCountrySelection.countryOverrides]) layer on top — a user
     * can pin France even from Australia or hide their own country.
     * Drives the auto resolution of every holiday's [HolidayOverride.AUTO]
     * state.
     */
    val holidayCountrySelection: HolidayCountrySelection = HolidayCountrySelection(),
    /**
     * Per-holiday explicit overrides. Missing entries default to
     * [HolidayOverride.AUTO] — holidays follow the country picker. Only
     * [HolidayOverride.ON] and [HolidayOverride.OFF] are persisted; the
     * map is sparse so a fresh install carries no per-holiday state at
     * all and Auto is implicit. Stored as `ID:STATE` pairs in a
     * stringSet so unknown holiday ids (from a downgrade across a
     * future-added entry) drop silently on read.
     */
    val holidayOverrides: Map<HolidayId, HolidayOverride> = emptyMap(),
    /**
     * Per-calendar enable/disable overrides, keyed by the calendar's stable
     * provider id ([CalendarInfo.id]). Sparse: a present entry is an explicit
     * user choice (`true` = read this calendar, `false` = ignore it); an
     * absent entry means "follow the calendar's visibility in the host
     * calendar app". So the effective decision for a calendar is
     * `calendarOverrides[id] ?: visible`, and a fresh install (empty map)
     * simply mirrors what the user sees in Google Calendar. Disabling a
     * calendar removes its events from theming, evening extras, the
     * listings, *and* the insight prose fed to the TTS — strictly less data
     * leaves the device. Stored as `STATE:id` pairs in a stringSet (STATE
     * first so a colon inside the id can't confuse the split).
     */
    val calendarOverrides: Map<String, Boolean> = emptyMap(),
    /**
     * Which numerical-weather-prediction models the multi-model confidence
     * fetcher consults — or `null` for "auto, derive from current location"
     * (see [ForecastModel.defaultsFor]). Fresh installs default to null so
     * a user who never opens the Forecasters picker gets a region-appropriate
     * trio (UKMO + ECMWF + ICON over the British Isles, JMA over Japan,
     * GEM + ECMWF + ICON over North America, etc.) that follows them if they
     * move. The first explicit pick in the picker switches this to a non-null
     * Set; flipping the Auto switch back on clears it to null again.
     *
     * Stored as a [Set] because order doesn't matter — the URL builder
     * sorts to a deterministic comma-separated list, and the confidence
     * chip / per-model chart don't depend on a particular ordering.
     */
    val forecastModels: Set<ForecastModel>? = null,
    /**
     * Persisted chart-colour slot per forecaster ([ForecastModel.openMeteoId] →
     * slot index). Computed on every explicit [forecastModels] write via
     * [ForecastModel.assignColorSlots] so a forecaster surviving an edit keeps
     * its colour and only newly-added ones pick up a fresh slot. Empty until the
     * user customises; in Auto mode the assignment is derived from the default
     * set at read time. The chart palette resolves slot → colour from its pool.
     */
    val forecasterColorSlots: Map<String, Int> = emptyMap(),
    /**
     * The Google forecaster's switch, independent of Auto and of the
     * Open-Meteo picks in [forecastModels]: it adds Google whichever way those
     * are chosen. Google needs a key of the user's own or Google sign-in, so
     * Auto never turns it on by itself.
     */
    val googleForecast: Boolean = false,
    /**
     * Official weather alerts on Today, with notifications (docs/ALERTS.md).
     * Off by default (maintainer, 2026-10-22): turning it on needs a route to
     * Google — Google sign-in, or a key of the user's own.
     */
    val weatherAlerts: Boolean = false,
    /** Which alert levels post a notification; see [AlertNotifyLevel]. */
    val weatherAlertsNotifyLevel: AlertNotifyLevel = AlertNotifyLevel.DEFAULT,
    /**
     * Optional Smart Home / Home Assistant MQTT bridge. When [mqttBridgeEnabled]
     * is true and [mqttHost] is set, the worker publishes the rendered insight
     * prose to a retained topic on the user's MQTT broker after each twice-daily
     * refresh, so Home Assistant (or any MQTT-aware consumer) can speak it on
     * a sensor trigger without reimplementing the clothes / insight logic in HA.
     * Off by default — this relaxes the "insight prose never leaves the device"
     * guarantee, so it's opt-in and surfaced in Settings → Smart Home with an
     * inline privacy note that links to PRIVACY.md.
     *
     * Topics are derived from [mqttTopic] as the prefix + the lowercased
     * [ForecastPeriod] name + a payload-kind suffix (`text`, `image`,
     * `audio`), so morning and evening insights are separately addressable
     * from HA automations and each modality lives on its own retained
     * topic — e.g. `clothescast/default/today/text`,
     * `clothescast/default/today/image`, `clothescast/default/today/audio`.
     */
    val mqttBridgeEnabled: Boolean = false,
    val mqttHost: String? = null,
    val mqttPort: Int = DEFAULT_MQTT_PORT,
    val mqttUseTls: Boolean = false,
    val mqttUsername: String? = null,
    /**
     * The EFFECTIVE base topic every publish uses: [mqttTopicOverride] when the
     * user typed one, else the topic [customName] implies
     * ([mqttTopicForName] — [DEFAULT_MQTT_TOPIC] with no name). The repository
     * derives it on read; nothing stores it directly.
     */
    val mqttTopic: String = DEFAULT_MQTT_TOPIC,
    /**
     * The topic the user typed into Settings → Smart Home, or null when the
     * field is empty and the topic follows [customName]. A typed topic is the
     * user's own: a Name edit never changes it.
     */
    val mqttTopicOverride: String? = null,
    /**
     * When on (default), suppresses the phone speaker when an MQTT publish
     * actually shipped audio for this period. The mirror of
     * [castSkipPhoneSpeech] for the MQTT bridge: the assumption is that
     * the user has wired Home Assistant (or whatever consumes the bridge
     * topics) to read the forecast aloud, so doubling up on the phone is
     * redundant. Publishes that didn't include audio (Gemini synth failed,
     * device TTS only) don't trigger the suppression — the phone speaker
     * is what speaks in that path. The phone *notification* still posts
     * per [deliveryMode]; only TTS playback is affected. An explicit Play
     * tap overrides this — the user asked this phone to speak now, so it
     * always does even when the bridge published the forecast.
     */
    val mqttSkipPhoneSpeech: Boolean = true,
    /**
     * The Cast receiver the user picked in Settings → Smart Home → Cast.
     * Null when no device has been chosen — the cast pipeline no-ops until
     * the user picks one from the discovered routes. Stable across reboots;
     * the friendly name is cached separately in [castRouteName] because the
     * route only re-appears in the discovery list when the device is on the
     * LAN, and we want the Settings row to keep showing the chosen device
     * even while it's powered off.
     */
    val castRouteId: String? = null,
    /**
     * Friendly display name for [castRouteId], captured at pick time so the
     * Settings row reads "Living-room display" even when the device is off
     * and live discovery returns nothing. Refreshed opportunistically when
     * the device next surfaces in a discovery scan.
     */
    val castRouteName: String? = null,
    /**
     * Master switch for scheduled casting. Off by default — casting is an
     * opt-in smart-home destination, and turning it on is the single action
     * that requests the notification permission and runs the speech setup
     * (cast audio needs Gemini). When off, scheduled runs skip the cast
     * destination regardless of [castMorning] / [castTonight], and the
     * per-period toggles / route picker can't activate delivery on their own.
     * The "Cast now" manual test action is unaffected — it's a one-off driven
     * by the user pressing a button.
     */
    val castEnabled: Boolean = false,
    /**
     * Per-period cast toggles. When off, the worker doesn't cast at that
     * period even if a route is picked — useful for users who want the
     * morning forecast on the smart display but not a tonight follow-up
     * (or vice versa). Default on for both; the picker itself is the
     * primary on/off switch.
     */
    val castMorning: Boolean = true,
    val castTonight: Boolean = true,
    /**
     * When on (default), suppresses the phone speaker when an
     * audio-carrying cast actually plays. The smart display is handling
     * the audio; doubling up on the phone is redundant. Image-only casts
     * (Gemini unavailable, smart display showing the outfit PNG silently)
     * don't trigger the suppression — the phone speaker is what speaks in
     * that path. The phone *notification* still posts per [deliveryMode];
     * only TTS playback is affected. An explicit Play tap overrides this —
     * the user asked this phone to speak now, so it always does even when
     * the cast is playing.
     */
    val castSkipPhoneSpeech: Boolean = true,
    /**
     * Optional name set on Settings → Smart Home, e.g. "Alex's". Null when
     * unset (a blank entry is stored as null). When set it heads the outfit
     * card ("Alex's 7am ClothesCast"), names the Home Assistant device
     * ("Alex's ClothesCast"), and derives [mqttTopic] via [mqttTopicForName]
     * while [mqttTopicOverride] is null.
     */
    val customName: String? = null,
    /**
     * Base topics whose Home Assistant discovery configs may still be retained
     * on the broker and should be cleared: each effective topic the user moved
     * away from (by a Name or topic edit) is added, and the next publish clears
     * its configs and drops it from the set once every clear landed. Never
     * holds the current [mqttTopic] after a successful publish.
     */
    val mqttDiscoveryTopics: Set<String> = emptySet(),
) {
    /**
     * Effective per-feature flags: a feature reads the calendar only when the
     * master [calendarEnabled] switch is on *and* its own toggle is on. Every
     * calendar consumer should branch on these rather than the raw toggles so
     * the master switch can't be bypassed.
     */
    val calendarEventMentionsActive: Boolean get() = calendarEnabled && useCalendarEvents
    val calendarHolidayThemingActive: Boolean get() = calendarEnabled && themeFromCalendarHolidays
    val calendarBirthdayThemingActive: Boolean get() = calendarEnabled && themeFromCalendarBirthdays

    companion object {
        const val DEFAULT_GEMINI_VOICE = "Despina"
        const val DEFAULT_MQTT_PORT = 1883
        const val DEFAULT_MQTT_TLS_PORT = 8883
        const val DEFAULT_MQTT_TOPIC = "clothescast/default"

        /**
         * The MQTT topic a [customName] implies: `clothescast/<slug>`, or
         * [DEFAULT_MQTT_TOPIC] when the name is unset or slugs to nothing.
         */
        fun mqttTopicForName(name: String?): String {
            val slug = mqttTopicSlug(name)
            return if (slug.isEmpty()) DEFAULT_MQTT_TOPIC else "clothescast/$slug"
        }
    }
}

/**
 * A topic-safe slug of a user-typed name: lowercased, punctuation removed
 * (not replaced, so "Alex's" → "alexs"), whitespace runs → "_", anything
 * outside ASCII `[a-z0-9_]` dropped, and leading / trailing "_" trimmed.
 * "Mary Jo" → "mary_jo". Empty for a null, blank or all-non-ASCII name.
 */
fun mqttTopicSlug(name: String?): String {
    if (name.isNullOrBlank()) return ""
    return name.trim()
        .lowercase()
        .replace(Regex("\\s+"), "_")
        .replace(Regex("[^a-z0-9_]"), "")
        .replace(Regex("_+"), "_")
        .trim('_')
}

/**
 * Numerical weather prediction model the multi-model confidence fetcher can
 * consult. Each entry's [openMeteoId] is the string Open-Meteo's `models=`
 * parameter expects — the data layer reads it when building the URL, so the
 * domain doesn't have to leak Open-Meteo specifics anywhere else.
 *
 * The set the user has enabled lives at [UserPreferences.forecastModels].
 * Default is a blend chosen for dynamical-core diversity *and* a long
 * enough horizon to cover the second week: ECMWF (0.25°), GFS, ICON for
 * the high-resolution first week, plus GEM and AIFS to keep two or more
 * models reporting through days 8-14, where ICON (and the regional locals)
 * fall silent after ~day 7. Users who care about the spread (or whose
 * region has a stronger regional model) can swap in others via the
 * Forecasters picker.
 *
 * Note on horizon: ICON stops at ~day 7 and the regional locals (UKMO,
 * ARPEGE, JMA) are short-range too, so they only paint the first week.
 * ECMWF IFS 0.25° and AIFS reach ~day 15 and GFS ~day 16, so those carry
 * the second-week charts; GEM reaches ~day 10, reinforcing days 8-10.
 *
 * Note on temporal cadence: ECMWF IFS, GEM, UKMO, JMA, and BOM are 3- or
 * 6-hourly on the open-data feed Open-Meteo distributes, which Open-Meteo
 * interpolates to hourly. ICON, GFS, and ARPEGE are natively hourly. AIFS
 * is a 6-hourly AI model interpolated to hourly and exposes a reduced set of
 * hourly fields, so it may not contribute a line to every diagnostic chart;
 * the per-field null-drop path in MultiModelConfidenceFetcher omits whatever
 * series it doesn't return. This matters for the per-model chart's
 * hour-by-hour curves but not for the daily-aggregate confidence chip.
 */
enum class ForecastModel(val openMeteoId: String, val requiresGeminiKey: Boolean = false) {
    // Order matters: the chart's MODEL_DRAW_ORDER and the per-model legend
    // derive from `entries`, so the per-overlay z-order on Today's charts is
    // best_match first (drawn underneath as a thicker reference baseline)
    // then the entry order below on top. Keep the original shipping trio
    // (ECMWF / GFS / ICON) at the head of the enum so the consulted-model
    // layering stays pixel-identical to pre-picker builds; new models
    // append in geographical-spread order (NA → Europe → Asia-Pacific),
    // then the global AI model (AIFS) last so it draws on top.
    //
    // ECMWF_IFS025 replaced the older ECMWF_IFS04: Open-Meteo moved the IFS
    // open-data feed from 0.4° to 0.25° on 2024-02-01, which is finer-grid
    // (better over coast and mountains) and reaches ~day 15 instead of
    // coarsening at ~day 6. Stored selections naming the old id are migrated
    // forward in SettingsRepository.
    ECMWF_IFS025("ecmwf_ifs025"),
    GFS_SEAMLESS("gfs_seamless"),
    ICON_SEAMLESS("icon_seamless"),
    GEM_SEAMLESS("gem_seamless"),
    METEOFRANCE_SEAMLESS("meteofrance_seamless"),
    UKMO_SEAMLESS("ukmo_seamless"),
    JMA_SEAMLESS("jma_seamless"),
    ECMWF_AIFS025_SINGLE("ecmwf_aifs025_single"),

    // Google's Maps-Platform Weather forecast, treated as just another
    // forecaster: selectable on the Forecasters page, drawn on the charts, and
    // a vote in the consensus blend + confidence. It is NOT an Open-Meteo model
    // — [requiresGeminiKey] marks it so callers filter it out of Open-Meteo's
    // `models=` list (which would 400 on an unknown id) and out of [defaultsFor]
    // (it's opt-in only). It contributes only when the user has a Gemini key
    // configured; Google's AIza key also authorizes weather.googleapis.com when
    // that project has the Weather API enabled. The `openMeteoId` "google" is
    // reused purely as the per-model map / chart-overlay key.
    GOOGLE_WEATHER("google", requiresGeminiKey = true);
    // BOM_ACCESS_GLOBAL deliberately excluded — Open-Meteo's BOM docs note
    // that "BOM is currently upgrading its key platforms and services. During
    // this process, open-data delivery has been temporarily suspended." With
    // open-data suspended, requesting BOM returns no usable fields and the
    // model silently disappears from the chart. Re-add the enum entry +
    // palette colours when BOM resumes delivery (the Forecasters picker
    // already shows a disabled BOM row with an "under maintenance" subtitle
    // so the option's discoverable while we wait).
    // See https://open-meteo.com/en/docs/bom-api

    companion object {
        /**
         * The location-agnostic default set used by [defaultsFor] when no
         * location is known yet (fresh install before first GPS fix) or when
         * the location doesn't sit in any of the regional branches, and as
         * the recovery set when the user has somehow deselected everything
         * (the picker's UI prevents that, but a hand-edited DataStore could).
         *
         * Three models, like every Auto set (see [defaultsFor]): ECMWF (0.25°)
         * and ICON for the high-resolution first week, plus GEM, which keeps a
         * second voice reporting to ~day 10 once ICON drops out at ~day 7.
         *
         * GFS was the fifth and was removed along with its North America
         * slot (see [defaultsFor]). A mean-based consensus has no way to
         * discount a member that is wrong in a consistent direction: GFS's
         * rainfall record is not noisy-but-unbiased error that averaging
         * cancels, it is a systematic failure to produce rain at all (POD
         * 0.49 with FAR 0.04 against ERA5), so including it drags the
         * blended chance of rain toward dry on every wet day. Weaker members
         * are worth keeping when their errors are decorrelated; this one's
         * are not.
         *
         * What this set gives up, and why it is acceptable: over Australia
         * and the other regions that land here, ECMWF and GEM both carry
         * precipitation probability well into the second week (ICON stops at
         * ~day 7), so the rain surfaces still have two independent
         * longer-range voices without GFS.
         */
        val DEFAULTS: Set<ForecastModel> = setOf(
            ECMWF_IFS025,
            ICON_SEAMLESS,
            GEM_SEAMLESS,
        )

        /**
         * The Open-Meteo `models=` ids for [models], excluding any forecaster
         * that isn't an Open-Meteo model (currently [GOOGLE_WEATHER]). Use this
         * everywhere the selection is turned into an Open-Meteo request so a
         * non-Open-Meteo id never reaches the API (it would 400 the whole batch).
         */
        fun openMeteoIds(models: Iterable<ForecastModel>): List<String> =
            models.filterNot { it.requiresGeminiKey }.map { it.openMeteoId }

        /**
         * Most forecasters the picker lets a user enable at once, and so the
         * number of distinct chart colours needed. The chart palette carries a
         * pool of exactly this many colours, assigned to the selected
         * forecasters via [assignColorSlots]; the picker enforces the same cap.
         */
        const val MAX_MODELS = 5

        /**
         * Assigns each forecaster in [selection] a colour slot in `0 until
         * [slotCount]`, reusing [prior] so a forecaster surviving an edit keeps
         * its colour. Survivors keep their prior slot; newly-added forecasters
         * take the lowest free slot, in enum order for determinism. Returned map
         * is keyed by [openMeteoId] (so it lines up with the chart's per-model
         * map). [selection] is expected to fit within [slotCount] (the picker
         * caps it at [MAX_MODELS]); were it ever larger, the overflow wraps.
         */
        fun assignColorSlots(
            selection: Set<ForecastModel>,
            prior: Map<String, Int>,
            slotCount: Int = MAX_MODELS,
        ): Map<String, Int> {
            val ordered = entries.filter { it in selection }
            val result = LinkedHashMap<String, Int>()
            ordered.forEach { model ->
                prior[model.openMeteoId]?.let { result[model.openMeteoId] = it }
            }
            val free = (0 until slotCount).filterTo(ArrayDeque()) { it !in result.values.toSet() }
            ordered.forEach { model ->
                if (model.openMeteoId !in result) {
                    result[model.openMeteoId] = free.removeFirstOrNull() ?: (result.size % slotCount)
                }
            }
            return result
        }
    }
}

/**
 * App-specific colour palette for the chart overlays and confidence cards.
 * The name carries the user-facing semantics rather than a "colourblind
 * accommodation" framing: [RAINBOW] is the saturated pink / orange / green
 * trio the app shipped with, [ACCESSIBLE] is an Okabe-Ito-derived palette
 * designed to stay distinguishable for users with red-green or blue-yellow
 * colour vision deficiencies — but readable to everyone, so it isn't pitched
 * as a CB-only mode — and [HIGHLIGHTER] is a magenta / lime / cyan neon
 * triad (Tron-vibe) for users who want a chart that's *obviously* different
 * from Rainbow at a glance. CVD-safe under all three common profiles by
 * routing the trio around the deutan / protan / tritan collision axes.
 */
enum class ColorPalette { RAINBOW, ACCESSIBLE, HIGHLIGHTER }

/**
 * A reorderable section on the home-screen pager pages. Every value is
 * user-orderable; the enum is the single source of truth for "which sections
 * exist", so adding a value here (and rendering it in `HomePageScaffold`) is
 * all a future section needs.
 *
 * TODO(home-sections): let the user hide/show sections, not just reorder them.
 *  Deferred to keep the first reorder-all PR small — would mean carrying a
 *  visibility flag alongside each section (e.g. a `HomeSectionPref(section,
 *  visible)`) through the repository, state, and Settings UI.
 */
enum class HomeSection {
    /** The at-a-glance conditions strip (feels-like, rain, and notable wind / UV). */
    CONDITIONS,

    /** The today + tonight outfit-preview row. */
    OUTFIT,

    /** The forecast insight (per-period insight card / 7-day week headline). */
    INSIGHT,

    /** The forecast-confidence chip (per-model agreement summary). */
    CONFIDENCE,

    /**
     * The chart deck: feels-like, air temperature, precipitation (probability
     * and amount), and the per-model diagnostic charts (wind, humidity, cloud,
     * solar, UV, sunshine). Reordered as a single block for now.
     *
     * TODO(home-sections): let the user reorder the individual charts within
     *  the deck. They must stay contiguous so they keep sharing one scrub
     *  controller / y-axis envelope — see `HomePageScaffold`. Deferred with the
     *  hide/show work above.
     */
    CHARTS,
    ;

    companion object {
        /**
         * Canonical out-of-the-box order: the at-a-glance conditions strip at
         * the top, then the outfit row, the insight, and finally the confidence
         * chip directly above the chart deck.
         */
        val DEFAULTS: List<HomeSection> = listOf(CONDITIONS, OUTFIT, INSIGHT, CONFIDENCE, CHARTS)

        /**
         * Normalize a stored / partial order into a complete, valid one:
         * de-duplicates, keeps the caller's relative order for sections it
         * names, then appends any sections it omitted in [DEFAULTS] order so a
         * value added to this enum later automatically shows up (at the end)
         * for users whose persisted order predates it. An empty / all-unknown
         * input falls back to [DEFAULTS].
         */
        fun normalize(order: List<HomeSection>): List<HomeSection> {
            val seen = LinkedHashSet(order)
            seen.addAll(DEFAULTS)
            return seen.toList()
        }
    }
}

/**
 * The text size a new install starts at: a notch above the system's own, as in
 * the sibling apps (maintainer, 2026-10-11). The forecast callout steps down a
 * text style to match, so it reads at the size it had before the setting.
 */
const val DEFAULT_APP_FONT_SCALE = 1.15f

/**
 * The forecasters a fetch uses: the Open-Meteo picks (or Auto's regional set
 * for [location]), plus Google when [UserPreferences.googleForecast] is on
 * and [googleReachable] (a key of the user's own, or signed in with the proxy
 * built in). An unreachable Google counts as off, so a pick that leans on it
 * (one model beside Google) reads as Auto until Google is back; the stored
 * pick itself is never changed (maintainer, 2026-10-18).
 */
fun UserPreferences.effectiveForecastModels(
    location: Location? = this.location,
    googleReachable: Boolean,
): Set<ForecastModel> =
    ForecastModel.effective(forecastModels, location, googleForecast && googleReachable)

/**
 * The per-forecaster chart-colour slots: the effective set reconciled against
 * the persisted slot map, so each forecaster's overlay colour is stable across
 * edits. Slots cover the set with Google reachable and without, since a pick
 * that leans on Google fetches as Auto while Google can't be reached (no key,
 * signed out): every line gets its own colour either way, with no key-store
 * read on the theme path.
 */
fun UserPreferences.chartColorSlots(): Map<String, Int> =
    ForecastModel.assignColorSlots(
        effectiveForecastModels(googleReachable = true) +
            effectiveForecastModels(googleReachable = false),
        forecasterColorSlots,
    )
