# ClothesCast design specs

## Product summary

ClothesCast is an Android weather-and-clothing assistant. Its job is to turn a
forecast into a short, actionable briefing: what it feels like outside, how that
compares with yesterday, what to wear, and whether rain, wind, or an
evening plan should change the user's behaviour. The app is deliberately
personal and practical rather than meteorological: it optimises for "what should
I put on before I leave?" instead of a full weather-office report.

### Purpose

- **Primary promise:** deliver a once- or twice-daily clothes-aware forecast at
  user-chosen times, without making the user open a weather app.
- **Secondary promise:** keep the Today screen and home-screen widgets fresh so
  the same advice is available on demand.
- **Differentiator:** advice is driven by the user's own clothing thresholds,
  defaults, units, region, speech preferences, calendar opt-ins, and preferred
  output channels.
- **Privacy posture:** deterministic local rendering is the default. Weather and
  geocoding require Open-Meteo; Gemini TTS, MQTT, Cast, calendar access,
  telemetry, and crash reporting are separately gated by settings, runtime
  permissions, or user-provided endpoints.

### Behaviour overview

1. **Input collection.** The worker resolves a forecast location from either the
   user's saved city or coarse device location, reads forecast data
   from Open-Meteo, optionally reads calendar events on device, and optionally
   consults multiple forecast models for confidence and per-model rain timing.
2. **Insight derivation.** Pure-domain logic slices the day into Today and
   Tonight windows, evaluates clothing rules against **feels-like**
   temperatures, compares against yesterday when useful, folds in rain
   signals, and renders a localised prose summary.
3. **Outfit selection.** The same triggered rule set drives both prose and the
   outfit icon. Top and bottom fallbacks keep the outfit card populated even
   when no rule fires. Optional gear (gloves, a rain jacket, an umbrella, a
   beanie) appears only when its rule fires. The beanie ships on by default
   and is snow-keyed the way the umbrella is rain-keyed: it fires on a chance
   of snow at the umbrella's 10% bar, on exactly the days the snow gate drops
   the rain gear. The figure is headless, so the icon draws the beanie hanging
   from its free left hand, mirroring the umbrella in the right.
4. **Delivery.** A run can post a phone notification, speak on the phone, cast to
   a selected smart display, publish retained MQTT topics, update widgets, and
   cache the current and next period. Delivery channels are additive; failures
   are logged and surfaced where possible without cancelling unrelated
   channels.
5. **Manual paths.** Today-screen refreshes silently populate the
   cache; explicit Play / Cast / test actions bypass some scheduled-delivery
   gates because the user just asked for output now.

### Main user surfaces

- **Today.** The home screen shows the current / next forecast periods, outfit
  card, feels-like and precipitation charts, confidence / per-model diagnostics,
  celebratory theming, setup promos, update notices, crash-report
  banners, and a manual refresh / play path.
- **Settings.** Structured cards cover Location, Schedule, Clothes, Format,
  Region, Display, Calendar, Voice, Smart Home, Privacy, Developer, and About.
  Settings are meant to be discoverable and reversible rather than hidden behind
  one monolithic preferences list. About also opens a **Licenses** page: every
  third-party component the APK bundles, listed by name alone, one row each,
  with that component's version, who wrote it, and a link out to the full text
  of each license behind a tap. The authors are part of the attribution rather
  than decoration: Apache-2.0 §4 asks that attribution travel with the code and
  almost everything bundled here ships under it, so naming only the license
  would state the terms without stating who they are for. The component's
  declared developers are preferred, the organization that published it stands
  in where no developer is named, and the line is omitted where the component's
  own metadata names neither. Its list names what the APK actually bundles
  rather than what the dependency graph mentions, and is kept current by the
  build rather than by hand.
- **Notifications.** Separate Today and Tonight notifications;
  tapping insight notifications returns to Today.
- **Widgets.** Glance widgets expose outfit, conditions, feels-like chart and
  chance-of-rain chart summaries on the launcher. The chart widgets render the
  Today screen's own cards, so a widget and the screen never disagree.
