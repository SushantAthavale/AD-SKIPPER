# AD SKIPPER — Manual Testing Guide

This guide is for testing the current build of AD SKIPPER (`com.example.ytskipper`, version **1.4**).
It describes what the app actually does today and how to verify each part by hand.

- **Platform:** Android 7.0 (API 24) or newer. Built and verified on an API 35 emulator.
- **Network:** none. The app has no `INTERNET` permission and never sends data anywhere.
- **What is tested:** the app's behaviour on a device. There is no remote report pipeline,
  no tester codes and no server — everything below happens on the phone.

---

## 1. Build and install

The project ships **two flavours of the same code**:

| Flavour | App label | applicationId | Version | Use |
|---|---|---|---|---|
| `stable` | **AD SKIPPER** | `com.example.ytskipper` | `1.4` | Your main app |
| `beta` | **AD SKIPPER BETA** | `com.example.ytskipper.beta` | `1.4-beta` | Build to hand to testers |

They install side by side with **separate settings and data** (different packages). Building the
beta flavour does not affect your main app.

From the project folder (`YouTubeSkipper`):

```bash
# main app
gradlew.bat :app:assembleStableDebug --console=plain -q

# tester build
gradlew.bat :app:assembleBetaDebug --console=plain -q
```

APKs:

- main: `app/build/outputs/apk/stable/debug/app-stable-debug.apk`
- beta: `app/build/outputs/apk/beta/debug/app-beta-debug.apk`

Install with (use the package that already exists on the phone — they can both be installed):

```bash
adb install -r app/build/outputs/apk/beta/debug/app-beta-debug.apk
```

If you test on an emulator, use an image with **API 33 or newer** to cover the notification
permission flow, and also run one pass on a real phone if possible (see §8).

> **Screenshots will be black.** The app sets `FLAG_SECURE`, so use `adb shell uiautomator dump`
> to inspect the UI instead of screenshots (see §5).

> **Beta vs main in the accessibility list:** the beta build registers as **AD SKIPPER BETA**
> too, so testers cannot confuse it with the main app. Enable only the one you intend to test.

> **Beta UI:** the beta build shows **only the Home page** (no bottom bar). After setup it asks
> for an access code; testers cannot pass the code screen without a valid code from you.

---

## 2. Start from a clean state

```bash
adb shell pm clear com.example.ytskipper
adb shell am start -n com.example.ytskipper/.MainActivity
```

### First-run checklist

1. **Splash** — the chevron logo animates, then fades out after ~4.6 s.
2. **Onboarding step 1 — "Skip ads. Instantly."** — label `STEP 1 OF 4`, a red pill dot,
   big title, short description, red **Get started** button and a **Skip setup** text button.
3. **Step 2 — "What should we call you?"** — outlined **Username** field, button **Continue**
   (secondary **Skip**). A typed name is saved and shown as a greeting later.
4. **Step 3 — "One permission to go"** — button **Enable access** opens Android's
   Accessibility settings and moves to step 4 (secondary **Skip**).
5. **Step 4 — "Choose your apps"** — button **Choose apps** closes the guide and opens the
   **Apps** page (secondary **Done**).
   *Beta build:* the last step reads "You're ready", the button is **Start skipping**, and the
   guide is followed by the **code screen** (see §6).
6. **Notification permission** — on API 33+ the system dialog appears on first launch.
   Allow or deny; either way the app must keep working. Denying can be changed later in
   **Settings → Security → Allow notifications**.
7. Reopen the app: the splash plays again but the onboarding does **not** reappear, and the
   greeting shows the saved name ("Welcome back, <name>"). The beta build also skips the code
   screen once a valid code was accepted.

---

## 3. Test matrix

Tick each item on your device. Expected results are exact strings where possible.

### 3.1 Home page

| Check | Expected |
|---|---|
| Greeting | "Welcome back, <name>" (or plain welcome when no name was set) |
| Header | "AD SKIPPER" title with chevron badge |
| Hero card | "ADS SKIPPED", big number, "this week - private by design" |
| Counter animation | Opening the Home tab replays a count-up from 0 to the current value (~0.9 s) |
| Chart | "Activity", "Skips over the last 24 hours", bars grow from the baseline when the page opens |
| Accuracy row | "Agent accuracy" shows "-" when nothing is labelled, otherwise a percentage |
| Week label | "<n> skips this week · resets Sunday 12:00 AM" |
| Milestone timeline | Four rows: 10 / 50 / 100 / 500 ads skipped |
| Reached rows | Red dot with ✓, bold title, "Unlocked <day>, <date> · <time>" |
| Locked rows | Gray ring dot, muted title, "<n> more to go" |
| Footer | "No internet permission - only apps you choose / Nothing stored but your settings" |

