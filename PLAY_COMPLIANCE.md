# Policy & compliance notes (local only — not submitted or deployed)

This file records what AD SKIPPER does for legitimate security/privacy compliance. It is not a
store submission and nothing here publishes or deploys the app.

## App behavior

- **Core function:** uses Android `AccessibilityService` to find and tap Skip buttons in user-selected
  apps, swipe ads in optional Instagram / WhatsApp Status modes, and read on-screen warning phrases
  to pause itself.
- **Payment and banking apps:** always idle, matched by package name and app label; no screen
  reading and no taps. Pause, Enabled off, and the Quick Settings tile fully disable the
  Accessibility service component (`disableSelf()` + component disabled). AD SKIPPER does not hide
  from payment-app checks or bypass them.
- **No internet:** `INTERNET` permission is removed in the manifest. No analytics, ads, accounts,
  tracking, or screen overlays.
- **Local data only:** settings, counters, app list, learned labels/IDs, and optional debug scan in
  app-private storage. `allowBackup=false`, screenshots blocked with `FLAG_SECURE`.
- **User control:** Enabled switch, Home Pause/Resume, snooze, and Quick Settings tile. Disabling
  Accessibility fully stops the service.

## In-app disclosure

Settings → Privacy → **How Accessibility is used** explains:

1. What the Accessibility service does and does not read.
2. Payment/bank app exclusion.
3. No internet or tracking.
4. How to fully turn the service off.
5. That Google Pay / bank apps may still refuse sideloaded Accessibility apps; this cannot be
   bypassed, and users should pause/restart or use another UPI app.

`SECURITY.md` and the README Privacy section contain matching details.

## Google Play / store policy notes

- The app is local and sideloadable; **not published or uploaded** to any store.
- Any future store listing would need its own review under current Google Play Accessibility API
  and automation policies. Approval is not guaranteed for an ad-skipping Accessibility service.
- Google Play App Signing / a verified store install would be required for a “verified” app; a
  sideloaded APK stays unverified.
- If a privacy policy URL is ever required, it must be hosted separately and accurately describe
  the local-only data handling above.
- Do not add package hiding, detector evasion, fake verification, or Play Integrity spoofing.

## Not done (deliberately)

- No store upload, release deployment, signing key change, or website publishing.
- No attempt to bypass Google Pay’s unverified-app or sideloading security checks.
- No extra permissions or background tricks to stay enabled in payment apps.

## Before any future submission (not started)

- Finalize release signing and Play App Signing setup.
- Host a privacy policy and complete the Data Safety form (no data collected/shared).
- Prepare store listing, content rating, and Accessibility disclosure screenshots.
- Test the release APK on real devices, including payment/bank apps.
- Confirm current Google Play Accessibility API requirements.