- **Smart-home outputs.** MQTT publishes text, image, audio, timestamp, and
  combined media topics when configured. Cast sends the rendered outfit card and,
  when Gemini PCM exists, spoken audio to a selected receiver.
  The outfit card is titled with the period's scheduled delivery time ("7am
  ClothesCast"), led by the optional Name set on the Smart Home page when there
  is one ("Alex's 7am ClothesCast"); a long name shrinks the title to fit, then
  truncates it. The name also names the Home Assistant device ("Alex's
  ClothesCast"), and while the topic field is empty the MQTT topic prefix
  follows it (`clothescast/alexs`); a topic the user types is theirs and the
  name never changes it. Every prefix a publish has used is remembered, and
  each publish clears the Home Assistant discovery configs of all but the
  current one, so HA drops every old device rather than showing two. The
  list is per broker: switching brokers starts it over, so clears never reach
  a broker the prefixes weren't published to.
  The outfit card ends with the forecast window it covers ("Mon 4 Oct 07:00 –
  Mon 4 Oct 19:00"), so a card left up on a display shows when it went stale.
  The day card is light and the tonight card dark, since the tonight card is
  shown in the evening and a white screen glares in a dimmed room.
  On a themed day the card names the celebration under its title, in the
  Today banner's words and colors — a birthday or calendar holiday by its
  calendar title.
  A calendar holiday we don't recognize (anything but a birthday or Google's
  religion-keyed holiday calendars, e.g. "Daylight Saving Time ends") is
  named on a plain banner: no emoji, no banner or outfit colors, since it may
  not be a celebration.
  With holidays from more than one country on (the holiday country picker
  plus synced regional holiday calendars), each country-specific holiday in
  the banner leads with its country's flag ("🇺🇸 Daylight Saving Time ends"),
  so a user can tell where it applies; global holidays and birthdays don't.
  On the Today screen a celebration's outfit colors apply only to that day's
  cards (today and tonight); tomorrow and later outfits keep the user's own
  colors.
- **TV / leanback.** The manifest opts into Android TV / leanback launchability
  while keeping touchscreen optional, so the same app can appear on supported TV
  homes without filtering out phones.

### Product behaviour principles

- **Feels-like first.** Clothing rules and user-facing temperature advice use
  apparent temperature, not raw 2 m air temperature.
- **One chance of rain drives every rain surface.** The prose, the umbrella and
  rain-jacket defaults and the conditions strip's droplet all read the same
  blended-consensus chance of rain, so they can't disagree. At **10%** or more
  the prose says "chance of rain", the umbrella default fires and the strip
  shows a droplet; at **50%** or more the prose drops the hedge and says
  "rain", and the rain-jacket default fires. There is no per-model,
  weather-code or trace-amount path to rain advice, and snow never calls for
  rain gear, even above those bars.
- **Rain is untimed unless asked.** A single forecast hour claims more
  precision than the hourly data backs, so the prose names the condition only
  ("Rain."). Format → Precipitation time adds when, from the hours at 50% or
  more: "Rain at 2pm.", "Rain from 2 to 6pm.", "Rain at 2 and 6pm.", "Rain on
  and off from 8am to 6pm." for three or more spells, "all day" / "all night"
  when it covers most of the period, and "overnight" for early-hours rain.
  Rain that never reaches 50% names its peak hour ("Chance of rain at 2pm.").
- **One sentence should be enough.** The core briefing should fit in a
  notification, sound natural over TTS, and stay useful when mirrored through
  MQTT or Cast.
- **Calendar data gates advice; it should not become gossip.** Calendar access is
  opt-in and primarily gates event-relevant advice. Any event-derived prose that
  leaves the device must be called out explicitly in privacy docs and PRs.
- **Scheduled delivery is not cache freshness.** The user may disable audible or
  visible delivery while still expecting the Today screen and widgets to refresh.
- **Suppress duplicate speakers.** When Cast or MQTT successfully carries audio,
  optional skip-phone-speech toggles avoid the phone reading the same forecast on
  top of the smart-home destination.
- **Failures are visible but isolated.** Weather fetch failures retry; destination
  failures are logged and exposed in Settings where appropriate; one broken
  destination should not block the rest of the run.

### Design and style

- **Tone:** friendly, concise, and practical. Copy should answer "what should I
  do?" before explaining why.
- **Visual style:** Material 3 Compose with dynamic/system theming, light/dark
  support, card-based settings, and short RTL-aware page transitions, as in
  travelmo and stopdash: a page slides an eighth of the width as it fades in,
  and closes the same way in reverse. A back swipe draws that close as the
  finger moves.
- **Charts:** weather charts favour readable overlays and an explicit app palette
  over purely theme-derived colours. Rainbow is the default, Accessible uses a
  colour-vision-deficiency-safe palette, and Highlighter is intentionally vivid.
- **Text size:** the app's own text can be sized from Display settings, as a
  multiplier on top of the system font scale (80%-160%), with minus and plus
  buttons at the slider's ends for exact 1% steps, or by a two-finger pinch
  anywhere in the app. The buttons and slider hold still on screen while they
  resize the page: it scrolls by however much the text above grows or shrinks,
  so tap after tap (or the rest of a drag) lands on the same control, until the
  user scrolls the page themselves (maintainer, 2026-10-25). It starts at 115%, as the sibling apps do, with the
  forecast callout one text style smaller so it reads as it did before. Only text
  scales; padding, icons and charts' plot areas keep their size. The range, the
  pinch and the scaled density are the shared mikelward/androidzoom library;
  widgets and notifications are drawn by the system and stay at its size.
- **Outfit art:** vector garments must work at both notification/list sizes and
  widget/detail sizes. Silhouette, waist alignment, season cues, and realistic
  default colours matter more than fine detail.
- **Localisation:** region controls rendered language and default units; voice
  locale controls spoken accent. AUTO settings should follow system / region
  choices and re-resolve when those choices change.
- **Voice:** device TTS is the default low-friction path. Gemini TTS is BYOK,
  styleable, and used only when selected and keyed; device TTS remains the
  fallback for phone playback. The vampire persona opens with a few seconds of
  pipe organ, and Father Christmas (Christmas Day) with sleigh
  bells, both synthesized in the app (no recording), on every route the
  briefing plays: phone, Cast and smart home. Holiday personas may open with a
  greeting but end on the forecast itself: a trailing laugh or catchphrase
  makes the forecast harder to remember. The vampire's closing laugh is the
  one exception.
- **Smart-home UX:** smart-home integrations are opt-in and should describe where
  payloads go. Settings status rows should show selected routes, broker errors,
  and last-delivery state rather than making users infer background behaviour.

### Architecture and code organisation

- `:core:domain` is pure Kotlin and owns weather / clothing / insight models,
  rule evaluation, delivery gate algebra, calendar classification, holiday
  resolution, and rendered-summary semantics. It must stay JVM-testable and free
  of Android concerns.
- `:core:data` is pure Kotlin and owns network clients / DTO mapping for
  Open-Meteo forecasts, geocoding, multi-model confidence, Gemini TTS,
  WAV encoding, and API-call logging seams.
- `:app` owns Android integration: Compose UI, DataStore preferences, encrypted
  key storage, permissions, receivers, WorkManager, AlarmManager, notifications,
  widgets, Cast, MQTT, calendar provider reads, platform TTS, diagnostics,
  telemetry, and app-update / distribution affordances.
- Scheduling is `AlarmManager` → `AlarmReceiver` → `WorkManager`, with
  boot/package/timezone/locale receivers re-arming alarms. Worker fetch jitter
  spreads Open-Meteo load, then delivery alignment restores a deterministic
  user-visible post / speak time.
- The cache stores forecast snapshots rather than only rendered strings so later
  settings changes can re-render from the same upstream data where possible.

### Data, privacy, and permissions

- **Always expected off-device:** Open-Meteo forecast / geocoding
  requests for the active location.
- **Opt-in or configured off-device:** Gemini TTS text over a user-provided key,
  MQTT payloads to a user-provided broker, Cast media served over the LAN,
  Firebase Analytics / Crashlytics telemetry when enabled, and user-shared bug
  reports.
- **On-device sensitive state:** Gemini and MQTT passwords are encrypted at rest;
  diagnostic logs and crash payloads can contain rendered insight prose and stay
  local unless the user shares a report or telemetry sends its trimmed payload.
- **Bug reports are built and shared only on an explicit tap**, via the system
  share sheet, with the text copied to the clipboard as a fallback; nothing is
  transmitted automatically. The payload is size-bounded per section — settings,
  the previous run's crash, the recent log — so no one section can crowd the
  others out, and the whole report is held to what survives being pasted on
  whole (the shared `androidlog` library sets that size; a report was kept only
  to about its first 20,000 characters when pasted). If collecting the full report fails,
  a minimal one still ships carrying the in-memory log, rather than the tap
  crashing the app. **Both delivery routes failing is told to the user**, since a
  tap that reaches neither the sheet nor the clipboard otherwise looks like it did
  nothing. A share is **not tied to the screen it was started from** — it runs to
  completion on the process-lifetime scope, so opening the sheet (or navigating
  away) can't cancel it mid-collect. The post-crash banner dismisses itself only
  once a report the user can still get at has been retained; a share that reached
  nobody leaves the banner up for a retry. Sharing deletes nothing: whether a
  report was really sent is unknowable, so earlier runs stay on the device under
  the log's own bound (the newest five) and a later report may repeat some of
  them.
- **Backup and transfer:** Android Auto Backup and device-to-device
  transfer carry the user's choices: the `settings` DataStore, the
  `secure_key_store` ciphertext and the in-app locale
  (`res/xml/data_extraction_rules.xml`, an include list). Caches, alarm and
  widget state, WorkManager, Firebase IDs and sign-in, logs and the Tink
  keyset stay behind. Without its Keystore-sealed keyset the new install
  can't decrypt the restored keys: the Gemini key reads as needing re-entry
  (keeping own-key speech off the shared proxy) and the MQTT and Google
  slots clear on first use. Cloud backup runs only with end-to-end
  encryption (a screen lock), because settings can hold a chosen location.
  A restore arms the delivery alarms within seconds through a one-shot
  alarm from the backup agent, so a new phone gets its forecast without the
  app being opened first.
- **Runtime permissions:** coarse / background location, notifications,
  calendar, and exact-alarm-related platform capabilities must have explicit UX
  and fallbacks.
- **Analytics limits:** aggregate settings and delivery outcomes may be counted;
  calendar data, precise location, insight prose, API keys, notification text,
  ad identifiers, and user content must stay out of Firebase payloads.

### Accounts and the developer-funded paths

Decided 2026-10-18 by the maintainer; not built yet (`TODO.md` → *Sign-in and
family access*).

- **The paths the developer pays for require Google sign-in:** the shared
  Gemini voice (the TTS proxy) and a new Google Weather proxy. The app itself
  needs no account. Device voice, Open-Meteo, and the user's own keys keep
  working signed out.
- **Why sign-in and not the anonymous uid:** the anonymous uid rotates on
  reinstall or clear-data, so a cap keyed on it resets for free, and an
  allowlist keyed on it silently drops people. A Google account is the durable
  identity both need. This gives up "no login" for those two paths. A durable
  device identifier was the other way to make the cap hold, but it needs a
  Data Safety answer too and is collected without the user choosing it;
  sign-in is at least the user's choice.
- **Plain sign-in, never linking to the anonymous account.** The uid is then
  the Google account's own uid on every device from the start, and there is
  no "credential already in use" path or rule about which device came first.
  Anonymous sign-in remains for signed-out users and for older app versions
  during the rollout.
- **The free cap is per account, shared across a person's devices.** For a
  signed-in caller the proxy keys the quota on a keyed hash of the Google
  account ID carried in the verified token, not on the Firebase uid: deleting
  the account and signing in again mints a new uid, and keying on the uid
  would hand back a fresh day's allowance. The signed-in quota doc holds only
  today's date and count, so after a deletion all that survives is a count
  for the rest of that UTC day, which a Firestore TTL policy then deletes,
  typically within a day (disclosed as retained for abuse prevention). Signing out returns to an anonymous uid, which gets
  no free voice once the rollout is over, so signing out doesn't reset the
  cap either.
- **Voice previews have their own daily bucket** (maintainer, 2026-10-20):
  10 previews a day on top of the 5 casts, so trying voices and styles in
  Settings doesn't spend the day's casts. The app labels a Settings preview
  with a header and the proxy trusts it: a modified app could get up to 15
  clips a day, a bounded cost not worth server-side checks. Previews vary by
  locale, format and forecast, so they aren't cached server-side either.
- **Per-account limits live in Firebase custom claims.** No TTS claim: the
  default free cap. A number: that cap. `unlimited`: no per-account count. An
  admin script sets them by email; the list of people lives only in
  Firebase, never in the repo.
- **The Weather proxy is for every signed-in user** (maintainer, 2026-10-18),
  not a flagged list.
- **Turning on the Google forecaster without a key of your own is the
  Google-forecast opt-in**: Forecasters lets it be added once signed in, and
  shows the same sign-in section as Voice settings.
- **Auto picks the best three forecasters for the region** (maintainer,
  2026-10-18): the local official model where Open-Meteo has one, ECMWF and
  ICON. AIFS is out of every Auto set, and GEM stays only over North America
  and the global fallback. Over most regions ECMWF alone reaches days 8-14.
  With Google on, Google replaces ICON (over the UK: Google, UKMO, ECMWF).
- **Google has its own switch, independent of Auto** (maintainer,
  2026-10-18): one setting, not a member of the forecaster picks, so it works
  with Auto on or off and flipping Auto leaves it alone. Auto never turns it
  on, since it needs a key or sign-in. In Auto, Google takes ICON's place; in a
  custom pick it counts toward the five-forecaster cap, so a pick at the cap
  must free a slot first. Selections from older builds that held Google
  carry over with the switch on, and keep their own forecasters (maintainer,
  2026-10-18). A one-model pick beside Google fetches as Auto while Google
  can't be reached (no key, signed out), and goes back to the pick once it
  can; the stored pick never changes. If Google is reachable but its request
  fails (proxy down, quota spent, an API error), that fetch has one model and
  "Google forecast unavailable" takes the confidence chip's place until Google
  answers again (maintainer, 2026-12-21); the forecast still shows
  (maintainer, 2026-10-18). The proxy is the
  `weather` function beside `tts` (same host), capped per account per day.
- **Choosing the Gemini voice without a key of your own is the free-voice
  opt-in** (maintainer, 2026-10-18): no separate switch. A user who chose it
  on an older build and isn't signed in hears the device voice and gets one
  notification ("Gemini voice paused") pointing at the sign-in in Voice
  settings; signing in re-arms that notice for a later sign-out.
- **Voice settings always shows the Google account row** on builds with
  Google sign-in (maintainer, 2026-10-18), whatever the voice or key: sign in
  when signed out, sign out and delete account when signed in. Deleting
  needs a sign-in, so it must never be hidden from a signed-out user.
- **The free voice and the Google forecast are separate opt-ins**
  (maintainer, 2026-10-18), and each requires Google sign-in; signing in
  turns neither on. Turning either on while signed out starts the sign-in.
  The Forecasters page carries the Google forecast switch, and a dismissible
  promo card on Today ("Try Google forecasts") shows
  to everyone until dismissed or followed to Forecasters settings
  (maintainer, 2026-10-19).
  A change applies at the next token refresh (within an hour) unless the app
  forces one.
- **Unlimited accounts have a project-level backstop:** a billing alert and
  per-API request quotas on the Google Cloud project, so a runaway loop or a
  leaked token stops at a known cost.
- **The Weather proxy forwards the coarse coordinate to Google Weather with
  the developer's Maps Platform key,** and must not log or store the
  coordinate. When it refuses or fails, the forecast falls back to Open-Meteo
  and says so. The Google forecaster with the user's own key keeps calling
  Google directly. Any server-side cache needs checking against the Maps
  Platform caching terms first.
- **Cost:** Weather Usage is a Maps Platform Essentials SKU, 10,000 free calls
  a month, then about $0.15 per 1,000 (unconfirmed whether hourly forecasts
  bill under it). A device fetches Google's 7-day hourly series about twice a
  day at up to 7 pages, roughly 420 calls a month, so about 23 devices fit in
  the free allowance and each one past that costs about $0.06 a month. Cloud
  Functions and Firestore stay in their free tiers at this scale.
- **Rollout:** the proxy tells Google tokens from anonymous ones by the
  token's sign-in provider. During the transition anonymous tokens keep
  today's free cap, the same way the anonymous-ID migration let old and new
  clients coexist; a later cutover release removes it, along with the legacy
  `X-Install-Id` fallback.
- **When sign-in or a claim can't be verified,** the user gets the default
  free tier (or the device voice) and is told why, never a silent downgrade.
- **Before the sign-in release ships:** `PRIVACY.md` (its "no login" claim, the
  Online TTS section, the third-party table and "What we do not collect"), the
  Play Data Safety form (optional, for account management: the email address,
  the name and profile photo URL that Firebase copies from the Google account,
  and the Firebase user ID; the approximate location now reaching a
  developer-run server, processed ephemerally; the quota count kept to the end
  of the day after a deletion), Play's account-deletion requirement (an in-app
  delete and a web page to request deletion), and Play's App access
  instructions for reviewers. `PRIVACY.md` keeps describing shipped behavior until then.

