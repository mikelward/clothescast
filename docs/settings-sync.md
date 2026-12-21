# Settings sync

Signed in with Google, ClothesCast keeps units, formats, clothing rules and
the other preferences below the same on each of the user's devices. The
schedule, places, calendars and keys stay on each device (maintainer,
2026-12-18: "per device for the schedule. stuff like units and format and
rules should sync"). The design is stopdash's (`mikelward/stopdash`
`dev-docs/drive-sync.md`), ported to Kotlin in `:core:data`
(`app.clothescast.core.data.sync`), so the two apps can later share one library.

## Storage

- **Cloud Firestore**, through its REST API over Ktor with the user's Firebase
  ID token (no Firestore SDK). One document per device:
  `users/{uid}/sync/device-<install id>` (debug builds write `debug-device-…`, so
  a debug install never merges into a release one). Each device writes only its
  own document and reads every other device's.
- `firestore.rules` lets only the signed-in user read or write
  `users/{uid}/sync/*`; everything else stays denied. Deploy with
  `make deploy PROJECT=clothescast-ecce9` before a build that syncs ships.
- **Cost**: a few small documents per user, read and written on foreground, on
  sign-in and a few seconds after a change. Well inside Firestore's free tier
  (50k reads and 20k writes a day), so £0 at this scale.

## Merge

- Each setting carries a hybrid logical clock stamp (wall time from the
  server's `Date` header plus the monotonic clock, a counter, the device id).
  The newest change wins, per setting. A removed setting (reset to default) is
  kept as a removal, so it wins over an older value elsewhere.
- First device to sync wins: a device syncing for the first time when another
  device has already synced adopts the remote settings instead of stamping its
  pre-sync catalog over them. After joining, only subsequent edits are stamped
  and win.
- A value this build can't read (a newer app's) is kept for the device that
  wrote it, and the switch says "Update ClothesCast to sync with your other
  devices".
- A setting this build doesn't know (a newer app's new setting) is kept, as it
  came, in `settings_sync_foreign_json`: synced on, never applied, so it isn't
  taken for removed. Once an update knows it, it becomes a setting at the
  next sync.
- A known setting sent as a type this build doesn't store it as (another
  build changed its type) is kept the same way and never written, so the
  settings stay readable. Sync keeps sending the peer's value until the
  user changes that setting on this device; the local value stays in use
  here meanwhile.
- The write to the settings DataStore is a compare-and-set against what the
  sync read: a change the user made meanwhile is kept, and the next sync sends
  it. A sync mark written with each sync tells the sync's own writes from the
  user's, so only the user's start a new sync.

## What syncs

`SettingsSyncedStore.SYNCED_KEYS` is the whole list: region and units, time
format, theme and palette, Today's section order; clothing rules, defaults and
colours; insight wording formats; voice, style and language; forecasters and
their colours; weather alerts; holiday choices (by country code). Anything not
listed stays on the device, notably the location and home, calendars, the
schedule and delivery, the device voice and text size, Smart Home, cast,
dismissed cards, telemetry choices and every key.

## Running

- WorkManager unique work `settings-sync` (network required, exponential
  backoff, at most 3 attempts), requested on foreground, on sign-in, and 5s
  after a synced setting changes. One sync at a time, bound to the uid it
  started with. Signing out, switching accounts or turning sync off midway
  stops it before it writes the settings, and refuses its remaining requests.
- The per-device ledger lives in `noBackupFilesDir/settings-sync/` with the uid
  it belongs to, so neither Android backup nor a new account reuses it.
- The switch, under the signed-in account in Settings → Account, is on by default; turning it off stops syncing on that device
  and keeps the ledger, so turning it back on resumes.
- The diagnostic log hears each sync's start and outcome only: never a
  setting, email, uid or token.

## Account deletion

Delete account deletes every `users/{uid}/sync` document (with a freshly
refreshed token) before the Firebase user. If that fails, the account is kept
and the user is told it couldn't be deleted, so no synced settings outlive the
account.
