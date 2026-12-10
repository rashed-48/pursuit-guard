# Pursuit Guard

An anti-theft app for Android phones, built for the way phones are actually stolen in Bangladesh: snatched, switched off or force-restarted, SIM pulled, someone else's SIM put in, then sold or stripped for parts.

Google Find Hub and Samsung Find only help while the phone is on, online and signed in. Pursuit Guard covers the gaps around them: it reports over **plain SMS** when there is no internet, uses **the thief's own SIM** to report, takes **face photos** of whoever handles the phone, and builds an **evidence pack** for the police.

> Tested on a Samsung Galaxy A54 (One UI 8.5, Android 16). Minimum Android 12.

## Download

**[⬇ PursuitGuard.apk (latest)](https://github.com/rashed-48/pursuit-guard/releases/latest/download/PursuitGuard.apk)** · [All releases](https://github.com/rashed-48/pursuit-guard/releases)

Installation guide in Bangla and English: **[docs/INSTALL_BN.md](docs/INSTALL_BN.md)**. No computer needed: the app opens a step-by-step setup wizard. The PC/ADB steps further down are optional extras.

## What it does

| Trigger | What happens |
|---|---|
| **Someone else's SIM is inserted** | SMS alert sent *from the new SIM*, so the sender number your family sees is the thief's number. Then location every 15 min, and silent lost mode (face photos). |
| **Wrong PIN** | Front-camera photo from the 2nd attempt (1st in lost mode); SMS alert after 3. |
| **Forced restart** (side + volume down) | Detected at the next boot; if nobody unlocks within 2 min, alert with last known and approximate location. |
| **Shutdown while locked / battery at 5 %** | One last message with the location. |
| **SIM removed for 10+ min** | Telegram alert over Wi-Fi. |
| **Location switched off** | Switched back on with *Extra protection*; otherwise a persistent "location is off" warning with a one-tap fix. |

### Remote commands
Send by SMS from **any** phone (`<code> COMMAND`) or to your Telegram bot (`/command`):

| Command | Effect |
|---|---|
| `LOCATE` | Reply with location (GPS, else Wi-Fi/tower lookup, else offline tower map, plus last known) |
| `LOCK` | Locks the screen at once (a thief holding it unlocked needs the PIN again). `LOST` also locks it |
| `RING` | 60 s alarm at full volume, even on silent |
| `TRACK 10` | Location every 10 min (12 times); `STOP` ends it |
| `LOST` | Lost mode: 30 s spoken message + flashlight + vibration, battery saver on, a "this phone is lost - call ..." screen every time someone wakes the phone, face photos by SMS and Telegram |
| `FOUND` | Ends lost mode |
| `REPORT` | Evidence pack PDF (IMEI, timeline, locations, foreign SIMs, photos) sent to Telegram |
| `STATUS` | One-line status |

### Location, in every condition
1. **LIVE**: GPS (works without internet), or Google's Wi-Fi location.
2. **APPROX (online)**: nearby Wi-Fi routers + tower via the Unwired Labs LocationAPI.
3. **APPROX (offline)**: a built-in map of Bangladesh's mobile towers (OpenCelliD), no GPS and no internet needed.
4. **LAST KNOWN**: saved every ~5 min, survives restarts.
5. Raw tower and Wi-Fi IDs for the operator or police.

### Photo by SMS, without mobile data
The face is cropped, converted to grey-scale, auto-contrasted and compressed to a ~1-3.6 KB WebP, then sent as `data:image/webp;base64,...` text (about 9-32 joined SMS parts). Paste it into Chrome's address bar, or into [`tools/photo-decoder.html`](tools/photo-decoder.html), to see the face.

## How it is built

No Gradle and no third-party libraries: plain Java against `android.jar`, built by [`build.ps1`](build.ps1) (aapt2 → javac → d8 → zipalign → apksigner).

| Part | Files |
|---|---|
| Always-on foreground service: shutdown / battery / screen / location-mode / airplane receivers, Telegram listener | `GuardService`, `TelegramPoller` |
| In-process task runner (no per-task JobScheduler jobs: Android caps an app at 150) | `Work`, `Jobs`, `GuardJobService` |
| SMS outbox with delivery confirmation, signal check and exponential back-off | `SmsQueue`, `SmsSentReceiver` |
| Telegram outbox + Bot API client that still works where an ISP blocks `api.telegram.org`'s usual address (connects to Telegram's other front with SNI + certificate check for `api.telegram.org`) | `Telegram`, `TgHttp` |
| SIM watcher, commands, lost mode, spoken message | `SimWatcher`, `Commands`, `SmsCommandReceiver`, `LostMode`, `Voice` |
| Intruder photo over the lock screen (full-screen intent → `showWhenLocked` activity → Camera2) | `Intruder`, `CaptureActivity` |
| Location sources | `Reporter`, `GeoLookup`, `CellDb`, [`tools/build_celldb.py`](tools/build_celldb.py) |
| Evidence log + PDF | `Evidence`, `EvidencePdf` |
| Wrong-PIN detection, uninstall protection | `AdminReceiver` (device admin) |
| **Extra protection without a PC**: the app grants itself `WRITE_SECURE_SETTINGS` through the phone's own Wireless debugging. A small adb client: mDNS discovery limited to this phone, pairing protocol v1 (TLS + SPAKE2 over edwards25519 + AES-GCM), then `STLS` and one `shell:` command. Guided by heads-up notifications that track progress (Developer options, Wireless debugging, pairing window) and deep-link to the Wireless debugging page; the code is typed in the notification because Android closes the pairing window if any app screen comes on top, and Settings hides overlays there. | `SelfGrant`, `AdbWireless`, `Spake2`, `AdbKeys`, `SelfGrantReceiver` |
| Setup wizard (Bangla + English), update check, location-off warning | `SetupActivity`, `Arming`, `UpdateCheck`, `LocationWarning` |
| Works before the first unlock after a restart | direct-boot-aware components, device-protected storage |