### Settings sync

Decided 2026-12-18 by the maintainer. Signed in with Google, preferences sync
across the user's devices through Firestore; design in
[docs/settings-sync.md](docs/settings-sync.md).

- **What syncs:** how ClothesCast talks and looks: units, formats, clothing
  rules and colours, voice, forecasters, alerts and holidays.
- **What stays per device:** the schedule and delivery, because each device is
  used differently; and the location, calendars, Smart Home, cast and keys,
  because they're private to or only make sense on that device.
- **On by default once signed in,** with a switch under the account on its own
  Settings → Account page (Speech and Forecasters still offer sign-in where it's
  needed). The newest change to each setting wins; a first sign-in merges,
  never overwrites.
- **Deleting the account deletes the synced settings first.**

### Roadmap

Near-term product work should focus on recommendation quality and reducing
setup friction rather than adding more delivery destinations:

1. **Tune clothing recommendations.** Revisit default thresholds and rule
   evaluation with more real forecasts, including how humidity, wind, and
   other apparent-temperature drivers should influence advice beyond the
   current feels-like temperature inputs.
2. **Expand garments and wet-weather handling.** Add wet-weather items and
   more everyday garments to the catalogue, with matching drawables,
   editable defaults, and copy that distinguishes rain warnings from clothing
   advice.