### 3.2 Milestones and the weekly cycle

Milestone steps are **10, 50, 100, 500 skips** and count **per week**.

| Check | Expected |
|---|---|
| Progress | Every skip increments this week's count; the timeline updates on the Home page |
| Unlock | Reaching a step marks its row as unlocked and adds an entry to milestone history |
| No duplicates | Reaching a step again later does not re-add history entries for the same step in the same week |
| Weekly reset | Progress and rows reset at **Sunday 00:00** local time. After the rollover the label shows "0 skips this week" and the first skip restarts at 1 |
| History | **Train → Milestone history** shows This week / This month / This year counts and "Last unlocked: <step> ads · <date> · <time>" |
| Empty history | Before any milestone: "No milestones yet — hit 10 skips this week to start your streak." |

To test the rollover without waiting a week, set `week_start` in the prefs to more than
7 days ago (see §5.2) and trigger one skip; the count must restart at 1 and the stored
`week_start` must move to the most recent Sunday.

### 3.3 Milestone notification

| Check | Expected |
|---|---|
| Trigger | A notification fires exactly when a step is hit (10, 50, 100, 500), once per step |
| Channel | Channel name **Milestones** (importance 3, default) |
| Title | "<n> ads skipped" |
| Text | 10: "First 10 ads skipped. The agent has your back." · 50: "50 ads skipped. Halfway to a hundred." · 100: "100 ads skipped. You just bought back an hour of your life." · 500: "500 ads skipped. Legendary. The skip button fears you." |
| Privacy | Content is hidden on the lock screen (`VISIBILITY_SECRET`) — no milestone details visible there |
| Tapping it | Opens the app |
| Permission off | **Settings → Security** row "Secure notifications — Off - nothing can be shown", "Allow notifications" button visible |
| First tap on that button | System permission dialog |
| After the dialog was permanently denied | Button opens the app's system notification settings page instead |
| Permission on | Row reads "Milestone nudges only - hidden on lock screen", button hidden |

### 3.4 Congratulations window

| Check | Expected |
|---|---|
| When | After a milestone is hit, the next time the app opens (after the splash) |
| Animation | Card slides and fades in; logo pops with overshoot; number counts up to the step |
| Label | "MILESTONE UNLOCKED" in red |
| Count | The milestone number |
| Title | "<n> ads skipped this week" |
| Name | "Nice work, <name>." (falls back to "friend") |
| Message | "Your agent is getting sharper. Give it a quick test so it stays that way." |
| Agent analysis | "Agent analysis: peak hour HH:00 · <n>% accuracy · <n> button patterns learned" ("untested" / "no pattern yet" when data is missing) |
| Primary button | **Test accuracy now** closes the window and opens the Train page |
| Secondary button | **Later** closes the window only |
| No repeat | The window does not appear again after either button is tapped |
| Queue | If several milestones are hit, the latest one is shown |

### 3.5 Auto-skip behaviour

| Check | Expected |
|---|---|
| Accessibility off | Settings → Permissions shows "Off" in red; nothing is tapped |
| Accessibility on | Shows "On" in white; the service runs |
| Enabled switch | Turning it off stops skipping immediately |
| Delay slider | 0–2000 ms; "Delay before tap" value label matches the slider; default 300 ms |
| Lock switch | When on and the phone has a PIN/fingerprint, opening the app asks for it; wrong/back exits |
| Known buttons | A button pattern the app has learned is tapped quickly (about a quarter of the delay) with no jitter |
| Unknown buttons | Waits the configured delay while a countdown runs, then taps once |
| Other apps | No taps in apps outside the allowlist, and no taps when the allowlist entry is removed |
| Safety brake | Never more than 8 taps per minute |

### 3.6 Train page

| Check | Expected |
|---|---|
| Title | "Improve accuracy" and "Label what the skipper did so it gets more accurate" |
| Stats | "Accuracy" and "Samples" values update after every label |
| Empty state | With no recorded skips: "No skips recorded yet…" and the **Review skips** button is hidden |
| Review list | Rows like "<MM/dd HH:mm> · <app> · clicked/detected · <tag>", tag coloured green (correct), red (wrong), orange (missed) or gray (unlabelled) |
| Labelling | **Correct / Missed / Wrong** buttons close the dialog and change accuracy on both Home and Train immediately |
| Learning | Labelling adds or blocks the button pattern; blocked patterns are never tapped again |
| Milestone history card | "Milestone history", "Milestones unlocked over time", three columns THIS WEEK / THIS MONTH / THIS YEAR, plus the last-unlocked line |

### 3.7 Apps page

