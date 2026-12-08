<div align="center">

<img src="docs/logo.png" alt="AD SKIPPER logo" width="132" height="132">

# AD SKIPPER

### The Android ad skipper that learns, not guesses.

[![Platform](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)](#)
[![Kotlin](https://img.shields.io/badge/Kotlin-100%25-7F52FF?logo=kotlin&logoColor=white)](#)
[![Version](https://img.shields.io/badge/version-2.0-FF3B30)](#)
[![No Internet](https://img.shields.io/badge/Internet-permission%20not%20requested-34C759)](#privacy)

AD SKIPPER watches the apps you already use, finds **Skip**, **Ad**, and **Sponsored** controls on screen,
and taps them for you. It learns from your reviews, stays on your phone, and never sends data anywhere.

</div>

---

## Download

[![Download latest](https://img.shields.io/badge/Download-Latest%20Version%20%E2%86%92-FF3B30?style=for-the-badge&logo=github)](#released-versions)

All builds are signed APKs you can install directly (enable "Install unknown apps" for your browser/file manager).

### Released versions

| Version | Date | Download | Notes |
|:--|:--|:--|:--|
| **v2.0.0** | 2026-12-08 | [AD-SKIPPER-2.0-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v2.0.0/AD-SKIPPER-2.0-stable.apk) | First public release |
| v1.9.0 | 2026-12-08 | [AD-SKIPPER-1.9-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v1.9.0/AD-SKIPPER-1.9-stable.apk) | Previous stable |
| v1.4.0 | 2026-12-05 | [AD-SKIPPER-1.4-stable.apk](https://github.com/SushantAthavale/AD-SKIPPER/releases/download/v1.4.0/AD-SKIPPER-1.4-stable.apk) | Earlier stable |

See all releases on the [Releases page](https://github.com/SushantAthavale/AD-SKIPPER/releases).

---

## Why AD SKIPPER

| | |
|---|---|
| **Generic, not per-app** | One engine works across every app — no hardcoded app list, no per-app switches. |
| **Learns from you** | Label a skip in *Review & Train* once; the learned view IDs and labels are reused automatically. |
| **100% local** | No INTERNET permission. No accounts, analytics, telemetry, or cloud. |
| **Respects your control** | Master switch, snooze (5m / 15m / 1h), and standby when a security warning is detected. |
| **Transparent** | Every skip is counted, listed, and available to review or correct. |

## Features

<table>
<tr>
<td width="50%">

### Core
- Automatic skip-button detection
- Learned view IDs + text labels per app
- Master enable / disable
- Snooze 5m · 15m · 1h with auto-resume
- Milestone tracking and history
- Per-app skip breakdown

</td>
<td width="50%">

### Quality of life
- Daily / update launch splash
- Shareable stats card (image export)
- Security stand-down with alert notification
- Review & Train labeling loop
- Lightweight status notification
- Dark, high-contrast UI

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
                              └──── │ Review&Train │ ◄───┘
                                    │   feedback   │
                                    └──────────────┘
```

1. Enable **AD SKIPPER** in Android Accessibility settings.
2. Use your apps normally.
3. When a skip control appears, it is detected by view ID, learned label, or generic Skip-text matching.
4. Review what happened in **Review & Train**; correct labels improve future detection.

## Install

1. Build with Android Studio, or install a release APK.
2. Open the app and follow onboarding to enable Accessibility.
3. Press **Enabled** on the Home screen. Done.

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
| Beta APK | `app/build/outputs/apk/beta/debug/app-beta-debug.apk` |

**Requirements:** JDK 17, Android SDK 34, minSdk 24.

## Beta

The `beta` flavor installs side-by-side (`com.example.ytskipper.beta`), uses separate settings,
and is intended for testing new detection behavior.

## Privacy

- No `INTERNET` permission — the app physically cannot transmit data.
- Screen content is processed on-device and not stored.
- Counts and settings live in local app storage only.
- Screenshots of the app are blocked (`FLAG_SECURE`).

See [`SECURITY.md`](SECURITY.md) for details.

## Project structure

```text
app/src/main/
├── java/com/example/ytskipper/
│   ├── MainActivity.kt     # UI, Review & Train, stats
│   ├── SkipService.kt      # Accessibility service + detection
│   ├── Prefs.kt            # Local storage, learning
│   ├── InstaAds.kt         # Reels ad handler
│   ├── Milestones.kt       # Milestone notifications
│   ├── ShareCard.kt        # Stats image export
│   └── Beta.kt             # Beta program helpers
└── res/
    ├── layout/             # Home, Train, Settings, Updates
    ├── drawable/           # Icons and brand assets
    └── xml/                # Accessibility config, FileProvider
```

---

<div align="center">

**AD SKIPPER** · Built with Kotlin · Runs entirely on your device

</div>