3. **Let users try Gemini without bringing their own key.** Explore a safe
   trial path for Gemini voice — for example a limited free trial, paid trial,
   or other owner-funded quota — with explicit cost caps, abuse controls,
   privacy review, and clear fallback to device TTS when trial access is
   unavailable.
   The shared-key proxy now provides this; access to it moves behind
   Google sign-in (*Accounts and the developer-funded paths* above).

### Inconsistencies and further investigation

These notes capture mismatches found while summarising the product; they are not
all fixed in this document because some require product or privacy decisions.

- **Calendar privacy wording:** `PRIVACY.md` says event titles may appear in the
  spoken sentence / rendered payload, while the current settings model comments
  say event titles and times never appear in rendered prose. This is a
  privacy-sensitive contradiction and should be resolved before broadening any
  calendar-derived output.
- **Foreground service wording:** the manifest comment says background TTS on
  Android 14+ requires a short foreground service, while the delivery-pipeline
  section below says foreground-service permissions are declared but unused on
  `main`. Verify whether any current path calls foreground service APIs.
- **TV surface scope:** the manifest opts into leanback / TV launchability, but
  the product docs do not describe a TV-optimised UI beyond Cast / smart display.
  Decide whether TV is supported, experimental, or merely installable.

## Clothing drawables

The `ic_outfit_*` (and matching `ic_notification_top_*`) drawables show up at
two very different sizes: small in lists and notifications, large in the
home-screen widget and outfit detail. Both ends need to look good.

### Glanceability at small sizes

- Each garment must be **clear, readily distinct, and glanceable** at icon
  sizes — a user scanning the Today screen or a notification should
  recognise "t-shirt vs. sweater vs. puffer" without squinting. Silhouette
  does the heavy lifting; fine detail is wasted at 24–48dp.
- Avoid relying on stroke thickness or interior detail to tell two
  garments apart at small sizes. If you have to zoom to see the
  difference, the small-size rendering is wrong.

### Quality at large sizes

- The same drawables must **look great scaled up** in the widget and any
  hero placements. No pixelation, no awkwardly-thin strokes, no detail
  that only made sense at icon size. Vector geometry should hold up to
  several hundred dp.

### Proportions and alignment

- **Waist widths must match** across tops and bottoms so an outfit
  (t-shirt + shorts, sweater + long pants, etc.) lines up cleanly when
  stacked. The bottom edge of a top and the top edge of a bottom should
  meet at the same width.
- **Aspect ratios may be slightly exaggerated** — to make garments look
  distinct from each other, or to make stacked outfits line up — but the
  result must still read as **recognisable and realistic**. Stylised, not
  cartoonish; a sweater that's a bit boxier than reality is fine, a
  sweater shaped like a square is not.

### Default colours

- Default colours should lean **distinctive while still being realistic**.
  Tops have more leeway — a t-shirt can default to red or pink so it
  reads instantly in a list — but garments with a strong real-world
  colour association should respect it. Jeans default to **blue-jeans
  blue**, not red or pink. The test is: would a stranger looking at this
  icon for half a second still recognise it as the right garment?

### Seasonal visual cues

Use consistent cues so the season a garment is meant for reads at a
glance:

- **Summer:** short sleeves, hollow (uncoloured) neckline. Light,
  unencumbered silhouette.
- **Spring / autumn:** longer sleeves, still hollow neckline. Reads as
  "more coverage than summer, not yet winter."
- **Winter:** longest sleeves, **darker neck fill** behind the collar to
  suggest an insulating layer / closed-up neck. Reads as warmest.

The neck treatment (hollow → hollow → dark-filled) and the sleeve length
(short → long → longest) are the primary signals; keep them consistent
across the set so the progression is legible when garments sit next to
each other.

## Delivery pipeline

The current twice-daily forecast pipeline supports phone notification,
phone speech, Cast smart-display output, MQTT publication, widget/cache
refresh, and manual refresh / play / cast paths. This section documents
what fires when, in what order, with what gates, on what threads, and
which permissions / system components it needs. It is a current-state
contract for `main`, not a future Cast design note.

### Destinations

Each scheduled run can fan out to four user-visible destinations. They
are independent — each has its own enablement and runtime gates, and
the worker delivers to whichever apply.

1. **Phone notification.** The Android system tray. The current insight
   notification (Today) and tonight insight notification (Tonight).
   Persistent until dismissed; tapping opens the Today screen.
2. **Phone speaker.** Spoken forecast via on-device Android TTS or
   Gemini TTS over BYOK. Uses `AudioFocus` to duck other media for the
   duration of playback.
3. **Smart display (Cast).** A Google Cast receiver on the LAN — Nest
   Hub, Chromecast-built-in TV, etc. — picked once in Settings. Plays
   the WAV-wrapped Gemini synth and shows the rendered outfit PNG as
   poster art via the Default Media Receiver.
4. **MQTT bridge.** A user-hosted broker (typically Home Assistant).
   Retained period topics are published under a configurable prefix for
   `text`, `image`, optional WAV-wrapped `audio`, and optional muxed
   outfit-card-plus-audio `video`. The latest successful period bundle is
   also mirrored under `now/text`, `now/image`, `now/audio`, `now/video`,
   and completed by `now/timestamp` as the dedupe / commit marker.

Destinations are deliberately additive: no destination's success or
failure cancels another. The only cross-destination interaction is the
**Skip phone speech if cast succeeded** toggle (see below), which is a
narrow, opt-in suppression of one destination by another.

### Settings and gates

Every per-run "should this fire?" decision derives from these settings.
All persisted in DataStore; all readable via the same `UserPreferences`
flow the worker subscribes to.

#### Schedule and delivery mode

- **Schedule (Today)** — time + days for the morning run. Default
  07:00, weekdays + weekends.
- **Tonight enabled** — whether the evening run happens at all.
  Fresh installs default this off; upgraded installs with existing
  preferences are migrated on unless the user explicitly turns it off.
- **Schedule (Tonight)** — time + days for the evening run. Default
  19:00.
- **Delivery mode (Today)** — one of `NOTIFICATION_ONLY`, `TTS_ONLY`,
  `NOTIFICATION_AND_TTS`, or `SILENT`. Default `NOTIFICATION_AND_TTS`.
  The Settings UI presents this as Notification and Spoken aloud toggles;
  turning both off stores `SILENT`, which still lets the cache, widgets,
  Cast, and MQTT update without a phone notification or phone audio.
- **Delivery mode (Tonight)** — same shape, gates the evening run.
- **Tonight: only when events** — when on, the worker skips the
  evening run's notification, phone TTS, **and cast** if the calendar
  has no events in the evening window. Default off. Cache and widget
  are still updated. An invitation you declined isn't an event.

#### Voice / TTS

- **TTS engine** — `Device` (on-device Android TTS) or `Gemini`
  (BYOK API call returning PCM). Default `Device`.
