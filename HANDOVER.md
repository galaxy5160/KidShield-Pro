# KidShield-Pro — Project Handover Document

## 1. Repository & Paths
- **GitHub Repository:** `https://github.com/galaxy5160/KidShield-Pro` (branch: `main`, latest commit before handover: `9c50c81`)
- **Local Workspace Path:** `/data/user/0/ai.antigem/files/home/.gemini/antigravity-cli/scratch/KidShield`
- **Built APK Path:** `/data/user/0/ai.antigem/files/home/.gemini/antigravity-cli/scratch/KidShield-apk/app-debug.apk` (from GitHub Actions run `49404891366`)
- **Upstream Base:** Forked/extended from `Yousaf1204/KidShield` (MIT License)

## 2. Tech Stack & Configuration
- **Language / Build:** Java 11 source/target compatibility (`compileSdk = 35`, `targetSdk = 35`, `minSdk = 26`), Gradle Kotlin DSL (`app/build.gradle.kts`, `gradle/libs.versions.toml`)
- **Package Name / Application ID:** `com.yousafdev.KidShield` (single dual-mode APK: Role `parent` or `child` chosen at registration)
- **Backend:** Firebase Authentication (Email/Password) + Firebase Realtime Database (`kidshield-pro-3f0ab`, region `asia-southeast1`)
- **Maps:** OpenStreetMap via `org.osmdroid:osmdroid-android:6.1.20` (no Google Maps API key required)
- **Live Streaming:** WebRTC via `io.getstream:stream-webrtc-android:1.3.10` with Firebase RTDB signaling & Google STUN servers
- **CI/CD:** `.github/workflows/android-build.yml` builds `./gradlew assembleDebug` on JDK 17 using the `GOOGLE_SERVICES_JSON` GitHub Actions repository secret (do **not** commit `app/google-services.json` to git).

## 3. Implemented Architecture & Files

### Child-Side Services & Receivers
- `Services/MonitoringService.java` — Persistent foreground service (`location|dataSync`): syncs location + location history trail, battery/charging/network status, app usage (`UsageStatsManager`), call & SMS logs, installed apps; enforces blocked apps, daily screen time limits, per-app limits, scheduled downtime, remote lock, geofencing, VPN toggle, WebRTC stream trigger, and offline/airplane-mode lock (`NetworkCallback` + `ACTION_AIRPLANE_MODE_CHANGED` + optional Device Owner restrictions).
- `Services/AppAccessibilityService.java` — Broadcasts foreground package changes (`ACTION_FOREGROUND_APP`), blocks uninstall/force-stop/Device Admin deactivation attempts in Settings/PackageInstaller, and guards `com.android.systemui` Quick Settings & `com.android.settings` network/airplane-mode controls with Parent PIN (`PinLockActivity`).
- `Services/DnsFilterVpnService.java` — Local `VpnService` DNS filter (`10.0.0.2`), intercepts IPv4 UDP port 53 queries, enforces built-in adult/gambling list + custom `blocked_domains` / `allowed_domains` / `whitelistOnly`, forwards allowed DNS to `1.1.1.3` (Cloudflare Family) or `8.8.8.8`, and logs `browsing_history`.
- `Services/KidNotificationListenerService.java` — Syncs incoming app notifications to `data/notifications` and triggers `HIGH` alerts via `AlertReporter` on default or custom watchlist keywords.
- `Services/RemoteStreamService.java` — WebRTC foreground streamer (`camera|microphone|mediaProjection`) supporting `CAMERA_FRONT`, `CAMERA_BACK`, `AUDIO_ONLY`, and `SCREEN_MIRROR`.
- `Utils/MyDeviceAdminReceiver.java`, `Utils/BootReceiver.java`, `Utils/AlarmReceiver.java`, `Utils/GeofenceBroadcastReceiver.java`, `Utils/PackageChangeReceiver.java`, `Utils/UsageStatsHelper.java`, `Utils/KidPrefs.java`, `Utils/AlertReporter.java`.

### Parent & Shared Activities
- `Activities/ChildDetailActivity.java` — Child overview: battery/network/screen-time banner, OpenStreetMap live location + history polyline, instant lock/unlock toggle, call/SMS logs, and navigation to all control screens.
- `Activities/AppBlockerActivity.java` — Block/unblock installed apps.
- `Activities/ScreenTimeActivity.java` — Daily limit, downtime schedule (`HH:mm`), per-app limits, uninstall protection toggle, network/airplane lock toggle, and Parent PIN management (default PIN: `1234`).
- `Activities/GeofenceActivity.java` — Tap-on-map OpenStreetMap safe zone creation (name + radius) and deletion.
- `Activities/WebFilterActivity.java` — Web filter VPN toggle, adult DNS filter, strict whitelist-only mode, custom domain rules, and browsing history viewer.
- `Activities/AlertsActivity.java` — Safety/tamper alerts feed, synced notifications feed, and keyword watchlist editor.
- `Activities/RemoteMonitorActivity.java` — WebRTC viewer (`SurfaceViewRenderer` + speaker audio) for Front/Back Camera, Screen Mirror, and One-Way Audio.
- `Activities/PinLockActivity.java` — Parent PIN lock screen granting a 60-second temporary bypass (`KidPrefs.grantTemporaryPinBypass`).
- `Activities/ScreenCapturePermissionActivity.java` — Prompts for `MediaProjection` consent when `SCREEN_MIRROR` is requested.

## 4. Firebase Realtime Database Schema (`users/{childUid}/`)
- `role`, `email`, `parentEmail`, `parent_pin`
- `blocked_apps/{pkg_key}: boolean`
- `app_limits/{pkg_key}: long`
- `screen_time_rules`: `{ dailyLimitMinutes, downtimeEnabled, downtimeStart, downtimeEnd, remoteLockNow, uninstallProtection, networkLockEnabled }`
- `geofences/{id}`: `{ id, name, latitude, longitude, radiusMeters, enabled }`
- `web_filter`: `{ enabled, adultFilterEnabled, whitelistOnly, blocked_domains, allowed_domains }`
- `alert_keywords/{key}: string`
- `remote_command`: `{ action, timestamp }`
- `webrtc_signaling`: `{ offer, answer, child_candidates, parent_candidates }`
- `alerts/{id}`, `installed_apps/{pkg_key}`
- `data/`: `location`, `location_history`, `device_status`, `daily_screen_time`, `app_usage`, `call_logs`, `sms_logs`, `notifications`, `browsing_history`

## 5. Verification Status & Known Limitations
- **Verified:** All commits compiled cleanly in GitHub Actions (`./gradlew assembleDebug`, latest passing run `49404891366`).
- **Not Yet Verified on Physical Hardware:** End-to-end runtime testing on physical Parent + Child Android devices has not been performed yet (e.g., OEM-specific Accessibility Quick Settings text variations on MIUI/ColorOS/OneUI, WebRTC NAT traversal on symmetric cellular NATs without a TURN server, and Firebase security rules tightening before production).
- **Android Non-Rooted Limitation:** On non-rooted Android 10+, third-party apps cannot silently re-enable Wi-Fi/Mobile Data or toggle Airplane Mode off programmatically without Device Owner (`adb shell dpm set-device-owner com.yousafdev.KidShield/.Utils.MyDeviceAdminReceiver`). Without Device Owner, the app enforces Quick Settings / Settings Accessibility blocking + instant offline/airplane PIN lock.