Also in this repo: [`registry/stolen-imei-registry.html`](registry/stolen-imei-registry.html), a small shared stolen-IMEI register page (IMEI Luhn check, owner listings with GD number), made to run as a claude.ai artifact with a shared database.

## Build

1. **JDK 17+** and **Python 3** on PATH.
2. **Android SDK** in `../android-sdk` next to this folder: download the [command-line tools](https://developer.android.com/studio#command-line-tools-only), then
   ```powershell
   android.exe --sdk="..\android-sdk" sdk install platforms/android-36 build-tools/36.0.0
   ```
3. **Location token (optional, recommended)**: create a free [OpenCelliD](https://opencellid.org) account and put the access token in `celldata/token.txt`. The same token works for the Unwired Labs lookup. Then download the tower data:
   ```powershell
   .\tools\update-celldb.ps1
   ```
   Without a token the app still works, just without the tower map and the online Wi-Fi lookup.
4. Build:
   ```powershell
   .\build.ps1 -VersionCode 40 -VersionName 4.0           # for your own phone (uses your token)
   .\build.ps1 -VersionCode 40 -VersionName 4.0 -Public   # for public download: no token, copy in release\
   ```
   The first build creates a signing key in `keys/`. **Back it up privately**: updates must be signed with the same key.

## Optional: extra setup over USB (for developers)

Ordinary users only need the in-app wizard, including its optional **Extra protection** step, which grants `WRITE_SECURE_SETTINGS` on the phone itself via Wireless debugging. That permission lets the app switch location back on, turn on battery saver in lost mode, and raise Android's SMS limit (larger, more frequent photo SMS). Without it, photo SMS stay small (~9 parts) and at most one per 20 minutes. The same can be done over USB:

```powershell
$pkg = "org.pursuit.guard"
adb install -r -g PursuitGuard.apk
adb shell pm grant $pkg android.permission.ACCESS_BACKGROUND_LOCATION
adb shell pm grant $pkg android.permission.WRITE_SECURE_SETTINGS   # battery saver + switching location back on
adb shell appops set $pkg USE_FULL_SCREEN_INTENT allow              # photo over the lock screen
adb shell dpm set-active-admin "$pkg/.AdminReceiver"                # wrong-PIN alerts, uninstall protection
adb shell cmd deviceidle whitelist +$pkg                             # never put to sleep
adb shell settings put global sms_outgoing_check_max_count 300      # photo SMS are long
```

In the app: enter trusted numbers, a secret code (letters + digits), the number to show when lost, your IMEIs; tap **Save and ARM**. For Telegram, create a bot with @BotFather, press Start in it, paste the token and tap **Link Telegram**. Then turn USB debugging off.

Also worth doing on the phone itself: Theft Detection Lock, Offline Device Lock, Remote Lock, Identity Check, a PIN instead of a pattern, hidden notification content on the lock screen, and (Samsung) "Lock network and security" plus authentication to power off.

## Limits

- Nothing works while the phone is **off or the battery is dead**; only a separate Bluetooth tracker tag helps there.
- A **factory reset or reflash** removes the app; Google/Samsung reactivation lock and IMEI blocking (BTRC NEIR) take over.
- **Force-stopping** the app (Settings → Apps) turns protection off until the next boot or until the app is opened.
- A **SIM PIN** blocks SMS after a restart until it is entered; there is no app API to unlock it. Choose between SIM PIN (protects your OTPs) and no PIN (reports keep flowing).
- Photo-by-SMS is a small grey-scale face; the colour photo goes to Telegram.
- The offline tower map only knows towers recorded in OpenCelliD.
- Android only lets **sideloaded** apps use these SMS and background permissions; this app is not meant for the Play Store.

## Use responsibly

Install it only on **your own phone**. It reads SMS commands, tracks location and takes photos. Putting it on someone else's device without their consent is illegal in most countries. The app always has a visible launcher icon and its own settings screen.

## Credits

- Tower data: [OpenCelliD](https://opencellid.org), licensed CC BY-SA 4.0 (downloaded by each user, not included here).
- Wi-Fi/tower lookup: [Unwired Labs LocationAPI](https://unwiredlabs.com).
- Telegram Bot API.

## License

[MIT](LICENSE)