| Check | Expected |
|---|---|
| Header | "Apps" with "<n> app(s)" counter and "Skip ads in these apps" |
| Rows | One toggle per allowed app; YouTube is included by default |
| Remove | Turning an app off stops the service acting in it immediately |
| "+ Add app" | Opens the installed-app picker; adding an app makes it appear in the list |
| Empty list | With no apps allowed, nothing is tapped |

### 3.8 Settings page

| Check | Expected |
|---|---|
| Order | Enabled → Delay → Lock → Permissions → Security → Reset counter → Updates |
| Reset counter | Clears the Home counter and the 24-hour chart. Milestone progress and history are **not** cleared (current behaviour) |
| Updates | Version shown as "v1.4"; **Get latest version** opens the download page, or shows a toast if no browser can open it |
| Footer | "Build By - SUSHANT ATHAVALE" |
| No username card | There is no username section in Settings (the name is collected during onboarding only) |

### 3.9 Security card

Status reads "All N active" when every check passes.

| Check row | Expected detail |
|---|---|
| No internet access | "The app cannot send data anywhere" |
| No dangerous permissions | "Only notifications - nothing else" |
| Data stays on this device | "Private storage - no cloud backup" |
| Secure notifications | Granted: "Milestone nudges only - hidden on lock screen"; denied: "Off - nothing can be shown" |
| Screenshots blocked | "Screen capture & recents preview disabled" |
| Tapjacking protected | "Overlays cannot hijack your taps" |
| Only apps you add | "Reads only the apps you choose" |

---

## 4. Quick smoke test (~10 minutes)

1. `pm clear`, launch, finish onboarding, grant accessibility and notifications.
2. Seed a few skips (§5.2), open Home: counter animates, chart grows, timeline shows progress.
3. Open Train: history counters and the last-unlocked line match the seed.
4. Set `week_count` one below a step, add a skip: timeline unlocks, notification fires, and after
   reopening the app the congrats window appears once.
5. Open Settings: all Security rows pass; no username section.
6. Relaunch: no onboarding, no congrats repeat, greeting kept.

---

## 5. Testing without real ads

Real YouTube ads are not reproducible on demand, so seed the app's state instead.

> All commands below use `com.example.ytskipper` (the main app). For the beta build,
> replace it with `com.example.ytskipper.beta`.

### 5.1 Read the app state

```bash
adb shell run-as com.example.ytskipper cat shared_prefs/prefs.xml
```

Keys that matter: `count`, `week_count`, `week_start` (epoch millis of the current Sunday 00:00),
`lifetime`, `milestones` (encoded `timestamp:step` pairs), `pending_milestone`, `onboarded`,
`user_id`, `lock`, `delay`, `timestamps` (skip log used by the chart), `train_events`, `apps`.

### 5.2 Seed the state

```xml
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="onboarded" value="true" />
    <boolean name="lock" value="false" />
    <string name="user_id">Tester</string>
    <int name="count" value="6" />
    <int name="week_count" value="9" />
    <long name="week_start" value="0" />   <!-- replace with the current Sunday 00:00 in millis -->
    <int name="pending_milestone" value="0" />
</map>
```

```bash
adb shell pm clear com.example.ytskipper
adb shell run-as com.example.ytskipper mkdir -p shared_prefs
adb push prefs_seed.xml /data/local/tmp/prefs_seed.xml
adb shell run-as com.example.ytskipper cp /data/local/tmp/prefs_seed.xml shared_prefs/prefs.xml
adb shell am start -n com.example.ytskipper/.MainActivity
```

Useful extras:

```bash
# grant the notification permission without the dialog
adb shell pm grant com.example.ytskipper android.permission.POST_NOTIFICATIONS

# set pending_milestone to make the congrats window appear on the next open
# set week_count to test timeline states; set week_start >7 days old to test the reset
```

### 5.3 Verify UI without screenshots

```bash
adb shell rm -f /sdcard/ui.xml
adb shell uiautomator dump /sdcard/ui.xml
adb shell cat /sdcard/ui.xml
```

Notes:

- Always delete the old dump first — a stale file will lie to you.
- Pages that are not selected are `GONE` and do not appear in the dump.
- A `null root node` error can happen while the splash or an animation is running; wait and retry.
- Some text is XML-escaped; search for a distinctive substring instead of the full string.

### 5.4 Watch animations

The counter (0.9 s), chart bars and congrats card finish quickly. To sample them in a dump,
slow all animations down first and restore afterwards:

```bash
adb shell settings put global animator_duration_scale 5
# ... run the check ...
adb shell settings put global animator_duration_scale 1
```

---

## 6. Beta programme (codes + reports)

The beta build is gated by a code you generate in the stable app. All data still moves
**offline** — a code one way, a pasted report the other way. No server, no internet.