- **Voice locale / voice id / style** — passed to the chosen engine.
- **Gemini API key configured** — derived from the secure key store.
  When the engine is Gemini but no key is set, audio-carrying cast
  is unavailable — cast falls back to image-only. Settings
  surfaces a one-tap "Open voice settings" warning under the Cast
  picker.
- **Skip TTS at home** + **Home pin** — when on, the worker silences
  the **phone** speaker if the current coarse fix is within ~100 m
  of the home pin. Cast and MQTT-audio are *not* gated by this —
  they're the explicit "play it somewhere else" destinations.

#### MQTT bridge

- **Bridge enabled** + **host / port / TLS / username / topic
  prefix** — the broker config. The bridge is **publishable** when
  the toggle is on **and the host is non-empty** (a blank host
  effectively disables the bridge regardless of the toggle, per
  `MqttPublisher.preparePublish`). Downstream gates use this
  composite — referred to as `mqttPublishable` in the sequencing
  section — rather than the raw toggle.
- The period `text` and `image` topics fire on every worker run when
  the bridge is `mqttPublishable` (regardless of the worker's other
  destinations, including on empty-evening tonight runs — the
  retained payload still reflects the latest forecast for HA
  automations that don't care about the calendar). The period
  `audio` topic fires when the bridge is `mqttPublishable` **and
  Gemini is available** — the bridge is its own PCM consumer (see
  `needsSynth`), so a Gemini-configured, bridge-publishable,
  no-cast, notification-only run still synthesises and retains
  `${topic}/<period>/audio` for HA's speak-on-trigger automations.
  The period `video` topic fires when the worker can mux the outfit
  PNG and WAV into a single MP4; the still frame is held past the speech
  until the clip lasts at least `MqttPublisher.VIDEO_MIN_DURATION_US`
  (2 min) so a consumer can cast it once and let it end on its own (the
  audio track isn't padded). The latest bundle is mirrored to
  `${topic}/now/{text,image,audio,video}`; missing image / audio /
  video modalities clear their retained `now` slots, and
  `${topic}/now/timestamp` is published last as the commit marker.
  Audio and video do **not** fire on a device-TTS run (no PCM buffer
  exists) or when Gemini synth fails this run.

#### Cast (smart display)

The new Cast section lives in **Settings → Smart Displays and Home
Automation → Cast**, above the MQTT card.

- **Picked display** — `castRouteId` + cached `castRouteName`. Null
  means cast is disabled. The Settings row reads the cached name
  even when the device is asleep so the picker stays readable.
- **Daily ClothesCast** — per-period toggle. Default on.
- **Nightly ClothesCast** — per-period toggle. Default on.
- **Cast does not require Gemini.** When the Gemini engine is
  available (engine = Gemini AND API key set), the cast carries
  the synthesised WAV and the smart display speaks the forecast.
  When Gemini isn't available (engine = Device, or no API key, or
  Gemini synth fails), the cast falls back to **image-only** —
  the receiver still shows the outfit PNG, just silently. The
  phone speaker handles audio in that case (via Device TTS if
  configured). Implementation note: Default Media Receiver
  requires *some* media to load, so the image-only path attaches
  a short silent WAV stub purely as a loading carrier — nothing
  audible plays on the receiver.
- **Skip phone speech if cast succeeded** — when on (default), the
  phone speaker is silenced when a cast **actually plays audio**.
  Phone *notification* still fires per `Delivery mode`; only TTS
  playback is suppressed. Three conditions for the suppression to
  apply: cast load succeeded, cast carried real audio (Gemini
  synth available), and the user hasn't opted out via this
  toggle. Image-only casts don't suppress phone speech — the
  smart display isn't doing the audio. Gated by `Delivery mode`
  first: a `NOTIFICATION_ONLY` user opted out of phone TTS
  entirely, so this toggle has no effect for them (no speech to
  suppress).
- **Power on smart display** — when on (default), the cast will wake
  the display if it's asleep. When off, the worker skips the cast
  if the SDK doesn't already see the route as `CONNECTED`. Status
  row reflects "Skipped — smart display is asleep."
- **Interrupt if already playing** — when on (default), the cast
  takes over from another app's session on the saved route. When
  off, the worker skips the cast if the route is `CONNECTED` but
  not by our app. Status row reflects "Skipped — smart display is
  in use."
- **Cast now** — a manual button on the Settings card. Synth, render,
  resolve route, select, load. Status row reports outcome. Bypasses
  the wake / interrupt gates — the user explicitly asked.

### Sequencing

A single worker (`FetchAndNotifyWorker`) handles both periods. The flow
splits at `awaitDeliveryAlignment` — the moment we want every device
in a multi-device household to see / hear the new forecast at the same
wall-clock instant. Everything slow or variable happens **before** the
barrier so the post-barrier steps are user-visible at a predictable
moment.

**Setup** — serial, fast, just enough state to decide what to run:

1. **Resolve location.** Coarse fix or fallback pin.
2. **Fetch + generate insight.** Open-Meteo + per-model confidence,
   feeds the clothes rules and prose generator. After this returns,
   we have the insight prose, the calendar window's `hasEvents`
   flag, and `UserPreferences` — enough to decide every downstream
   gate.
3. **Compute the gates.** Two stages: a *preference-level* gate that
   decides whether synth needs to happen (because some destination
   would consume it), and a *runtime* gate that decides whether the
   phone actually speaks. Keeping them separate matters for
   skip-at-home: that toggle suppresses the phone speaker, not the
   MQTT audio publish, so synth still needs to fire to feed the
   retained topic.
   - `phoneTtsConfigured` — `Delivery mode allows TTS`. The user's
     standing preference; does **not** include the skip-at-home
     check.
   - `phoneRequested` — `phoneTtsConfigured` AND `Skip TTS at home`
     doesn't apply right now. This is the runtime "play on the
     phone speaker?" gate, evaluated post-alignment.
   - `willCast` — display picked AND period toggle on. **Does not
     require Gemini**: when Gemini is unavailable the cast falls
     back to image-only with a silent WAV stub. The presence of
     audio is a separate determination (see `castWillHaveAudio`).
   - `geminiAvailable` — TTS engine = Gemini AND API key configured
     AND synth hasn't already failed this run.
   - `castWillHaveAudio` — `willCast && geminiAvailable`. A
     **pre-synth prediction**: "based on settings, this run should
     try to carry audio on the cast." Drives `needsSynth`. Doesn't
     guarantee a buffer will exist by step 8 — a synth failure
     between step 3 and step 8 can leave us with
     `castWillHaveAudio = true` but no PCM. The runtime
     "does the cast actually have audio right now?" view used by
     steps 8–9 is `castHasAudio = willCast && synth produced a
     buffer`, defined post-synth.
   - `mqttPublishable` — bridge toggle on **and host non-empty**.
     A blank host effectively disables the bridge even when the
     toggle is on (per `MqttPublisher.preparePublish`), so the
     gate uses publishability, not the raw toggle.
   - `emptyEveningSkip` (tonight only) — `tonightNotifyOnlyOnEvents`
     AND `!insight.hasEvents`. When true, the user-facing
     destinations (notification, phone TTS, cast) are suppressed.
     **MQTT publishes are not suppressed**: the bridge fires
     prose, image, and audio on every run when `mqttPublishable`
     (and Gemini is available, for audio) so HA still sees the
     latest forecast. Cache + widget were already updated
     upstream of `deliver()`.
   - `needsSynth` — `geminiAvailable && (mqttPublishable ||
     ((phoneRequested || willCast) && !emptyEveningSkip))`. Synth
     happens only when **a real consumer for the PCM exists**.
     Each disjunct names one consumer:
     - `mqttPublishable` — the retained `${topic}/audio` is a
       destination in its own right and survives skip-at-home
       *and* `emptyEveningSkip` (HA automations want fresh
       audio regardless). Requires a *publishable* bridge, not
       just the toggle, so a bridge-enabled-but-blank-host
       config doesn't burn a BYOK request for an unreachable
       broker.
     - `phoneRequested && !emptyEveningSkip` — phone speaker on
       the Gemini engine, skip-at-home not active, evening
       isn't being skipped. Uses the runtime gate (not
       `phoneTtsConfigured`) because skip-at-home means the
       phone won't play and so by itself doesn't justify synth.
     - `willCast && !emptyEveningSkip` — audio-carrying cast
       (`willCast && geminiAvailable`, i.e. `castWillHaveAudio`)
       consumes the PCM. Under the outer `geminiAvailable`
       guard, bare `willCast` is sufficient here. Image-only
       cast (`willCast && !geminiAvailable`) doesn't drive
       synth — step 10 loads the silent WAV stub.

     Gemini is the only producer of routable PCM, so
     `geminiAvailable` is a hard prerequisite: when the engine
     is Device the on-device TTS does its own synth at playback
     time and exposes no buffer, so there's nothing to route to
     MQTT or cast — `needsSynth` stays false and the default
     Device-TTS / no-cast run never makes a BYOK Gemini request.

