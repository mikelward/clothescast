# Privacy Policy

_Last updated: 2026-12-18_

ClothesCast is a daily weather-insight app for Android. This policy
describes what data the app handles, where it goes, and what control you
have over it.

## TL;DR

- ClothesCast needs no account. Two optional features need **Sign in
  with Google**: the free online voice, and the Google forecaster without
  a key of your own. Signing in gives ClothesCast your Google email
  address, name and profile photo URL so each feature's free daily limit
  counts per account. You can sign out or delete that account in
  Settings → Speech or Forecasters at any time; without signing in, the
  app uses the on-device voice (or your own Gemini key) and leaves Google
  out of the forecast (unless you add your own Google key). While signed
  in, your preferences (never your location, schedule, calendars or keys)
  sync across your devices; a switch under your account turns that off.
  The app can send anonymous crash reports and aggregate usage analytics
  to a third-party reporting service so the developer can fix bugs and
  decide which features to keep — but **only if you turn that on**.
  Nothing is sent until you do, with one exception if you are updating
  from a version where it was on: the reporting libraries start before
  any of the app's own code, so a report they were already holding — or
  an event they record themselves in that moment — can go before the app
  turns them off. The app does that on its first
  launch after the update, and they start off from then on — unless
  that launch ends before the app gets that far, in which case the next
  one tries again. A fresh install is never in this position.
  If the app crashes while it is off, the
  reporting library still writes that crash to your phone; it is never
  sent, and it is discarded when you first turn the switch on. See
  "Analytics and crash reporting" below for what those payloads include
  once it is on and (more importantly) the hard limits on what they
  don't.
- Your **approximate location** is sent to
  [Open-Meteo](https://open-meteo.com) to fetch the weather forecast,
  and (on Play Services devices) to Google's geocoding service via
  Android's `Geocoder` API to look up the city name shown next to
  the date. If you search for a place name (from the Settings
  location picker), the text you type is also sent to Open-Meteo
  so it can suggest matching places.
  That is the only user-content data the app sends off your device
  by default.
- If you turn on **weather alerts** (Settings → Alerts, off by default),
  the app downloads ClothesCast's own alert files from a public Google
  Cloud Storage bucket: an index of where alerts are in force and, when
  any are near you, the file for the 1° square (roughly 100 km across)
  around your location. No coordinate is sent; your phone checks whether
  an alert covers you. It checks about every 3 hours (hourly while the
  forecast looks severe or an alert is in force) and when you open the
  app after an hour or more. Opening **Current countries and regions** on
  the Alerts page downloads the same index, with alerts on or off, to list
  where alerts come from; nothing about your location goes with it.
- If you opt in to **online text-to-speech**, the short spoken sentence
  (e.g. _"50% chance of rain at 3pm — take an umbrella"_) is sent to the
  TTS provider you chose (Google Gemini) so it can return the audio.
- If you opt in to **calendar extras**, the app reads today's events on
  your device. The event title may appear inside the spoken sentence
  (e.g. _"Bring a jacket for your concert tonight"_), and is therefore
  also sent to the TTS provider in that one case — only when both calendar
  extras and online TTS are enabled. If you also enable the MQTT bridge
  below, one calendar-derived boolean — whether the window has a located
  event, with no titles, times, or locations — is published to your own
  broker.
- If you turn on **calendar theming** (Holiday settings), a detected
  birthday or public holiday is named — contact name included — in the
  banner on your screen and on the outfit-card image that goes to the smart
  display and MQTT broker you set up. Calendar titles are never spoken.
- If you opt in to the **Smart Home / Home Assistant MQTT bridge**
  (Settings → Smart Home, off by default), the rendered forecast
  sentence — plus a small calendar-derived `has_events` boolean — is
  published as a retained MQTT message to a broker you configure —
  typically the Mosquitto add-on running on your own Home Assistant. The
  broker host and credentials are entirely yours; nothing ClothesCast
  sends goes to a service the developer operates. See "Smart Home / Home
  Assistant bridge" below for what's in the payload.
- Your **settings travel with Android's backup**. If Google backup is on
  for your phone, Android copies ClothesCast's settings (your wardrobe,
  schedules, a location you chose, Smart Home broker address and user
  name, which calendars you picked) to your Google account, end-to-end encrypted with your screen
  lock, and puts them back when you reinstall or set up a new phone; a
  phone-to-phone transfer copies them directly. Saved API keys and
  passwords go only as ciphertext the new phone can't read, so you enter
  them again. See "Backup and moving to a new phone" below.
