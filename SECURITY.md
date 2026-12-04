# Security design

- No internet: INTERNET permission is explicitly removed. The app cannot send anything anywhere.
- Apps you choose: the service only acts on packages you add to the list (YouTube by default). The
  code re-checks the package of the event, the window and the button before every tap, and ignores
  every other app.
- Minimal data: it never reads, stores or logs screen text. It only compares a button label to "Skip".
  The only stored data is your settings, app list, counter and training labels, in app-private storage.
- Safety brake: max 8 taps per minute, label length limit, limited parent-walk when finding the button.
- Settings lock: opening the app asks for your phone PIN / pattern / fingerprint (can be turned off).
- Screen privacy: FLAG_SECURE blocks screenshots and the recent-apps thumbnail of this app.
- No backups: allowBackup=false, so settings are not copied to cloud backups.
- Release builds: code shrinking/obfuscation on, and all logging stripped.

Tips: only install the APK you built yourself; sign release builds with your own keystore;
keep Android and your apps updated.