**Pre-alignment fan-out** — two concurrent tracks. They start the
moment step 3 returns and run in parallel; the worker awaits both
before the alignment barrier. No off-device publishes happen
pre-alignment — all MQTT and cast traffic is held until the
alignment moment so the household sees every destination update
together.

4. **Synth track** — launched as a coroutine on `Dispatchers.IO`,
   `async`-style, only when `needsSynth`. Gemini TTS is the worker's
   slowest variable step (multi-second network round-trip), so
   kicking it off here, before the render, means it overlaps with
   the render and the rest of the pre-alignment wait happens "for
   free" in the synth's shadow.
   1. Call Gemini TTS → `PcmAudio`.
   2. WAV-wrap → `ByteArray`. The same buffer feeds MQTT audio,
      cast, and phone playback at the post-alignment fan-out.
   3. Suppressed entirely on the device-TTS path: the on-device
      engine doesn't expose a buffer, so synth + play happens at
      the phone-speaker step below.
5. **Render track** — concurrent with the synth track. Render the
   outfit PNG once; hold it in memory for the post-alignment fan-out.

**Alignment barrier:**

6. **`awaitDeliveryAlignment`** — pause until ~60 s past the
   alarm-fire timestamp the receiver stamped. By the time we cross
   this line, both pre-alignment tracks have completed — the WAV
   (Gemini path) is in memory and the PNG is rendered. Steps 7–12
   are the predictable user-visible moment, with no slow work
   left to do. The alignment barrier runs **regardless of
   `emptyEveningSkip`**: MQTT publishes still go through at the
   aligned moment, even on empty-evening runs where the
   user-facing destinations are suppressed.

**Post-alignment fan-out** — phone notification, Cast, phone speech,
and one coordinated MQTT bundle, fired in parallel where there's no
ordering constraint:

7. **Phone notification** (gated on delivery mode AND
   `!emptyEveningSkip`). Fires immediately at alignment. The first
   thing the user sees on event-bearing evenings; suppressed on
   empty-evening tonight runs.
8. **Cast load** (gated by `willCast` AND `!emptyEveningSkip` AND
   runtime wake / interrupt gates). Resolves the route, selects,
   awaits the session, calls `client.load(...)` with the PNG plus
   either the pre-rendered WAV (when the synth track produced a
   buffer at track 4) or a silent WAV stub (image-only fallback —
   when synth never ran, or ran but failed, or `geminiAvailable`
   was false to begin with). **The choice is keyed off the actual
   buffer state at the alignment moment, not the pre-synth
   `castWillHaveAudio` prediction**: a Gemini-engine /
   key-configured run where the synth coroutine then fails was
   `castWillHaveAudio = true` at step 3 but has no buffer here,
   so the cast falls back to image-only with the silent stub.
   Define `castHasAudio = willCast && synth produced a buffer`
   for the post-synth runtime view used by this step and step 9.
   Awaits the receiver's load result so a `Success` outcome
   means "media accepted," not "request issued." Persists the
   outcome to `castLastError`. SDK latency for select-and-load
   is the main variable in this step — typically 1–3 seconds on
   a route that's already discovered, longer for a cold wake.
   Kicks off in parallel with the notification.
9. **Phone speaker** (gated on `!emptyEveningSkip`). Has to
   *serialise behind* the cast outcome when `castHasAudio` (i.e.
   `willCast` AND the synth buffer actually exists) so the
   `castSkipPhoneSpeech` toggle can actually suppress us.
   Otherwise phone TTS could begin before the cast result is
   known and we'd produce duplicate audio. Image-only casts
   (`willCast && !castHasAudio` — synth never ran or failed)
   don't serialise — the cast isn't playing audio, so there's
   nothing to suppress, and phone speech fires immediately at
   alignment.
   - If `!willCast` (or `willCast && !castHasAudio`): phone
     speaker fires immediately at alignment, gated on
     `phoneRequested`.
   - If `castHasAudio`: await the step-8 cast outcome first.
     Then:
     - If cast succeeded AND `castSkipPhoneSpeech`: skip the
       phone speaker — the smart display is handling the audio.
     - Else: fire the phone speaker, gated on `phoneRequested`.
   Per-engine playback:
   - *(Gemini engine, synth succeeded.)* `speaker.play(pcm)` with
     the buffer from track 4 — no synth latency at this point,
     just playback.
   - *(Gemini engine, synth failed or no key.)* No PCM was
     produced (or `needsSynth` was false because no destination
     wanted it). Fall back to the on-device engine for phone
     playback: `androidTtsSpeaker.speak(text, locale)`. The
     phone still speaks; only the smart display falls back to
     image-only.
   - *(Device engine.)* `androidTtsSpeaker.speak(text, locale)` —
     this is where the on-device engine does its own synth + play.
   Wraps the call in `withSpeechAudioFocus`; only this step takes
   audio focus on the phone.
10. **MQTT bundle** (gated on `mqttPublishable`). Publish the retained
    period `text`, optional `image`, optional `audio`, and optional
    `video` topics; then mirror the same coherent bundle to `now/image`,
    `now/audio`, `now/video`, `now/text`, and finally `now/timestamp` as
    the commit marker. Fires immediately at alignment, in parallel with
    notification and Cast. Not gated by `emptyEveningSkip` — HA sees the
    latest forecast on every run. Audio is skipped when synth wasn't run
    (device-TTS path, or no consumer wanted it) or when synth failed;
    video is skipped when either image or audio is missing or MP4 muxing
    fails.
11. **End of run.**

