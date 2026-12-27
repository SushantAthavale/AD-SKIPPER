# Security design

- No internet: INTERNET permission is explicitly removed. The app cannot send anything anywhere.
- Apps you choose: the service only acts on packages you add to the list (YouTube by default), plus
  Instagram and WhatsApp Status. Auto-learning watches only the fixed list in `Config.LEARN_APPS`.
  The code re-checks the package before every tap, swipe or count, and ignores every other app.
- Minimal data: it never stores screen text. It compares short labels (Skip, Ad, Sponsored, Promoted)
  in memory. Stored data is only settings, app list, counters, a label word, a 4x6 grid cell, learned
  button IDs/labels and a last debug scan, in app-private storage.
- WhatsApp privacy: chats and replies are blocked by a visible text box. Message text is never
  inspected for security alerts, stored or sent. The debug scan saves only Ad labels and ad CTA names;
  no other text is stored.
- Safety brake scope: only apps you explicitly added for skipping are checked for a fixed list of
  accessibility-warning phrases. Ad-agent apps use their ad-only scanners; that text is never stored.
- Safety brake: max 8 taps or swipes per minute, short-label limits, a two-sighting confirmation and
  a re-check before every action.
- Settings lock: opening the app asks for your phone PIN / pattern / fingerprint (can be turned off).
- Screen privacy: FLAG_SECURE blocks screenshots and the recent-apps thumbnail of this app.
- No backups: allowBackup=false, so settings are not copied to cloud backups.
- Release builds: code shrinking/obfuscation on, and all logging stripped.
- Payment apps: banking and payment apps are always idle (package name and label match); no screen
  reading or taps. Pause / Enabled off / Quick Settings tile fully disables the Accessibility service
  component. AD SKIPPER never hides from or bypasses payment-app security checks.
- Accessibility disclosure: Settings > Privacy > "How Accessibility is used" explains the service,
  the data it reads, payment-app exclusions, and the limit that sideloaded apps may be blocked by
  Google Pay or bank apps.

Tips: only install the APK you built yourself; sign release builds with your own keystore;
keep Android and your apps updated.
