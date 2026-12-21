package app.clothescast.core.data.weather

/**
 * What the extra forecaster (Google) had for a fetch it was asked for. Not being
 * asked — switched off, or no key or sign-in — is null rather than [Failed], so
 * only a real failure is reported to the user.
 */
sealed interface ExtraModelForecast {
    data class Available(val series: ZonedHourlySeries) : ExtraModelForecast

    /** The request failed; the forecaster logged why. */
    data object Failed : ExtraModelForecast
}