The phone notification (step 7), cast load (step 8), and MQTT bundle
(step 10) all kick off at alignment, in parallel. The phone speaker
(step 9) is the only post-alignment
step with an ordering dependency: when a cast is attempted, the
phone speaker waits for the cast result so `castSkipPhoneSpeech`
can do its job. In the typical discovered-route case the wait is
1–3 seconds; on a cold wake it can be longer. When no cast is
attempted, the phone speaker fires immediately. Gemini synth has
been pulled into a pre-alignment coroutine that runs concurrently
with the render, so the synth's variability doesn't push out the
alignment moment as long as it completes inside the ≤60 s window
the receiver stamps — and at the user, the phone audio latency is
just "SDK round-trip on the cast outcome + playback start," not
"synth + SDK setup + playback start." Holding MQTT publishes until
alignment means HA's "speak the prose when the wardrobe opens"
automation fires *with* the phone notification, not 30 seconds
ahead of it.

### During a call

A scheduled forecast never interrupts a call (maintainer, 2026-12-30: delay it,
don't drop it). While the user is on a phone or internet call, or one is
ringing, the notification, phone speech and Cast are held back. When the call
ends they're delivered, usually within a minute.

- Cache, widgets and MQTT still update during the call; they don't interrupt.
- Calls are recognized from the device's audio mode, which needs no permission.
- A call that starts while the phone is speaking stops it, and the forecast is
  spoken again from the start afterward.
- A held forecast is dropped if its window ends first, if a newer scheduled
  forecast or a tapped Play replaces it, if its slot is turned off, or if the
  phone restarts.
- Tapped Play and voice previews are the user asking for it now, so Play still
  posts its notification and casts. Their speech waits up to five minutes for
  the call to end, then gives up; nothing is ever spoken over a call.

The wait is a one-minute exact alarm, not a worker that sleeps: see
[docs/schedule-lifecycle.md](docs/schedule-lifecycle.md).

### Behaviour matrix

Common configurations and what fires per run. `N` = phone notification,
`P` = phone speaker, `C` = cast, `M-audio` = MQTT
`${topic}/<period>/audio`. `M-text` and `M-image` always fire when the
bridge is publishable; optional `M-video` follows the same synth/image
availability as `M-audio`, and the latest successful bundle is mirrored to
`/now`. Those MQTT outputs are omitted from the matrix.

For brevity the rows below assume Gemini is available unless marked
otherwise, and that synth succeeds when `needsSynth` fires. "Cast ok"
means load succeeded; "Cast fails" means the receiver rejected the
load, the route wasn't reachable, or a wake / interrupt gate skipped
the cast. "C (audio)" is an audio-carrying cast; "C (silent)" is an
image-only cast.

Runtime synth failure degrades the same row's outcome along one
edge: every `Gemini ok = yes` row with `C (audio)` becomes `C
(silent)`, and the same row's `P` outcome is whatever the matrix
already shows for the `Gemini ok = no` equivalent — phone falls
back to Device TTS where the delivery mode wants TTS, since `P`
makes no distinction between Gemini playback and Device fallback.

| Delivery mode             | Cast picked | Gemini ok | Cast ok at runtime | castSkipPhoneSpeech | Fires             |
| ------------------------- | ----------- | --------- | ------------------ | ------------------- | ----------------- |
| `NOTIFICATION_AND_TTS`    | no          | yes       | n/a                | n/a                 | N + P             |
| `NOTIFICATION_AND_TTS`    | yes         | yes       | ok                 | on                  | N + C (audio)     |
| `NOTIFICATION_AND_TTS`    | yes         | yes       | ok                 | off                 | N + P + C (audio) |
| `NOTIFICATION_AND_TTS`    | yes         | yes       | fails              | any                 | N + P             |
| `NOTIFICATION_AND_TTS`    | yes         | no        | ok                 | any                 | N + P + C (silent)|
| `NOTIFICATION_AND_TTS`    | yes         | no        | fails              | any                 | N + P             |
| `NOTIFICATION_ONLY`       | no          | yes       | n/a                | n/a                 | N                 |
| `NOTIFICATION_ONLY`       | yes         | yes       | ok                 | any                 | N + C (audio)     |
| `NOTIFICATION_ONLY`       | yes         | yes       | fails              | any                 | N (silent)        |
| `NOTIFICATION_ONLY`       | yes         | no        | ok                 | any                 | N + C (silent)    |
| `TTS_ONLY`                | no          | yes       | n/a                | n/a                 | P                 |
| `TTS_ONLY`                | yes         | yes       | ok                 | on                  | C (audio)         |
| `TTS_ONLY`                | yes         | yes       | ok                 | off                 | P + C (audio)     |
| `TTS_ONLY`                | yes         | yes       | fails              | any                 | P                 |
| `TTS_ONLY`                | yes         | no        | ok                 | any                 | P + C (silent)    |
| `SILENT`                  | no          | yes       | n/a                | n/a                 | none              |
| `SILENT`                  | yes         | yes       | ok                 | any                 | C (audio)         |
| `SILENT`                  | yes         | no        | ok                 | any                 | C (silent)        |
| At home + skip-at-home on | yes         | yes       | ok                 | any                 | N (or none) + C (audio) |
| At home + skip-at-home on | yes         | no        | ok                 | any                 | N (or none) + C (silent) |
| At home + skip-at-home on | yes         | yes       | fails              | any                 | N (or none) — no P |

`M-audio` fires whenever **synth happened AND the bridge is
publishable**. Synth is decided pre-alignment by `needsSynth`
(`geminiAvailable && (mqttPublishable || ((phoneRequested ||
willCast) && !emptyEveningSkip))`) at step 3 and run in step 4; the
publish itself happens inside the step-10 MQTT bundle, in parallel with
notification and cast load at the alignment moment.
A later cast failure (display asleep / busy / load rejected) doesn't
retract the MQTT audio payload, and neither does a
`castSkipPhoneSpeech` suppression of P after a successful cast.
Image-only cast paths (`willCast && !castWillHaveAudio`) don't drive
synth on their own, so they don't force an M-audio publish either.

That means M-audio fires in every matrix row above where C (audio)
is attempted, every row where P fires, and every row where P would
have fired but was suppressed by `castSkipPhoneSpeech` after a
successful audio-carrying cast — provided the bridge is publishable.
Skip-at-home with `mqttPublishable` still produces M-audio (the
bridge is its own consumer); skip-at-home with no cast and no
publishable bridge produces no M-audio (nothing wants synth).
Empty-evening tonight runs publish M-audio too when the bridge is
publishable. M-video follows M-audio when the outfit PNG is available and
MP4 muxing succeeds. The configurations that produce no M-audio are
therefore: any run where the bridge isn't publishable AND no
audio-consuming destination fires (no consumer), every C (silent) /
image-only cast row (Gemini unavailable, no PCM exists), and any
device-TTS path (no PCM buffer to publish).

### Notifications

Two notification channels for forecasts:

- **`CHANNEL_DAILY_INSIGHT`** — morning forecast. Default importance,
  the user's chosen sound, heads-up allowed. ID `1001`. Persists
  until the user dismisses or taps; tapping opens Today.
- **`CHANNEL_TONIGHT_INSIGHT_DEFAULT`** — evening forecast on
  event-bearing evenings. Default importance.
- **`CHANNEL_TONIGHT_INSIGHT_SILENT`** — evening forecast on empty
  evenings when `tonightNotifyOnlyOnEvents` is off. Low importance,
  silent. The tonight notifier picks between these two by
  `Insight.hasEvents`.

The Cast destination does **not** add new notifications. We considered
promoting the insight notification to a `setForeground(ForegroundInfo)`
slot during cast playback for the SDK-officially-supported main-thread
guarantees that `MediaRouter.selectRoute` likes — but `WorkManager`
calls `stopForeground(STOP_FOREGROUND_REMOVE)` on worker completion,
which would yank the persistent insight notification out of the tray
on cast-enabled runs. The trade-off is documented; the chosen path is
"no FGS, cast runs as plain background work, accept some OEM
flakiness." If real-world reports show enough flakiness on aggressive
OEMs we may revisit with a separate placeholder FGS notification.

### Services and threading

- **`FetchAndNotifyWorker`** — `CoroutineWorker`, runs on
  `Dispatchers.Default`. The whole flow above lives here.
- **`ScheduledDeliveryService`** — app-owned foreground service that owns
  the "Preparing / Delivering your ClothesCast" notification across an
  alarm-triggered run. Started by `AlarmReceiver` via
  `startForegroundService` inside the exact-alarm FGS-from-background
  exemption window. For runs that speak the briefing it claims a
  `mediaPlayback` FGS from the start (not just for the deliver window) so the
  spoken forecast can take audio focus on Android 15+ (which refuses it to
  background apps) without racing the worker reaching TTS before a later
  upgrade; non-speech runs stay `dataSync` for the whole run. See
  `docs/schedule-lifecycle.md`.
- **WorkManager's `SystemForegroundService`** — library-managed fallback
  FGS owner. `FetchAndNotifyWorker.promoteToPlaybackServiceIfNeeded`
  promotes the worker itself (via `setForeground`) only for an
  alarm-triggered speech run where `ScheduledDeliveryService` isn't already
  holding the foreground notification — its 5-minute safety timeout, a
  process restart, or a Service start the receiver couldn't reach. Non-alarm
  Play runs return early (no `KEY_ALARM_FIRED_AT_MS`) and never use it. The
  manifest declares its `foregroundServiceType` so API 34+ accepts the
  promotion.
- **`AlarmReceiver`** — broadcast receiver fired by `AlarmManager` at
  the scheduled time. Enqueues the worker.
- **`ScheduleRefreshReceiver`** — re-arms alarms on
  `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` / `TIMEZONE_CHANGED` /
  `LOCALE_CHANGED`.
- **`OutfitWidgetReceiver`** — exported app-widget provider.
- **Cast SDK threading.** `MediaRouter.addCallback` /
  `selectRoute`, `SessionManager.addSessionManagerListener`, and
  `RemoteMediaClient.load` are documented main-thread-only. The
  cast controller wraps every interaction with those APIs in
  `withContext(Dispatchers.Main.immediate)` so worker-side calls
  (background dispatcher) are hopped to Main; settings-side calls
  (already on Main) pay no overhead.

### Permissions

Declared in the manifest, with the destination each one enables:

| Permission                              | Required for                                              | Runtime grant? |
| --------------------------------------- | --------------------------------------------------------- | -------------- |
| `INTERNET`                              | Open-Meteo, Gemini TTS, MQTT broker, LAN media server     | No (install)   |
| `ACCESS_NETWORK_STATE`                  | LAN IP resolution for Cast, network class detection       | No (install)   |
| `ACCESS_WIFI_STATE`                     | Cast SDK gates discovery on Wi-Fi availability            | No (install)   |
| `CHANGE_WIFI_MULTICAST_STATE`           | Cast mDNS discovery uses multicast                        | No (install)   |
| `ACCESS_COARSE_LOCATION`                | Foreground weather fetch                                  | Yes            |
| `ACCESS_BACKGROUND_LOCATION`            | Scheduled worker reads location when backgrounded         | Yes            |
| `POST_NOTIFICATIONS`                    | Insight + tonight notifications (Android 13+)             | Yes (API 33+)  |
| `READ_CALENDAR`                         | Enriching the insight with today's events                 | Yes (opt-in)   |
| `RECEIVE_BOOT_COMPLETED`                | Re-arming the daily alarm after reboot                    | No             |
| `USE_EXACT_ALARM`                       | Scheduled-time alarm (API 33+, no-prompt)                 | No             |
| `SCHEDULE_EXACT_ALARM` (maxSdk=32)      | Same, API 31–32 path                                      | No             |
| `FOREGROUND_SERVICE`                    | Base permission for `ScheduledDeliveryService` (any FGS)   | No             |
| `FOREGROUND_SERVICE_DATA_SYNC`          | Whole non-speech scheduled run (notification / cast / MQTT)| No             |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK`     | Whole speech scheduled run; speech claims audio focus 15+  | No             |
| `com.google.android.gms.permission.AD_ID` | **Removed** via `tools:node="remove"` (Firebase pulls it in transitively; we don't use ad IDs) | n/a |

No new permissions are required to add Cast: `ACCESS_WIFI_STATE` and
`CHANGE_WIFI_MULTICAST_STATE` are normal-level (no runtime prompt) and
cover Cast SDK's mDNS discovery.

### Failure modes and fallbacks

- **Open-Meteo unreachable** → worker returns `Result.retry`; backoff
  handles the next attempt. The user-visible notification is suppressed
  on the first failure.
- **Gemini synth fails** (network, missing key, rate limit) → the
  worker falls back to the on-device TTS engine for phone playback.
  Cast still fires when configured, but as **image-only** with the
  silent-WAV carrier (the Cast contract from the settings section);
  the smart display shows the outfit PNG, the phone speaker handles
  the audio via Device TTS. MQTT audio publish is skipped (no PCM
  to route).
- **Cast load fails** (route not found, session timeout, receiver
  rejects the media) → persisted as a `CastFailure` outcome on the
  Settings status row. Phone TTS plays as a fallback per
  `Delivery mode` (which means it stays silent for `NOTIFICATION_ONLY`
  users — they opted out of phone audio).
- **MQTT publish fails** → swallowed and logged. `mqttLastError` is
  surfaced on the Settings status row.
- **Worker cancelled mid-run** (`REPLACE` from a manual refresh, OS
  stop) → cancellation propagates through every catch / `runCatching`
  rescue; no further side effects fire after the cancellation point.
  The LAN media server is stopped eagerly if the cast was mid-flight.
- **App killed mid-cast** → process death takes the LAN media server
  with it. The receiver's load fails; the user sees nothing.
- **Smart display loses LAN connectivity mid-playback** → the
  receiver's media URL fetch times out. Out of our control.

### What's intentionally NOT in this spec

- **A "Cast now" button anywhere outside Settings.** Cast triggers
  exclusively from the worker (scheduled) or the Settings test
  button (manual). No toolbar / Today-screen Cast affordance.
- **A custom Web Receiver.** We use Google's Default Media Receiver
  (free, no developer-console registration). The trade-off is that
  the outfit poster renders at album-art size (~¼ of a Nest Hub
  screen) rather than full-screen. Two future paths to revisit if
  this is a problem: experimenting with `MediaMetadata.MEDIA_TYPE_PHOTO`,
  or packing the PNG + WAV into a still-frame MP4 and loading as
  `video/mp4`.
- **An "ambient info card" presence on Nest Hub.** Cast SDK doesn't
  expose this; it's controlled by Google Assistant / Home Graph
  integrations, which are a separate surface area entirely.
- **A per-cast "mirror to phone" toggle.** The existing
  `Delivery mode` already controls phone TTS independent of cast.
- **A "podcast / audiobook" media type.** Cast SDK's audio
  playback gets the music-player UI by default; the metadata type
  doesn't reliably change that on most receivers.