- Nothing is sold, no advertising, no ad-targeting profiles, no
  third-party data sharing beyond the services listed below. (The
  aggregate usage analytics + crash reports above _do_ count as
  cross-session telemetry — that's what the install identifier in the
  crash payload is for. The "Analytics and crash reporting" section
  spells out exactly what's in and out.)

## Who we are

ClothesCast is an open-source Android app developed by Mikel Ward.
The source code is at <https://github.com/mikelward/clothescast>.

## Data the app handles

### Approximate location

- **What:** Coarse latitude / longitude (city-block level, never precise
  GPS — the app declares only `ACCESS_COARSE_LOCATION`).
- **Why:** To fetch the weather forecast for where you are and to look up
  a human-readable place name to show in the UI.
- **Where it goes:**
  - [Open-Meteo](https://open-meteo.com) — receives the coarse
    coordinate to return the weather forecast, and (separately) the
    raw text you type into a location search ("Edinburgh", "新宿")
    so Open-Meteo can match it to candidate place names. The search
    text leaves the device only when you actually type into the
    Settings location picker.
  - **Google's geocoding service**, via Android's
    [`Geocoder`](https://developer.android.com/reference/android/location/Geocoder)
    API on Play Services devices — receives the coarse coordinate so
    we can look up the city name (e.g. "London") and the country code
    (used to pre-select holidays in your country). On AOSP / non-Play
    devices `Geocoder` reports no backend and we skip the lookup;
    the Today header falls back to a date-only label.
  - **Google's Weather API** ([Google Maps Platform](https://developers.google.com/maps/documentation/weather)) —
    receives the coarse coordinate to return a weather forecast, **only
    if** you turn on the "Google" forecaster on the Settings → Forecasters
    page. Off by default. It reaches Google one of two ways:
    - **With your own Google API key** (Settings → Forecasters), the
      request goes straight to Google with your key.
    - **Without a key, while signed in with Google** (see "Online TTS"
      below for what signing in stores), the request goes through a small
      ClothesCast-operated Cloud Function, which adds the developer's key
      and forwards it to Google. The function receives the coarse
      coordinate, your Firebase sign-in token and a Firebase App Check
      token. It does not log or store the coordinate; it keeps only a
      count of today's requests for your account (under a keyed hash of
      your Google account ID), deleted after the day, to cap use. As with
      the voice, Cloud Functions infrastructure logs (operated by Google
      Cloud, not configured by us) record the client IP and HTTP status
      of each call; we do not associate the IP with your account.
  - **ClothesCast's alert files, on Google Cloud Storage** — **only if**
    you turn on weather alerts in Settings → Alerts, or open its Current
    countries list (the index alone). Off by default. The
    app downloads a public index and, when it lists alerts in the 1°
    square (roughly 100 km across) around your location, that square's
    file. The square is in the file's address, so Google Cloud Storage
    sees your IP address and that square, but no coordinate, account or
    sign-in; we don't turn on request logging for the bucket. The files
    hold only public alerts from official weather services. The alerts
    that apply where you are are kept on your device until they end, you
    move, or you turn alerts off; their notifications are built on your
    device.

  None of these services receives an account, device identifier, or any
  other payload beyond the items listed above.
- **Stored on device:** Your chosen location is saved in app settings so
  the daily refresh can run without re-prompting you.
- **Retention by us:** Until you uninstall the app or change locations.
- **Retention by Open-Meteo:** See <https://open-meteo.com/en/terms>.
- **Retention by Google:** See
  <https://policies.google.com/privacy>.

### Calendar events _(optional, off by default)_

- **What:** Today's events — title, start/end time, location, all-day
  flag — read via Android's `CalendarContract` only when you grant
  `READ_CALENDAR` and enable the calendar extras setting.
- **Why:** To pair a clothes recommendation with a meeting that overlaps
  bad weather (e.g. _"Bring a jacket for your concert tonight"_).
- **Where it goes:** Calendar reading happens entirely on your device.
  Two narrow paths can let calendar-derived data leave it: (a) if the
  extras fires for today's forecast _and_ you have online TTS enabled, the
  rendered sentence (which can include the event title) is sent to your
  chosen TTS provider for vocalization; and (b) if you enable the Smart
  Home MQTT bridge, a single event-presence boolean (`has_events` — no
  titles, times, or locations) is published to your own broker. See "Smart
  Home / Home Assistant bridge" below.
- **Stored on device:** The most recent forecast snapshot is cached for
  up to one day so the app doesn't refetch on every launch. Event titles
  and locations are never written to disk; only event timing (start,
  end, all-day) and a "has a location" flag are persisted, since that's
  all the insight renderer needs to re-derive the prose.
- **Retention by us:** Replaced on the next daily refresh; cleared on
  uninstall.

### Calendar-sourced theming _(optional, off by default)_

- **What:** When you enable "Holidays" or "Birthdays" in the Holiday
  settings screen, ClothesCast reads your synced device calendars to
  detect holiday and birthday events. Detection runs entirely on-device
  (event title pattern matching + source-calendar account inspection).
- **Why:** To theme today's outfit on holidays your curated catalog
  doesn't cover (Diwali, Eid, Lunar New Year, etc.) and on detected
  birthdays — a celebratory palette + a banner naming the day.
- **Where it goes:** Detected event titles — including contact names on
  birthday events — are shown in the themed banner on your screen and in a
  banner on the outfit card for the day the forecast covers ("🎂 Alice's
  birthday"). The outfit card is an image, so the title travels wherever that
  image goes: the smart display you cast to and, if you use the MQTT bridge,
  your broker — which receives the next day's card the evening before (see
  the Smart Home section below). Neither is a service the developer
  operates. The titles are **never** read aloud through online TTS,
  **never** sent to Gemini, and **never** written to Firebase Analytics or
  Crashlytics.

  One narrow exception, and only if you use the online (Gemini) voice: on a
  day with a detected birthday, the spoken forecast opens with a generic
  "Happy birthday" — a fixed phrase from the app's own translations, with
  no name, no title, and no time. So the request carries the fact that
  *some* birthday falls today; it carries nothing about whose, or what the
  event was called. Detected public holidays from your calendar get no
  greeting at all — those titles are never spoken. On the device voice
  nothing leaves the phone either way.
- **Permission:** Both toggles require `READ_CALENDAR`, prompted by
  the toggle itself. Revoking permission later from system Settings
  doesn't auto-flip the toggle off; the reader simply returns no events
  until permission is restored.

### Notifications

- ClothesCast posts a local notification at the time you choose. The
  notification is generated on your device. Nothing is sent to a push
  service.
- With weather alerts on, the app posts a notification for each severe
  alert where you are (orange and red by default; Settings → Alerts picks
  the levels), built on your device from the alerts it fetched. The lock
  screen shows its title, end time and issuer; the area it covers waits
  until the phone is unlocked.

### Diagnostic logs and crash reports

- **What:** ClothesCast keeps a rolling on-device file of the most
  recent log lines — errors, warnings, info — at `cacheDir/diag.log`
  (plus one rotated predecessor `cacheDir/diag.log.1`, capped at
  ~200 KB each). Lines may include the rendered insight prose
  ("Insight delivered for …") and device-resolved coordinates ("Using
  device-resolved location at lat, lon"). At each launch the log also
  records **why ClothesCast's previous runs ended** — Android's own
  reason (a crash, an out-of-memory reclaim, an app update, the system
  stopping it), the exit code or signal the process ended on, how
  important Android considered the app at that moment, when it
  happened, and the system's own
  short description of it — together with
  **when ClothesCast was installed and last updated**. That is the app's
  account of itself rather than anything about you: an insight that never
  arrived looks the same whether the fetch failed or the process was
  killed before it ran, and without this there is nothing afterwards to
  tell those apart. Android's description text is written by the system
  and can name the component that stopped the app — for an update, the
  installer. If the app crashes, the stack trace is written to the
  same on-device log. The local bug-report payload includes the newest
  lines of that log that fit a report short enough to paste whole, plus
  your current settings (schedule, units, TTS choice, clothes rules) and
  the most recently rendered insight prose.
- **Why:** So you can hand a complete diagnostic snapshot to the
  developer when something goes wrong, and so the developer can be
  alerted to crashes affecting users in the wild.
- **Where it goes:**
  - **Locally, always:** after a crash the home screen surfaces a
    banner offering to share the report; tapping **Share report** opens
    Android's system share sheet so you can pick a destination (email,
    Slack, Drive, etc.). The on-device file includes the full payload
    described above (settings + insight prose + log buffer).
  - **Automatically, possibly:** the app may also send a trimmed crash
    report — stack trace, app version, Android version, device model,
    and a non-resettable install identifier used only to group duplicate
    crashes — to a third-party crash-reporting service. This automatic
    payload does **not** include insight prose, calendar data, location,
    API keys, or the in-memory log buffer. (Your settings values may
    travel separately as part of the aggregate analytics described
    below.) See "Analytics and crash reporting" below for the full
    limits.
- **Stored on device:** The diagnostic log (in the app's cache, kept for
  the newest five runs of the app) persists across launches and app
  upgrades until newer runs push it out or it is cleared on uninstall /
  cache-clear, so bug reports filed after a process restart may include
  lines from earlier runs. Sharing a report doesn't delete them, so a
  later report may repeat some of the same lines. A
  `---- process start <version> ----` marker line at each launch lets
  readers see where the current process began.
- **Retention by us:** The on-device file is yours — whatever you do
  with it is governed by the destination you share to. Anything sent
  automatically to the crash-reporting service is governed by that
  service's privacy policy.

### Smart Home / Home Assistant bridge _(optional, off by default)_

- **What:** The rendered forecast sentence — the same one displayed in
  the notification, e.g. _"Today, cool and mild. Wear a sweater. Chance
  of rain at 3pm."_ The bridge publishes this string as a retained MQTT
  message after each scheduled twice-daily refresh, so Home Assistant
  (or any MQTT-aware consumer) can read the latest value and speak it
  on a trigger of your choice (a wardrobe door opening, a humidity
  spike, a fixed time of day, etc.).
- **Why:** To let you hear your tuned ClothesCast forecast on a
  Google Home, Nest Hub, Echo, or any other speaker your home
  automation can reach — without reimplementing the clothes-rule and
  insight logic in Home Assistant.
- **Where it goes:** The MQTT broker you configure in Settings → Smart
  Home. That's typically the Mosquitto add-on running inside your own
  Home Assistant instance on your local network. The broker host,
  port, optional TLS, optional username, and topic prefix are all
  values you supply; ClothesCast never sends this payload anywhere you
  haven't pointed it at. The broker is **not** a service the developer
  operates; it's your infrastructure under your control.
- **What's in the payload:** The rendered sentence string, UTF-8
  encoded — the same text you see in the notification — and, on their
  own sibling topics when available, the outfit-card image (the same
  800 × 480 PNG shown on a Nest Hub), the spoken TTS audio clip (the
  same bytes the phone speaks, Gemini engine only), and a combined MP4
  that simply muxes that image and audio together for one-shot casting.
  With weather alerts on, the image's conditions row starts with the
  warning icon (its level only) while an official alert covers the
  card's forecast window, and the sentence ends with each such warning's
  title ("Amber wind warning").
  The image and audio carry the same insight — the card renders the
  sentence, the audio speaks it — so the MP4 introduces no new data; it
  only repackages what the image and audio topics already publish. A
  small `now/timestamp` topic carries the epoch-millis time of the most
  recent publish so a consumer can tell a fresh forecast from a retained
  one. A `has_events` topic carries a single boolean — `true`/`false` for
  whether that window has a located calendar event — so an automation can
  tell a deliberately-quiet evening (when "notify only on event nights"
  keeps the phone silent) from an outage. It carries no event titles,
  times, or locations. The payload includes any calendar-event extras
  clause that fires (e.g. _"Bring a jacket for your concert tonight"_)
  when you have the calendar extras enabled, because that clause is part
  of the rendered sentence. No coordinates, no API keys, no settings
  values, no device identifiers travel with any of these messages, with two
  exceptions you choose: the optional **Name** on the Smart Home page, and,
  when your calendar theming fires for the day a card covers, the
  celebration's name.
- **Celebrations (optional):** If you turn on calendar theming in the
  Holiday settings, a detected birthday or public holiday is named in a
  banner on the outfit-card image — the event's title as your calendar
  has it, contact name included ("🎂 Alice's birthday"). It travels wherever
  that image goes: the MQTT image topic and the combined MP4, and the smart
  display you cast to. The card is named for the day its forecast covers,
  and the bridge publishes the next day's daytime card the evening before,
  so a birthday's name reaches your broker that evening. Catalog holidays
  (Christmas, Bastille Day, …) are named the same way, from the app's own
  translations. Leave calendar theming off and no calendar title is drawn on
  the card.
- **Your name (optional):** If you type a Name on the Smart Home page
  (e.g. "Alex's"), it is drawn into the title of the outfit-card image
  ("Alex's 7am ClothesCast"), so it travels wherever that image goes — the
  MQTT image topic and the combined MP4, and the smart display you cast to.
  It also names the Home Assistant device ("Alex's ClothesCast") in the
  retained discovery configs on your broker, and becomes the topic prefix
  (`clothescast/alexs`) while you leave the topic field empty. Leave it blank
  and none of this happens. It is stored on your device and goes to the
  broker and display you configured — and, because a bug report lists your
  MQTT topic prefix and whether it comes from the name, into any bug report
  you choose to send while the prefix is name-derived.
- **Authentication:** If you set a broker username, the bridge sends
  it on connect; the corresponding password is stored on your device
  encrypted at rest (same Tink-AEAD pattern as the Gemini API key
  storage above) and only sent to the broker you configured.
- **Retention:** Retained MQTT messages persist on your broker until
  you delete them or publish a new value to the same topic. The next
  twice-daily refresh overwrites the previous payload. Retention by
  the broker is governed by your own broker configuration.
- **Setup guide:** See [docs/smart-home.md](docs/smart-home.md) for
  step-by-step configuration on both the ClothesCast side and the
  Home Assistant side.
- **Local-network discovery:** When you tap "Find broker" on the
  Smart Home settings page, ClothesCast issues standard mDNS / DNS-SD
  queries (`_home-assistant._tcp.` and `_mqtt._tcp.`) over your local
  network multicast group so it can offer to pre-fill the broker
  host. Nothing about you or your forecast is included in the queries
  — they're indistinguishable from any other mDNS browser on your
  network — and discovery stops as soon as you leave the page or pick
  a result. No discovery happens unless you tap the button.

### Online TTS: free with Google sign-in, or your own key

Online TTS (the Gemini voice) has two paths.

- **Free — the ClothesCast TTS proxy, with Google sign-in.** When you
  have not set your own Gemini key, online TTS requests go to a small
  ClothesCast-operated Cloud Function instead of directly to Google.
  The function holds a Google Gemini API key paid for by the developer,
  forwards your request to Google, and returns the audio. It does not
  log the spoken prose or the audio response. With weather alerts on, that
  prose ends with the title of each official warning in force for it
  ("Amber wind warning"), so on either path the title goes to Google with
  it. This path needs you to
  sign in with Google; until you do, the app speaks with the device
  voice instead, and the first time that happens it tells you so in a
  notification.
  - **Signing in.** **Sign in with Google** (Settings → Speech or
    Forecasters) signs
    you in to Firebase Authentication (a Google service) with your
    Google account. Firebase stores your **email address, name and
    profile photo URL** (copied from your Google account) and a
    **Firebase user ID** for ClothesCast. We use them only to know which
    account a request comes from, so the free daily limit counts per
    account across your devices, and so the developer can give
    particular accounts (such as family) a different limit. They are
    never used for advertising or tracking across apps. Signing in is
    optional; only the free voice, and the Google forecaster without a key
    of your own, need it.
  - **Sent on each request:** the rendered insight sentence (the same
    text the phone speaks), your Firebase sign-in token in the
    `Authorization` header (the proxy verifies it to read which account
    is calling; it carries the details above), a Firebase App Check
    attestation token (proves the request came from a genuine install —
    verified in-memory and discarded), and the model name. No
    coordinates, calendar metadata as fields, advertising ID, or
    hardware / device identifiers are added.
  - **Stored:** a Firestore document holding only today's date and how
    many free clips you've used today (5 by default), under a keyed hash
    of your Google account ID rather than the ID itself. It expires at
    the end of the day (midnight UTC) and is deleted automatically,
    typically within a day after that. Used only to enforce the daily
    limit.
  - **Older versions of the app** signed in anonymously instead (a
    random identifier with no name or email) and also sent a Firebase
    Installation ID. The proxy still accepts those from versions already
    installed, counting each anonymous identifier in a Firestore document
    with a first-use timestamp, a successful-call counter and a
    most-recent-use timestamp. This version does not use them. When the
    proxy stops accepting those older versions, we delete every anonymous
    sign-in and every one of these usage documents. The Installation ID
    itself belongs to the Firebase libraries on the phone, not to us;
    uninstalling the app removes it.
  - **Cloud Functions infrastructure logs** (operated by Google Cloud,
    not configured by us) record the client IP and HTTP status of
    each call. We do not associate the IP with your account.
  - **Signing out and deleting your account.** Settings → Speech (or
    Forecasters) → **Sign out** signs you out on this device. **Delete account**
    deletes your Firebase account — email, name, photo URL, user ID and
    any limit set on it. Only that day's clip count, and that day's count
    of forecast requests if you used the weather proxy, survive,
    until they expire as above; they can't identify you without your
    Google account and are kept so that deleting and re-creating an
    account doesn't reset the day's limits. To ask for deletion without the app, follow
    [Delete your ClothesCast account](docs/delete-account.md).
- **Your own key (BYOK).** Open Settings → Speech → Gemini API key and
  paste your own key. Keys are stored on your device, encrypted at
  rest using a key sealed by the Android Keystore. With your own key
  set, online TTS requests skip the ClothesCast proxy entirely and
  go straight to Google — no sign-in token, no App Check token, no
  proxy involvement, and no sign-in needed. Your key is never shared
  with us or any third party.

### Settings sync _(while signed in with Google)_

Signed in with Google, ClothesCast keeps your preferences the same on each
of your devices.

- **What's sent:** your units, time format, theme, clothing rules and
  colours, how the forecast is worded, your voice and its language, which
  forecasters you use, your weather alert choices, and which holidays you
  want (by country code), each with when it last changed and a random ID
  for the device.
- **What isn't:** your location or home, your schedule, calendars and their
  events, Smart Home and cast details, the forecast and insights, and any
  key or password.
- **Where it goes:** to Cloud Firestore in ClothesCast's Firebase project,
  stored under your Firebase user ID, readable only by you when signed in.
- **Turning it off:** the **Sync settings** switch under your account in
  Settings → Speech (or Forecasters) stops this device syncing. **Delete
  account** deletes the synced settings before the account.

### Backup and moving to a new phone

ClothesCast uses Android's own backup. The developer never sees it.

- **What's copied:** the app's settings, including your wardrobe and
  colours, schedules, voice, forecasters, holidays, a location you chose
  by hand (its coordinates and name), your Smart Home broker's address,
  topic and user name, the name you gave it, your cast device, and which
  calendars you switched on or off (by account and calendar ID, never
  their events); the
  in-app language; and the ciphertext of any API keys and broker password.
- **What isn't:** the key that decrypts that ciphertext (it is sealed in
  your phone's hardware and can't leave it), so keys and passwords have
  to be entered again; cached forecasts, insights and alerts; your Google
  sign-in for ClothesCast; logs; and crash reports.
- **Where it goes:** to your Google account, only when backup is on and
  your phone has a screen lock, so Android can encrypt it end to end; or
  straight to your new phone in a phone-to-phone transfer.
- **Turning it off:** Android's Settings → System → Backup (the name
  varies by phone) turns backup off for all apps; deleting the backup
  there removes the copy.

