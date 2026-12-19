# Play Store App content and Data Safety answers

Reference for the manual Play Console declarations under **Monitor and improve → Policy and
programs → App content**. The facts come from [`PRIVACY.md`](../../PRIVACY.md), which stays
the source of truth: whenever `PRIVACY.md` changes, re-check this file and the Play Console
form. See also [`docs/play-store-internal-testing.md`](../play-store-internal-testing.md) for
the foreground-service declarations and direct Play Console URLs.

## App content (Policy → App content)

| Question | Answer |
|---|---|
| Privacy policy | `https://mikelward.github.io/clothescast/PRIVACY.html` |
| App access | Core weather forecasts, clothing suggestions, widgets, schedules, and on-device speech work without signing in. Optional **Sign in with Google** (**Settings → Account**) unlocks the free Gemini voice proxy, the keyless Google Weather forecaster proxy, and cross-device settings sync. If reviewers test signed-in features, note that any standard Google account can sign in (no allowlist or paid subscription required). |
| Ads | No |
| Advertising ID | No (`AndroidManifest.xml` strips `com.google.android.gms.permission.AD_ID` with `tools:node="remove"`) |
| Target audience | 13 and over only; appeals to children: No (`PRIVACY.md` states the app is not directed at children under 13) |
| News app | No |
| Government app | No |
| Financial features | None |
| Health | No |
| Location permissions | `ACCESS_COARSE_LOCATION` and `ACCESS_BACKGROUND_LOCATION` declared so scheduled daily/evening briefings can fetch the forecast for the user's current coarse location when the app is not open (optional; users can instead pick a fixed city). |
| Foreground service permissions | `FOREGROUND_SERVICE_DATA_SYNC` and `FOREGROUND_SERVICE_MEDIA_PLAYBACK` — see [`docs/play-store-internal-testing.md`](../play-store-internal-testing.md#foreground-service-permissions) for the exact justifications and demo video instructions. |

## Data Safety

### Data collection and security

- **Collects or shares any required user data types:** Yes
- **Encrypted in transit:** Yes (Open-Meteo, Google Geocoder, Google Weather / Gemini APIs, ClothesCast Cloud Functions, Google Cloud Storage alert files, Firebase Authentication, Cloud Firestore, and Firebase Crashlytics/Analytics are all HTTPS)
- **Account creation:** Yes — **OAuth** (Sign in with Google)
- **Account deletion URL:** `https://mikelward.github.io/clothescast/docs/delete-account.html` (in-app deletion via **Settings → Account → Delete account**, plus email fallback for users without the app)
- **Data deletion without deleting account:** No (turning **Sync settings** off stops syncing on this device; remote Firestore sync documents are deleted with **Delete account**, and today's anonymized daily quota counter expires automatically at midnight UTC)
- **Independent security review:** No

### Data usage and handling

| Data type | Collected | Shared | Ephemeral | Required or optional? | Purposes |
|---|---|---|---|---|---|
| Location → Approximate location | Yes | No | No | Required | App functionality, Analytics |
| Personal info → Name | Yes | No | No | Optional | Account management |
| Personal info → Email address | Yes | No | No | Optional | Account management |
| Personal info → User IDs | Yes | No | No | Optional | Account management, App functionality, Fraud prevention, security, and compliance |
| App activity → App interactions | Yes | No | No | Optional | Analytics |
| App activity → In-app search history | Yes | No | No | Optional | App functionality |
| App activity → Other actions | Yes | No | No | Optional | App functionality *(optional: Personalization)* |
| Calendar → Calendar events | Yes | No | No | Optional | App functionality |
| App info and performance → Crash logs | Yes | No | No | Optional | Analytics |
| App info and performance → Diagnostics | Yes | No | No | Optional | Analytics |
| Device or other IDs | Yes | No | No | Optional | App functionality, Analytics, Fraud prevention, security, and compliance |

Why:

- **Location → Approximate location:** ClothesCast declares only `ACCESS_COARSE_LOCATION`
  (never precise GPS). The coarse coordinate goes to Open-Meteo (forecast), Android's
  `Geocoder` (city/country name), optionally Google's Weather API (directly with your own key,
  or ephemerally through the ClothesCast weather proxy while signed in), and — when weather
  alerts are enabled — as a 1° (~100 km) grid-square filename to ClothesCast's public GCS
  bucket. It is marked **Required** because fetching a weather forecast needs a location (even
  a manually chosen city sends its coarse coordinate). It is **Ephemeral = No** and includes
  **Analytics** because opt-in Firebase Analytics stores the rough region inferred from the
  client IP address.
- **Personal info → Name and Email address** are **Optional**: collected only when the user
  chooses **Sign in with Google** via Firebase Authentication, used only for **Account
  management**.
- **Personal info → User IDs** is **Optional**: when signed in, Firebase Authentication stores
  the Firebase UID (**Account management**), Cloud Firestore keys synced preferences under
  `users/{uid}/sync` (**App functionality**), and the TTS/weather proxy stores a daily request
  count under a keyed hash of the Google account ID until midnight UTC to enforce daily free
  limits and prevent reset-by-delete (**Fraud prevention, security, and compliance**).
- **App activity → Other actions** is **Optional**: while signed in with Google and **Sync
  settings** is on, ClothesCast syncs preferences (`SettingsSyncedStore.SYNCED_KEYS`: units,
  formats, theme, catalog clothing rules and colors, voice style, forecasters, alert choices,
  and holiday countries) to Cloud Firestore (`users/{uid}/sync`). Location, schedule,
  calendars, Smart Home/Cast details, forecasts, and API keys are never synced. Clothing rules
  use a fixed garment catalog (no free-text user-generated content).
- **App activity → In-app search history** is **Optional**: text typed into the Settings
  location picker is sent to Open-Meteo geocoding so it can suggest matching places. Marked
  **Ephemeral = No** conservatively.
- **Calendar → Calendar events** is **Optional** and **Ephemeral = No**: calendar reading runs
  on-device and is off by default, but if the user opts in to both calendar extras/birthdays
  and online TTS (Gemini), an event-derived clause or generic "Happy birthday" greeting can
  appear in the spoken sentence sent to the TTS proxy / Gemini API. While the ClothesCast TTS
  proxy does not log or store the prose or audio, Google's Gemini API retains prompts and
  outputs for up to 55 days for abuse monitoring, so it does not qualify as memory-only
  ephemeral processing under Play's definition.
- **App activity → App interactions**, **Crash logs**, and **Diagnostics** are **Optional**:
  sent to Firebase Analytics / Crashlytics only when the user turns on crash and usage
  reporting in **Settings → Privacy** (off by default).
- **Device or other IDs** is **Optional**:
  - **App functionality:** when signed in and syncing, each install generates a random UUID
    (`device-<uuid>`) stored as its Firestore sync document ID and in hybrid logical clock
    stamps to merge edits across devices.
  - **Analytics:** opt-in Firebase Crashlytics installation ID and Analytics app-instance ID.
  - **Fraud prevention, security, and compliance:** Firebase App Check attestation tokens on
    TTS and weather proxy calls.
- **Shared = No** on every row: Firebase / Google Cloud act as service providers, and forecast
  / geocoding / TTS requests are fulfilled on the user's behalf with no advertising or
  third-party profiling.
- **Not declared:**
  - **Android Auto Backup and device-to-device transfer:** OS/platform-controlled backup to the
    user's Google account, and `data_extraction_rules.xml` sets
    `disableIfNoEncryptionCapabilities="true"` so cloud backup runs only with screen-lock
    end-to-end encryption.
  - **Smart Home MQTT bridge and LAN Cast:** user-configured destinations on the user's own
    broker/network, never operated by the developer.
  - **Local bug report:** user-initiated share through Android's share sheet.
  - **Google profile photo URL:** stored by Firebase Auth as part of the OAuth profile, not a
    user-uploaded photo (`Photos and videos → Photos`).