### 6.1 Codes (owner side)

The main app does **not** ship a code generator. Beta access codes are issued outside the app
in the form `AS-XXXX-XXXX` (uppercase, no I/O/0/1; the last character is a checksum letter).
The beta build validates the format and checksum offline — it never contacts a server — so any
correctly formed code unlocks it. Keep the list of codes you handed out; the code is also the
tester ID in reports.

### 6.2 Enter the code (beta)

1. After the beta onboarding finishes, the **Enter your code** screen appears (also after
   relaunch until a valid code is accepted).
2. Typing an invalid or mistyped code shows "That code isn't valid. Check it and try again."
3. A valid code is accepted once and stored; the screen never reappears. The beta app then
   shows **Home only** — no bottom bar, no Apps/Train/Settings.

### 6.3 Send a report back (beta → stable)

1. On the beta Home page tap **Share my activity with the creator**.
2. The dialog shows a one-line report, e.g.
   `ADSK1|AS-5M73-PZU8|7|2|2|1|com.google.android.youtube=skip_ad_button,ytp-ad-skip-button`
   (`skips|events|labels|correct|package=learned ids`).
3. Tap **Share** to send it through any messenger, or **Copy** and paste it to you.

### 6.4 Add the report (stable)

1. Stable app → **Train → Beta testers**, paste the report into **Paste a beta report**.
2. Tap **Add report**. The list entry updates to e.g.
   `AS-5M73-PZU8  7 skips · 50% accurate · synced Dec 6` and the summary line totals all
   testers ("1 of 1 testers reporting · 7 ads skipped · 50% accuracy").
3. Learned view IDs from the report are merged into the stable app's learned list, so the
   stable agent benefits from beta training (capped at 50 IDs per package).

Malformed reports are rejected with "That report isn't valid" and change nothing. Re-applying
a report for the same code replaces that tester's numbers.

---

## 7. Message to send to testers

> Thanks for testing AD SKIPPER!
> 1. Install the APK and open it.
> 2. Follow the short setup: enter a name, allow Accessibility.
> 3. Enter the beta code I send you (one time only).
> 4. Use YouTube as usual — ads are skipped automatically.
> 5. Open the app any time to see your skips this week.
> 6. Tap **Share my activity with the creator** and send me the text — it helps train the app.
> 7. Tell me anything that looks wrong (wrong taps, misses, crashes).
>
> The app has no internet permission: nothing on your phone is sent anywhere automatically.

---

## 8. Current limitations (do not report as bugs)

- **Reports are manual.** Beta codes and activity reports move as text you copy between the two apps; there is no server and no automatic upload.
- **Weekly cycles.** Milestone counts reset every Sunday 00:00 (local time); "this week" is
  Sunday-based.
- **Reset counter is partial.** It clears the Home counter and chart only; milestone progress
  and history stay.
- **Approximate accuracy.** Only Skip buttons the service could see are counted; ads without a
  Skip button are not included.
- **Lock-screen notifications are empty by design** (secret visibility).
- **Lock screen app-opening uses your device credential**, not an app password.
- **Default download URL is a placeholder** until a real release page exists.
- Verified on an emulator only — a real-device pass is still recommended, especially on
  phones with aggressive battery savers that stop accessibility services.

---

## 9. Test on more than one Android version

| Target | Why |
|---|---|
| API 33+ (Android 13+) | Runtime notification permission, notification settings fallback |
| API 30–32 (Android 11–12) | Notifications post without a runtime permission |
| API 24–29 (Android 7–10) | Oldest supported range; accessibility settings differ |
| A phone with a PIN/fingerprint | Lock switch flow |
| A phone with aggressive battery management | Whether the service stays alive |

---

## 10. Troubleshooting

| Problem | Fix |
|---|---|
| Status says "Off" | Enable AD SKIPPER in Accessibility settings |
| Nothing is skipped | Check the Enabled switch, the delay, and that YouTube is allowed in Apps |
| Stops after a while | Some phones kill accessibility services to save battery — whitelist the app |
| No milestone notification | Notification permission off, or the milestone was already hit this week |
| Congrats window does not appear | `pending_milestone` is 0 (already shown/dismissed), or onboarding was still open |
| Live data is missing | Confirm the app writes prefs after a real skip; a seeded file is only read once |

---

## 11. Before sharing a build

- Bump `versionName` in `app/build.gradle.kts` and confirm it matches the Updates card.
- Keep `INTERNET` removed and leave `POST_NOTIFICATIONS` as the only runtime permission.
- Sign release builds with your own keystore; keep the keystore and passwords private.
- Re-read `SECURITY.md` and Google's current Accessibility Service policy before publishing
  on Play.