## Third-party services

ClothesCast talks to these services on your behalf. Their own privacy
policies apply to anything they receive:

| Service | What we send | When |
|---|---|---|
| [Open-Meteo](https://open-meteo.com/en/terms) | Coarse coordinate (forecast); your typed search text when you use the Settings location picker | Always for forecast; only when you search for a place name |
| Google's geocoding service (via Android's [`Geocoder`](https://developer.android.com/reference/android/location/Geocoder) on Play Services devices), governed by [Google's Privacy Policy](https://policies.google.com/privacy) | Coarse coordinate | Always on Play Services devices (city / country lookup for the Today header); skipped on AOSP devices |
| [Google Weather API](https://developers.google.com/maps/documentation/weather) (Google Maps Platform), governed by [Google's Privacy Policy](https://policies.google.com/privacy) | Coarse coordinate, and your own Google API key if you set one | Only if you enable the "Google" forecaster on the Forecasters page, with your own key or through the ClothesCast weather proxy |
| ClothesCast weather proxy (Cloud Function, ClothesCast-operated) | Coarse coordinate, your Firebase sign-in token and a Firebase App Check token | The Google forecaster without a key of your own, while signed in with Google |
| ClothesCast alert files (a public Google Cloud Storage bucket, ClothesCast-operated), governed by [Google's Privacy Policy](https://policies.google.com/privacy) | Which 1° square's file the app downloads (it's in the address), and the IP address any download carries | Only if you turn on weather alerts on the Alerts page, or open its Current countries and regions list (the index only) |
| Google Firebase Authentication, governed by [Google's Privacy Policy](https://policies.google.com/privacy) | Your Google sign-in (email address, name, profile photo URL), to create and refresh your Firebase sign-in | Only if you sign in with Google (Settings → Speech or Forecasters), then periodic token refreshes |
| Google Cloud Firestore (ClothesCast's Firebase project), governed by [Google's Privacy Policy](https://policies.google.com/privacy) | Your synced preferences (see "Settings sync"), under your Firebase user ID | While signed in with Google and **Sync settings** is on |
| ClothesCast TTS proxy (Cloud Function, ClothesCast-operated) | The short rendered insight sentence, your Firebase sign-in token, a Firebase App Check token, and the Gemini model name | Online TTS with the free voice, while signed in with Google |
| [Google Gemini API](https://ai.google.dev/gemini-api/terms) | The short rendered insight sentence (forwarded by the proxy, or sent directly when you use your own key) | Online TTS, either path |
| Your self-hosted MQTT broker (e.g. Mosquitto inside Home Assistant) | The short rendered insight sentence; the outfit-card image, TTS audio, and muxed MP4 on sibling topics; an update timestamp; and a calendar-derived `has_events` boolean (no event titles, times, or locations) — all as retained MQTT messages | Only if you opt in to the Smart Home bridge and configure a broker |
| Android backup (Google One / Google Drive backup), governed by [Google's Privacy Policy](https://policies.google.com/privacy) | Your ClothesCast settings and the encrypted (unreadable) key store, end-to-end encrypted with your screen lock — see "Backup and moving to a new phone" | Only if backup is on in your phone's settings and the phone has a screen lock; Android decides when |
| Analytics / crash-reporting service (e.g. Firebase Crashlytics + Google Analytics for Firebase) | Aggregate usage events and crash diagnostics — see "Analytics and crash reporting" below for what's in and out | Only if you turn on crash and usage reporting in Settings → Privacy, plus the one upgrade exception described there |

These providers act as service providers fulfilling a single request and
returning the result. When the ClothesCast TTS proxy is in the path, it
adds your sign-in token and the App Check token described above; when
you use your own Gemini key, the request goes straight to Google and no
sign-in token is attached.

Note on Gemini API: request inputs are not retained for training by
default. See the provider's policy linked above for the authoritative
terms.

## What we do _not_ collect

- No passwords and no account of our own. The only sign-in is the
  optional Sign in with Google, used for two things: the free online
  voice ("Online TTS" above), and the Google forecaster without a key of
  your own (the ClothesCast weather proxy under "Third-party services").
  Nothing else in the app needs it.
- No advertising identifiers, no ad networks, no ad targeting.
- No precise GPS location.
- No contacts, photos, microphone, or files.
- No data is sold or shared for advertising, profiling, or model training
  by us. (Provider terms govern what they may do; the linked policies
  above describe their commitments for API access.)

## Your controls

- **Location:** Revoke the Location permission in Android Settings, or
  change / clear it in ClothesCast's Settings.
- **Calendar:** Revoke `READ_CALENDAR` in Android Settings, or turn off
  "Use calendar events" in ClothesCast's Settings.
- **Online TTS:** Switch the voice engine to "Device" in Settings → Speech
  to keep all spoken text on-device.
- **Weather alerts:** Turn them off in Settings → Alerts; the app stops
  checking, forgets the alerts it holds and removes their notifications.
- **API keys:** Clear them from Settings → API Keys at any time.
- **Google account:** Sign out, or delete your ClothesCast account
  (email, name, photo URL and user ID), in Settings → Speech or
  Forecasters. Uninstalling
  doesn't delete it; use Delete account first, or follow
  [Delete your ClothesCast account](docs/delete-account.md).
- **Everything:** Uninstalling the app deletes all locally stored data
  (settings, cached insight, API keys). A copy of the settings in your
  Android backup stays until you turn backup off or delete it.

## Analytics and crash reporting

To spot bugs and decide which features are worth keeping, ClothesCast
can send two kinds of payload to a third-party reporting service (e.g.
Firebase Crashlytics + Google Analytics for Firebase, or equivalent).

**This is off until you turn it on**, in Settings → Privacy. Both SDKs
are started with collection disabled, before any of the app's own code
runs, so on a fresh install nothing is sent and nothing is queued to be
sent.

Being exact about one thing, because "off" does not mean the same for
both: analytics collects nothing at all, but the crash reporter still
writes a crash to your phone even while it is off — turning collection
off stops it *sending*, not catching. Such a report is never sent, and
it is discarded the moment you first turn the switch on rather than
being released. The goal, once you do turn it on, is to inform product
decisions, not to identify you.

What's sent, once it is on:

- **Crash reports:** stack trace, app version, Android version, device
  model, and a non-resettable install identifier used to group duplicate
  crashes. Sent automatically when a crash occurs.
- **Aggregate usage events:** the values of your in-app settings — TTS
  engine, schedule cadence, delivery mode, units, notification time,
  clothes-rule customisations, and the like — plus basic lifecycle
  events such as app open and daily refresh, so unused options can be
  pruned and defaults tuned.
- **API-call outcomes:** one event per outgoing network request to
  Open-Meteo, Google's Weather API (only if you enable the Google
  forecaster), or Gemini, carrying the endpoint identifier (e.g.
  `open_meteo_forecast`, `google_weather`), the HTTP status code, an outcome bucket
  (`success` / `http_error` / `timeout` / `network_error` /
  `other_error`), and the request latency in milliseconds. No URL
  parameters, no request or response bodies — the endpoint identifier
  is a fixed string from a short enum, not a captured URL. Used to spot
  rate-limit hits and transient server issues in aggregate. Failures
  that look like "device offline / airplane mode" are filtered out
  before the event is sent so the stream reflects real provider issues
  rather than the user's local radio state.
- **Notification delivery timing:** when the daily / tonight alarm
  actually posts its notification, one event carries the slot
  (`today` / `tonight`) and two delay numbers in milliseconds — alarm
  fire delay (how late the OS released the alarm after the scheduled
  trigger, an indicator of Doze deferral) and total delay (how late
  the notification reached the system, which also folds in WorkManager
  waits for connectivity). No timestamps, no location, no calendar or
  insight content. Used to spot regressions in delivery punctuality.
  Powered-off / airplane-mode misses simply don't appear in the
  stream — the event only fires when a notification is actually
  posted, so unfired alarms aren't reported.
- **Daily refresh outcomes:** when the scheduled fetch + insight + notify
  pipeline reaches a terminal result, one event carries the slot
  (`today` / `tonight`), an outcome bucket (`success`, `forecast_error`,
  `no_location`, `cancelled`, or `other_error`), and the wall-clock
  latency from worker start to terminal result in milliseconds. No
  forecast content, no insight prose, no location coordinates, no error
  messages. Used to spot regressions in delivery reliability ("what
  percentage of scheduled refreshes actually completed today?").
  WorkManager retries between transient failures (no connectivity, 5xx
  from upstream) aren't reported individually — only the terminal
  outcome the user actually sees.
- **Settings snapshot:** once per app process start, and again each time
  the user changes a non-voice setting later in the same process, one
  event carries the resolved values: unit settings (auto vs. explicit
  choice + the unit in effect), delivery mode for the daily and
  tonight slots, theme mode, colour palette, the default-bottom
  fallback choice, the four schedule booleans (tonight enabled,
  notify-only-on-events, daily-mention-evening-events, use-calendar-
  events), the day-of-week counts for daily and tonight schedules
  (1..7), and the schedule times bucketed to the hour ("00".."23").
  No exact local time, no calendar content, no location, no insight
  prose. The launch-time emission is intentional — it samples the
  population's default behaviour without requiring the user to
  interact, so reports can answer "which features do users actually
  configure and which defaults serve them best?"
- **Clothes-rule customisation snapshot:** same cadence as the settings
  snapshot — once per app process start, then again whenever the user
  edits their clothes rules in the same process. One event carries:
  the count of catalog defaults the user has changed; the count of extra
  rules added beyond the catalog defaults; a sorted comma-joined list
  of which catalog categories were customised; an `all_defaults` flag;
  per-category integer Celsius deltas from the default threshold for the
  temperature rules (`sweater` / `jacket` / `coat` / `gloves` / `shorts`),
  clamped to ±5°C (so e.g. moving the jacket threshold from 10°C down to
  8°C reports `-2`); and, for the two rain-gear rules (`umbrella`,
  `rain jacket`), a signed percentage-point delta of their rain-probability
  gate from the default, rounded to the nearest 10 and clamped to ±50 (so
  raising the umbrella gate from 20% to 60% reports `+40`). A rain-gear
  rule whose only change is its weather-code floor (drizzle / rain / off)
  still shows up in the customised-categories list, but the floor value
  itself is never sent. No raw thresholds, no weather-code values, no
  user-added rule items.

What's **not** sent — these are hard limits, not "best-effort":

- **No calendar event data.** Not titles, not times, not locations, not
  attendees, not whether you have any events at all. The calendar-sourced
  holiday/birthday titles described above stay on-device — the themed
  banner is rendered locally, never read aloud through online TTS, never
  sent to Gemini, and never written to Firebase. (The generic "Happy
  birthday" greeting noted in that section does reach Gemini on the online
  voice; it never reaches Firebase.)
- **No user names**, account identifiers, email addresses, or contact
  info. This explicitly includes contact names that may appear on
  birthday-themed banners on the Today screen.
- **No location coordinates** or geocoded place names.
- **No insight prose**, notification text, or anything else that could
  carry free-form user content. _Exception:_ if you opt in to the Smart
  Home / Home Assistant MQTT bridge in Settings → Smart Home and
  configure a broker, the rendered insight sentence is sent to **that
  broker** — your own infrastructure, not the analytics service.
- **No API keys** or other credentials.
- **No precise GPS** or advertising identifiers.

**It is off until you turn it on, and you can turn it back off.**
Settings → Privacy has the switch. Leave it alone and nothing is sent —
with one exception, if you are updating from a version where reporting was
on: the reporting libraries start before any of the app's own code, so a
report they were already holding — or an event they record themselves in that
moment — can still go before the app turns them off. The app does that on its first launch after the update, and they
start off from then on — unless that launch ends before the app gets that
far, in which case the next one tries again. A fresh install is never in
this position. The Changelog entry for 2026-08-28 describes it in full.

Turn it on and then off again and the app stops collecting, resets the
analytics identifier so a later re-enable starts a new stream rather than
resuming the old one, and asks the crash reporter to discard the reports
it is still holding.

Two things worth being exact about. If the app crashes while reporting is
off, the reporting library still writes that crash to your phone — it is
never sent, and it is discarded the moment you first turn the switch on,
rather than being released. And within a period you *had* switched on,
anything already queued can't be recalled, and a crash or event landing
in the moment you flip the switch is handed over before the new setting
reaches the library; either of those may still go.

The reporting service receives only what's described above and is bound
by its own privacy policy (linked from the third-party services table
above once a specific provider is chosen). ClothesCast is open source,
so you can audit exactly what's instrumented at
<https://github.com/mikelward/clothescast>.

## Children

ClothesCast is not directed at children under 13 and does not knowingly
collect personal data from them.

## Changes

If this policy changes, the updated version is committed to
<https://github.com/mikelward/clothescast/blob/main/PRIVACY.md> and the
"Last updated" date at the top reflects the change. A short summary of
each material change is added to the [Changelog](#changelog) below, and
material changes are also noted in the app's release notes.

The full revision history of this file is viewable on GitHub:
**[View all changes to PRIVACY.md →](https://github.com/mikelward/clothescast/commits/main/PRIVACY.md)**

## Contact

Open an issue at <https://github.com/mikelward/clothescast/issues> or
email the address listed on the Play Store listing.

## Changelog

- **2026-12-18** — Signed in with Google, your preferences (units,
  formats, clothing rules, voice, forecasters, alerts and holidays) sync
  across your devices through Cloud Firestore. Your location, schedule,
  calendars and keys don't. Deleting your account deletes them.

- **2026-11-10** — ClothesCast's settings now go into Android's backup:
  to your Google account, end-to-end encrypted with your screen lock,
  when backup is on, or straight across in a phone-to-phone transfer.
  They include a location you chose and your Smart Home broker's address
  and user name. API keys and passwords go only as ciphertext the new
  phone can't decrypt; caches, sign-in and logs stay behind.

- **2026-10-23** — Opening **Current countries** on the Alerts page
  downloads the public alerts index to list the countries alerts come
  from, even with alerts off. It carries your IP address, as any download
  does, but no location or square.
- **2026-10-23** — Weather alerts no longer come from Google: the app
  stops sending your coarse coordinate and language to Google's Weather
  API or the ClothesCast alerts proxy, which is removed, and alerts no
  longer need Sign in with Google. With alerts on, it downloads
  ClothesCast's own alert files from a public Google Cloud Storage bucket
  instead: an index, and the file for the 1° square around you (no
  coordinate), then checks on your phone whether an alert covers you.
  Where those files don't reach, the Alerts page says alerts aren't
  available.
- **2026-10-22** — Added optional **weather alerts** (Settings → Alerts,
  off by default). When on, your coarse coordinate and the app's language
  go to Google's Weather API about every 3 hours (hourly in severe weather)
  and when you open the app, either with your own Google key or, signed in
  with Google, through a new ClothesCast alerts proxy that doesn't log or
  store either and counts only today's requests per account. Severe alerts
  where you are post a notification built on your device. The daily
  ClothesCast ends with the title of each warning in force for it, so the
  online voice and your Smart Home broker receive that title with the rest
  of the sentence.
- **2026-10-19** — Added a [page for deleting your account](docs/delete-account.md)
  without the app: email play@mikelward.com from the Google account you
  signed in with. Older versions' anonymous sign-ins and their usage
  documents are deleted when the proxy stops accepting those versions.
- **2026-10-18** — The free online voice now needs **Sign in with
  Google**, as does the Google forecaster without a key of your own,
  which now goes through a ClothesCast weather proxy that receives your
  coarse coordinate and doesn't log or store it. Signing in stores your Google email address, name, profile
  photo URL and a Firebase user ID with Firebase Authentication, and the
  free daily limit now counts per Google account (a keyed hash of its ID,
  holding only today's count, deleted after the day). You can sign out or
  delete the account in Settings → Speech. Older versions' anonymous
  sign-in is no longer used by this version. Until you sign in, the app
  uses the on-device voice and tells you once in a notification.
- **2026-10-14** — When your calendar theming fires for the day a forecast
  covers, the outfit-card image names the celebration in a banner under its
  title, contact name included ("🎂 Alice's birthday"), so a birthday or
  holiday title from your calendar now reaches your own smart display and
  MQTT broker — the broker from the evening before, when the bridge
  publishes the next day's card. Calendar titles are
  still never spoken, and nothing new reaches the online voice. Off unless
  you turn on calendar theming.

- **2026-10-10** — Added the optional Smart Home **Name**. When set, it
  appears in the outfit-card image title, the Home Assistant device name and
  (while the topic field is empty) the MQTT topic prefix, and so reaches your own broker and smart
  display. Blank by default.

- **2026-08-28** — **Crash and usage reporting is now off until you turn it
  on.** It used to be on by default, with a one-time banner telling you how to
  switch it off. Both SDKs now start with collection disabled, before any of
  the app's own code runs, so on a fresh install nothing is sent and nothing is
  queued to be sent. An existing install that never made a choice is treated as
  not having consented, so reporting stops there too until it is turned on. The
  Today banner is now an invitation rather than a notice.

  **Existing installs are migrated, not grandfathered.** An install that had
  never made a choice is treated as not having agreed: on its first launch
  after the update the app turns both reporting SDKs off and discards whatever
  they were holding, rather than leaving them as they were. That step is
  necessary rather than belt-and-braces — the crash reporter keeps its own
  copy of the collection setting, and it outranks the app's new default.

  One exception, and only if you had reporting on before: the reporting
  libraries start before any of the app's own code, so for the moment between
  them starting and the app turning them off, a report they were already
  holding — or an event they record themselves in that moment — can still go.
  Nothing the app itself records reaches that window: everything that produces
  usage events waits until the stored choice has been applied to both
  libraries. That moment is the first launch after the update, and
  they start off from then on — but a launch that ends before the app reaches
  that step leaves them on, so the next launch opens the same moment again and
  turns them off there. There is no such window on a fresh install, where they
  have never been on.

  **A crash captured before you first turn it on is discarded, not sent.**
  Discarding held reports is new in this release, in both directions:
  previously the switch set the two collection flags and nothing else, so
  turning reporting off left whatever was already captured on the phone.
  Now turning it off discards what is still held, and turning it on for the
  first time does too — because switching the reporter to "don't send" never
  stopped it writing crashes to the phone.

  Turning it off after a period with it on also **resets the analytics
  identifier**; previously the switch set the collection flags and nothing
  more, and those take effect only from the next launch. One limit remains and
  applies only to a period you had switched on: a crash report or usage event
  already queued during that period cannot be recalled.

- **2026-06-21** — The **Smart Home / Home Assistant MQTT bridge** now
  publishes a `has_events` boolean (`true`/`false`) on each window's topic
  (and the `now` mirror): whether that forecast window has a located
  calendar event, so a Home Assistant automation can tell a deliberately-
  quiet evening (when "notify only on event nights" keeps the phone silent)
  from an outage. This is a new calendar-derived field crossing the device
  boundary — but only to your own broker, only when you have both the
  calendar extras and the bridge enabled, and it carries no event titles,
  times, or locations, just the single boolean. See the updated "Smart Home
  / Home Assistant bridge" and "Calendar events" sections above.
- **2026-06-17** — Rain gear (umbrella, rain jacket) now also fires on the
  forecast weather code, catching drizzle the probability gate misses. The
  `clothes_rules_snapshot` analytics event gained one aggregate param,
  `rain_jacket_delta_pct`: the rain jacket's rain-probability gate as a
  signed percentage-point delta from its 50% default, bucketed exactly like
  `umbrella_delta_pct` (rounded to the nearest 10, clamped to ±50, `MISSING`
  if deleted). No raw thresholds, no weather-code values, no calendar /
  location / insight content — same hard limits as the rest of the event.
- **2026-06-01** — The umbrella is now a default clothes rule keyed on
  rain probability. The `clothes_rules_snapshot` analytics event gained
  one aggregate param, `umbrella_delta_pct`: the user's umbrella
  rain-probability gate as a signed percentage-point delta from the 30%
  default, rounded to the nearest 10 and clamped to ±50 (e.g. `"+30"`,
  `"-20"`, `MISSING` if the rule was deleted). Same hard limits as the
  rest of the event — no raw thresholds, no calendar / location / insight
  content.
- **2026-05-31** — Transitional note for the identifier change below:
  during the staged rollout the app sends *both* the new anonymous
  Firebase Authentication identifier and the older Firebase Installation
  ID, so older versions of the proxy keep working while clients update.
  Both are anonymous, random identifiers with no personal information.
  The Installation ID is dropped once the rollout completes.
- **2026-05-31** — Hardened the shared-key TTS identifier. The free
  online-TTS path now identifies each install by an anonymous Firebase
  Authentication identifier, verified on the server, instead of the
  Firebase Installation ID the app previously sent in a header. This
  stops a modified client from rotating the identifier to bypass the
  daily free-clip limit. The identifier is still random and carries no
  personal information; the daily counter moved from
  `installs/<install ID>` to `quota/<anonymous ID>`. To obtain the
  identifier the app now signs in anonymously to Firebase Authentication
  (a Google service) — no name, email, or password, and no user-facing
  account. See "Online TTS: shared key by default, your own key on
  request" and the third-party services table above.
- **2026-05-31** — Online TTS now has a shared-key default: when you
  haven't supplied your own Gemini API key, the spoken sentence is sent
  to a small Cloud Function operated by the developer, which forwards
  it to Google's Gemini API and returns the audio. The function holds
  the Gemini key, doesn't log the spoken prose, and records only a
  per-install counter (keyed by your Firebase Installation ID) for
  capacity planning. A Firebase App Check token is sent alongside each
  request to prove it came from a genuine install; it's verified and
  discarded. The BYOK path (your own key in Settings) is unchanged and
  bypasses the proxy entirely. See "Online TTS: shared key by default,
  your own key on request" and the updated third-party services table
  above for the full breakdown.
- **2026-05-29** — The optional usage-analytics settings snapshot now
  records one analytics event per Settings page (Schedule, Clothes,
  Format, Region, Display, Calendar) instead of a single combined event.
  Content-neutral: the same coarsened settings values are reported, just
  grouped by page; nothing new leaves the device and the same privacy
  toggle still gates it.
- **2026-05-23** — Internal change to how the daily insight is cached on
  device: the cache now stores the upstream forecast snapshot plus
  minimal event timing (start, end, all-day, a "has a location" flag),
  and re-derives the insight against your current settings on read.
  Event titles and free-form locations are not written to disk. No
  material change to what leaves the device. See the updated "Calendar
  events" section above.
- **2026-05-16** — Added an optional **Smart Home / Home Assistant MQTT
  bridge** (Settings → Smart Home; off by default). When enabled, the
  app publishes the rendered forecast sentence as a retained MQTT
  message to a broker you configure (typically the Mosquitto add-on
  inside your own Home Assistant). This relaxes the existing "insight
  prose never leaves the device" hard limit — but only to your own
  broker, never to a developer-operated service or analytics endpoint.
  The broker password, if you set one, is stored on-device encrypted
  with the same Tink-AEAD pattern as the Gemini API key. See the new
  "Smart Home / Home Assistant bridge" section above and
  [docs/smart-home.md](docs/smart-home.md) for the full setup.
- **2026-05-14** — Added three new aggregate analytics events:
  `daily_refresh` (slot + outcome bucket + latency, one per terminal
  result of the scheduled fetch + notify pipeline; WorkManager retries
  between transient failures aren't individually reported),
  `settings_snapshot` (the resolved values of the non-voice user
  settings — units, delivery mode, theme / palette / default-bottom,
  the four schedule booleans, day counts, and schedule times bucketed
  to the hour), and `clothes_rules_snapshot` (counts of customised
  defaults and extra rules, sorted list of customised categories, plus
  per-category integer Celsius delta from the default threshold,
  clamped to ±5°C). No raw thresholds, no exact local times, no
  calendar / location / insight content; same hard limits in
  "Analytics and crash reporting" apply.
- **2026-05-12** — Added two new aggregate analytics events: per-request
  API-call outcomes (endpoint identifier, HTTP status, outcome bucket,
  latency) for Open-Meteo and Gemini, and notification-delivery delay
  (slot + two millisecond delays) when the daily alarm actually posts.
  Neither event carries request bodies, URL parameters, location,
  timestamps, or calendar / insight content; the offline-failure
  filter on API events drops airplane-mode noise. Same hard limits in
  "Analytics and crash reporting" apply; the toggle in Settings →
  Privacy still controls whether anything is sent.
- **2026-05-12** — Diagnostic logs are now persisted to
  `cacheDir/diag.log` (with one rotated predecessor, ~200 KB each)
  instead of living only in a process-memory ring buffer. This lets
  errors logged by background workers reach a bug report filed after
  the OS later kills the process. The categories of data the diag log
  may contain (rendered insight prose, device-resolved coordinates,
  error / warning text) are unchanged — they were already shown in the
  bug-report payload from the in-memory buffer; what changes is that
  they now live on disk between launches, similar to the existing
  crash file. Nothing new leaves the device; the bug-report share-sheet
  flow is unchanged.
- **2026-05-06** — Removed OpenAI and ElevenLabs as TTS provider options;
  Google Gemini is now the only online TTS provider. Removed the
  corresponding rows from the third-party services table and the note on
  OpenAI's 30-day input retention. Updated the API-key storage description
  accordingly. No change to what data leaves the device or when.
- **2026-05-05** — Wired the previously-anticipated Firebase Crashlytics
  + Google Analytics for Firebase integration into the app. Default-on
  with a one-time non-blocking notice on the Today screen pointing the
  user at the new Settings → Privacy toggle to turn it off. The hard
  limits described in "Analytics and crash reporting" above are
  unchanged; this entry just records that the SDKs are now actually
  loaded (provided the developer has supplied `app/google-services.json`).
- **2026-05-03** — Permitted automatic crash reporting and aggregate
  usage analytics in all builds and for all users, with hard limits on
  what those payloads may include (no calendar data, location, insight
  prose, API keys, precise GPS, or ad identifiers). Broadened analytics
  to cover in-app settings values. Simplified the API-key storage
  description.
- **2026-05-01** — Initial publication.

[View full revision history on GitHub →](https://github.com/mikelward/clothescast/commits/main/PRIVACY.md)
