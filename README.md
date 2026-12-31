<div align="center">

<img src="docs/logo.png" alt="AD SKIPPER logo" width="132" height="132">

# AD SKIPPER

### The Android ad skipper that learns, not guesses.

[![Platform](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)](#)
[![Kotlin](https://img.shields.io/badge/Kotlin-100%25-7F52FF?logo=kotlin&logoColor=white)](#)
[![Version](https://img.shields.io/badge/version-2.5.0-FF3B30)](#)
[![No Internet](https://img.shields.io/badge/Internet-permission%20not%20requested-34C759)](#privacy)

AD SKIPPER watches the apps you already use, finds **Skip**, **Ad**, and **Sponsored** controls on screen,
and taps them for you. It trains itself from the skips it gets right, stays on your phone, and never sends data anywhere.

</div>

---

## Download

[![Download latest](https://img.shields.io/badge/Download-Latest%20Version%20%E2%86%92-FF3B30?style=for-the-badge&logo=github)](#released-versions)

All builds are signed APKs you can install directly (enable "Install unknown apps" for your browser/file manager).

### Released versions

| Version | Date | Download | Notes |
|:--|:--|:--|:--|
| **v2.5.0** | 2026-12-31 | [AD-SKIPPER-2.5.0-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v2.5.0/AD-SKIPPER-2.5.0-stable.apk) | Dynamic More ads modes, training confidence rings, Wrong tap undo action, AMOLED Blackout, update alert |
| **v2.4.0** | 2026-12-28 | [AD-SKIPPER-2.4.0-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v2.4.0/AD-SKIPPER-2.4.0-stable.apk) | Home widget and Quick Settings tile, X-close detection, per-app security alerts, animated backup/restore, Google Pay auto-pause |
| **v2.3.2** | 2026-12-21 | [AD-SKIPPER-2.3.2-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v2.3.2/AD-SKIPPER-2.3.2-stable.apk) | Pause-before-paying notification on bank/UPI open, plus opt-in Auto-pause in payment apps |
| **v2.3.1** | 2026-12-21 | [AD-SKIPPER-2.3.1-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v2.3.1/AD-SKIPPER-2.3.1-stable.apk) | "Payments blocked for safety" fix: Pause before paying button disables accessibility, then resumes |
| **v2.3.0** | 2026-12-19 | [AD-SKIPPER-2.3-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v2.3.0/AD-SKIPPER-2.3-stable.apk) | Faster, label-aware bank/UPI guard with Snooze, weekly update reminder |
| **v2.2.0** | 2026-12-13 | [AD-SKIPPER-2.2-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v2.2.0/AD-SKIPPER-2.2-stable.apk) | Countdown-aware tapping, cross-app label library, alert correction |
| **v2.1.0** | 2026-12-13 | [AD-SKIPPER-2.1-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v2.1.0/AD-SKIPPER-2.1-stable.apk) | Automatic training, Home pause/snooze, app search |
| v2.0.0 | 2026-12-08 | [AD-SKIPPER-2.0-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v2.0.0/AD-SKIPPER-2.0-stable.apk) | First public release |
| v1.9.0 | 2026-12-08 | [AD-SKIPPER-1.9-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v1.9.0/AD-SKIPPER-1.9-stable.apk) | Previous stable |
| v1.4.0 | 2026-12-05 | [AD-SKIPPER-1.4-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v1.4.0/AD-SKIPPER-1.4-stable.apk) | Earlier stable |

See all releases on the [Releases page](https://github.com/SushantAthavale/AD-SKIPPER/releases).

### Play Protect says "App blocked to protect your device"?

If Play Protect shows *"This app can request access to sensitive data. This can increase the risk of identity theft or financial fraud"*, Google is automatically blocking the install because AD SKIPPER was downloaded from a browser, chat app or file manager and declares an Accessibility service. This is a blanket rule for Accessibility, SMS and Notification-listener apps in select markets (including India), not a malware finding. The dialog has no "Install anyway" button.

Pick either workaround:

**Option A — install from a computer with ADB (keeps Play Protect scanning on)**
1. Connect the phone with USB debugging enabled.
2. Run `adb install -r AD-SKIPPER-2.4.0-stable.apk` (use the downloaded file name).
3. On the phone: **Settings → Apps → AD SKIPPER → three dots → Allow restricted settings**, then enable Accessibility.

**Option B — on the phone, scanning temporarily off**
1. Open **Play Store → profile → Play Protect → gear**.
2. Turn off **Scan apps with Play Protect**.
3. Open the downloaded APK and install it.
4. **Settings → Apps → AD SKIPPER → three dots → Allow restricted settings**, then enable Accessibility.
5. Turn scanning back on if you like. If Play Protect then blocks or removes AD SKIPPER, use Option A.

### Accessibility switch is greyed out or install says "restricted"?

Sideloaded apps need restricted settings allowed before Accessibility can be switched on:

1. Open **Settings → Apps → AD SKIPPER**.
2. Tap the **three dots** (top right) → **Allow restricted settings**.
3. Open AD SKIPPER and enable Accessibility when asked.

If the app still shows "app not installed", uninstall any older copy first, then retry.

### Bank / UPI apps warn about accessibility?

Banking and payment apps block or warn about *any* app using Accessibility, even ones
that just tap "Skip" on ads. AD SKIPPER handles this itself:

- It **goes idle automatically** in bank, UPI, wallet, and payment apps — matched by package name *and* app label (e.g. "Google Pay", "Amazon Pay"), cached for instant detection — and never reads or taps anything there.
- The status notification says *"Standing by · <App> open"* with **Snooze 1h / Snooze 4h** actions (and **End snooze**) if the notice is noisy; it still stays idle while snoozed.
- Note: notification shade, framework dialogs, and keyboards never drop the guard while a bank app is foreground.
- You can turn this off in **Settings → Pause in banking apps**.
- Turning off **Enabled** (Settings) or **Pause** (Home) fully disables Accessibility. Many bank/UPI apps then work immediately; Google Pay may still need one phone restart because it blocks sideloaded accessibility apps. Add the **AD SKIPPER Quick Settings tile** to pause in one tap; tap it again to reopen Accessibility settings and resume.
- **Automatic (default):** **Settings → Auto-pause in payment apps** is on by default and turns Accessibility fully off as soon as a bank or UPI app opens. Google Pay is then reopened fresh so its accessibility check runs after the pause. Pay, then tap the "AD SKIPPER paused for payments" notification to re-enable Accessibility (always manual; Android does not let an app re-enable its own service).
- **Manual prompt:** turn auto-pause off and opening a bank or UPI app posts a *"<App> open · pause before paying?"* notification. Tap **Pause skipping** before paying; the paused notification takes you back to Accessibility to switch AD SKIPPER on after paying.
- **Google Pay says "Payments blocked for safety" or "unverified accessibility apps"?** Use **Settings → Payments blocked? Pause before paying** (or the prompt/auto-pause above). If Google Pay was already open, close it from recents and tap **Open Google Pay** on the paused notification so it launches fresh with Accessibility off. Pausing removes AD SKIPPER from accessibility, but Google's sideloaded-app policy can still block until you restart the phone once while Accessibility stays off; pay before re-enabling Accessibility. That policy cannot be bypassed; use your bank's UPI app if it persists.

If a bank app still refuses, switch AD SKIPPER off in **Settings → Accessibility** while
using that app; skipping resumes when you turn it back on.


---

## Why AD SKIPPER

| | |
|---|---|
| **Self-training, not per-app** | One engine works across every app — no hardcoded app list. Successful skips teach it the view IDs and labels it should reuse. |
| **Learns without setup** | No review screens to fill. Report a missed or wrong skip and it adjusts in the background. |
| **100% local** | No INTERNET permission. No accounts, analytics, telemetry, or cloud. |
| **Respects your control** | Pause, resume, and snooze (1 action) right on Home, plus standby when a security warning is detected. || **Transparent** | Every skip is counted, listed, and available to review or correct. |
| **Update reminder, still offline** | Optional weekly notification about newer releases; tapping it opens the download page in your browser — the app has no internet access. |

## Features

<table>
<tr>
<td width="50%">

### Core
- Automatic skip-button detection
- Countdown-aware tapping (waits for "Skip in N" to hit zero)
- Self-training view IDs + text labels per app
- Add any non-sensitive app and switch Off / Practice / Auto-skip per app
- Training confidence rings with live match scores
- Undo a wrong auto-skip from the status notification
- Cross-app label library shared between apps
- Pause / resume + snooze from Home
- Recent activity list + weekly recap
- Milestone tracking, notifications, and congratulations overlay
- Per-app skip breakdown
- App picker with search

</td>
<td width="50%">

### Quality of life
- Daily / update launch splash and What's new release dialog
- Shareable stats card (image export)
- Security stand-down with alert notification
- One-tap "Not a warning" alert correction
- Auto-idle in banking, UPI and wallet apps
- Built-in install & banking troubleshooting help
- "Missed ad" / "Wrong click" feedback
- Lightweight status notification
- Dark and Whiteout themes

</td>
</tr>
</table>

## How it works

```text
 ┌──────────────┐     ┌──────────────────┐     ┌───────────────────┐
 │ Accessibility│ ──► │ Detection engine │ ──► │ Tap / count skip  │
 │  service     │     │ ids + labels     │     │ + record sample   │
 └──────────────┘     └──────────────────┘     └───────────────────┘
                              ▲                          │
                              │     ┌──────────────┐     │
                              └──── │ Self-training│ ◄───┘
                                    │ + feedback   │
                                    └──────────────┘
```

1. Enable **AD SKIPPER** in Android Accessibility settings.
2. Use your apps normally.
3. When a skip control appears, it is detected by view ID, trained label, or generic Skip-text matching.
4. Every successful tap trains the agent for next time; use **Missed ad** / **Wrong click** on the Train tab to correct it.

## Install

1. Build with Android Studio, or install a release APK.
2. Open the app and follow onboarding to enable Accessibility.
3. That's it — the Home screen shows live status with **Pause** and **Snooze** controls.

> Accessibility is required: it is how the app reads the screen and performs taps. No other permission is used.

## Build from source

```bash
git clone https://github.com/SushantAthavale/AD-SKIPPER.git
cd AD-SKIPPER
gradlew.bat :app:assembleStableDebug
```

| Artifact | Path |
|---|---|
| Stable APK | `app/build/outputs/apk/stable/debug/app-stable-debug.apk` |
| Release APK | `app/build/outputs/apk/stable/release/app-stable-release.apk` |

**Requirements:** JDK 17, Android SDK 34, minSdk 24.

## Privacy

- No `INTERNET` permission — the app physically cannot transmit data.
- Screen content is processed on-device and not stored.
- Banking and payment apps are always idle; no screen reading or taps there.
- Counts and settings live in local app storage only.
- Screenshots of the app are blocked (`FLAG_SECURE`).
- Settings → Privacy → **How Accessibility is used** shows the full in-app disclosure.

See [`SECURITY.md`](SECURITY.md) for details and [`PLAY_COMPLIANCE.md`](PLAY_COMPLIANCE.md) for policy notes.

## Project structure

```text
app/src/main/
├── java/com/example/ytskipper/
│   ├── MainActivity.kt     # UI, Train tab, stats, onboarding
│   ├── SkipService.kt      # Accessibility service + detection
│   ├── Prefs.kt            # Local storage, training
│   ├── InstaAds.kt         # Reels ad handler
│   ├── WaAds.kt            # WhatsApp Status ad handler
│   ├── AdLearner.kt        # Per-app training engine
│   ├── Milestones.kt       # Milestone notifications
│   └── ShareCard.kt        # Stats image export
└── res/
    ├── layout/             # Home, Train, Settings, Updates
    ├── drawable/           # Icons and brand assets
    └── xml/                # Accessibility config, FileProvider
```

---

<div align="center">

**AD SKIPPER** · Built with Kotlin · Runs entirely on your device

</div>
