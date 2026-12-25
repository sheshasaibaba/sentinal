# Sentinel Release Readiness Report

**Application:** Sentinel (`com.sentinel.app`, `versionName = 1.3.0`, `versionCode = 130`)  
**SDK Targets:** `minSdk = 26` (Android 8.0), `targetSdk = 35` / `compileSdk = 35` (Android 15)  
**Toolchain:** AGP 9.0.1, Kotlin 2.3.20, KSP 2.3.6, Room 2.8.5, DataStore 1.1.7, Jetpack Compose Material 3  
**Scope:** Final production release readiness review, targeted release-hardening changes, security/lifecycle audit, and verification results.

---

## 1. Exact Files Changed (Release Readiness Pass)

### New Files
- `core/data/src/main/kotlin/com/sentinel/app/core/data/datastore/RecoveryTimerBackupStore.kt` — Independent `SharedPreferences`-backed persistence mirror (`sentinel_recovery_timer_backup`, `MODE_PRIVATE`) protecting active 24-hour recovery timer state against `focus_shield_settings` DataStore corruption or I/O replacement.
- `docs/SENTINEL_RELEASE_READINESS_REPORT.md` — This report.

### Modified Production Files
- `core/data/src/main/kotlin/com/sentinel/app/core/data/model/Models.kt` — Added `allowPublicDnsFallback: Boolean = false` to `FocusShieldSettings`.
- `core/data/src/main/kotlin/com/sentinel/app/core/data/datastore/SettingsDataStore.kt` — Wired `RecoveryTimerBackupStore` into `SettingsDataStore` (merges active backup timer on read, mirrors `startRecoveryTimer` and `checkpointRecoveryTimer` even across primary DataStore `IOException`, clears backup on `saveCredentials`); added `ALLOW_PUBLIC_DNS_FALLBACK` key and `setAllowPublicDnsFallback(Boolean)`.
- `core/data/src/main/kotlin/com/sentinel/app/core/data/repository/SettingsRepository.kt` — Added `setAllowPublicDnsFallback(enabled: Boolean)` to `SettingsRepository` and `DataStoreSettingsRepository`.
- `core/blocker/src/main/kotlin/com/sentinel/app/core/blocker/dns/DnsUpstreamForwarder.kt` — Changed `allowPublicFallback` from `Boolean = true` to opt-in `() -> Boolean = { false }` so zero DNS queries are ever silently sent to third-party public resolvers; updated KDoc.
- `core/blocker/src/main/kotlin/com/sentinel/app/core/blocker/vpn/FocusVpnService.kt` — Added `allowPublicDnsFallbackRef: AtomicBoolean` synchronized with `FocusShieldSettings.allowPublicDnsFallback` and wired into `DnsUpstreamForwarder`.
- `app/src/main/kotlin/com/sentinel/app/util/SystemUtils.kt` — Added `isDeviceOwner: Boolean = false` to `SystemPermissionsStatus` and `PermissionStatusChecker.isDeviceOwner(context)`.
- `app/src/main/kotlin/com/sentinel/app/MainActivity.kt` — Populated `isDeviceOwner` during `onResume()` permission checks.
- `app/src/main/kotlin/com/sentinel/app/ui/shield/ShieldViewModel.kt` — Added `setAllowPublicDnsFallback(enabled: Boolean)`.
- `app/src/main/kotlin/com/sentinel/app/navigation/FocusShieldNavHost.kt` — Connected `onTogglePublicDnsFallback`, `onStartStorageRecoveryTimer`, and `onCompleteStorageRecoveryReset` to `ShieldScreen`.
- `app/src/main/kotlin/com/sentinel/app/ui/shield/ShieldScreen.kt` — Added dedicated `StorageRecoveryModeCard` UX (fail-closed explanation, start/live 24h recovery countdown, guided credential reset), added opt-in `Public DNS Fallback (Opt-In)` switch with explicit Cloudflare/Google privacy disclosure, distinguished Consumer Mode vs Device Owner Mode on Strict Lock and Device Admin cards, and updated `AboutSentinelDialog` privacy copy.

### Modified Test Files
- `core/data/src/test/kotlin/com/sentinel/app/core/data/SecurityAndPersistenceHardeningTest.kt` — Added tests for truncated/partially-written DataStore recovery, independent `RecoveryTimerBackupStore` preservation across corruption, and `allowPublicDnsFallback` default-off persistence.
- `core/blocker/src/test/kotlin/com/sentinel/app/core/blocker/BlockerHardeningTest.kt` — Updated DNS forwarding tests to assert default-off (zero third-party queries on failure or empty DNS list), explicit opt-in IPv6 fallback, and NAT64/DNS64 preservation.
- `core/blocker/src/test/kotlin/com/sentinel/app/core/blocker/DnsUpstreamForwarderTest.kt` — Updated online failure test to use two configured network DNS servers rather than relying on implicit public fallback.
- `core/data/src/androidTest/kotlin/com/sentinel/app/core/data/BlockerMigrationAndPbkdf2DeviceTest.kt` — Extended device benchmark to measure 60k, 120k, 300k, and 600k PBKDF2-HmacSHA256 iterations (wall latency, `Debug.threadCpuTimeNanos()`, and heap delta).
- `app/src/test/kotlin/com/sentinel/app/SentinelAppHardeningTest.kt` — Implemented `setAllowPublicDnsFallback` in `FakeSettingsRepository`.

### Deleted Previous Reports
- `docs/FOCUSSHIELD_COMPLETE_ENGINEERING_AUDIT.md` (deleted)
- `docs/SENTINEL_PRODUCTION_HARDENING_REPORT.md` (deleted)
- `docs/SENTINEL_FINAL_VERIFICATION_REPORT.md` (deleted)

---

## 2. Product Decisions Implemented

1. **Fail-Closed DataStore Recovery with Dedicated UX & Independent Timer Protection:**
   - Corrupted, truncated, or unreadable `focus_shield_settings.preferences_pb` files never silently disable Strict Lock (`createRecoveryPreferences()` sets `STORAGE_RECOVERY_MODE = true`, `IS_STRICT_LOCK_ENABLED = true`, `IS_ADULT_CONTENT_BLOCK_ENABLED = true`, `ONBOARDING_COMPLETED = true`, `DISCLOSURE_ACCEPTED = true`, `DEFAULTS_SEEDED = true`).
   - `RecoveryTimerBackupStore` mirrors active 24-hour recovery countdowns to a separate `MODE_PRIVATE` `SharedPreferences` file (`sentinel_recovery_timer_backup`). Corruption of the primary DataStore file preserves an already-running recovery timer, and `saveCredentials()` clears both `STORAGE_RECOVERY_MODE` and the backup store upon completion.
   - `ShieldScreen` displays `StorageRecoveryModeCard` whenever `storageRecoveryRequired == true`, giving legitimate users a clear, documented, self-contained path: start the reboot-safe 24-hour recovery timer, track live progress, and set new credentials without weakening tamper protection. Existing Room blocklists, app limits, and logs remain intact in SQLite.

2. **Opt-In Public DNS Fallback (Off by Default):**
   - `FocusShieldSettings.allowPublicDnsFallback` defaults to `false`, and `DnsUpstreamForwarder` defaults to `allowPublicFallback = { false }`.
   - Sentinel always prefers the active underlying network's configured DNS servers (preserving ISP, enterprise, and carrier IPv6/NAT64/DNS64 resolvers).
   - When opt-in is off (default), zero DNS queries are ever sent to third-party public resolvers; if configured network DNS fails or is absent, forwarding returns `null` and `FocusVpnService` responds with `SERVFAIL`.
   - When the user explicitly enables **Public DNS Fallback (Opt-In)** on `ShieldScreen`, the disclosure explicitly names Cloudflare (`1.1.1.1`, `2606:4700:4700::1111`) and Google (`8.8.8.8`, `2001:4860:4860::8888`) and notes IPv6-only fallback behavior.

3. **Credential Security (PBKDF2-HmacSHA256 Retained for v1.3.0):**
   - Retained `PBKDF2WithHmacSHA256` at `120,000` iterations (`p1$120000$<saltB64>$<hashB64>`) without changing the algorithm in this release.
   - Preserved backward compatibility with legacy 60,000-iteration `p1$` hashes and pre-hardening plaintext credentials (`SecretHasher.verify` and `needsIterationUpgrade`).
   - Confirmed all UI credential verification call sites (`UnlockGauntletScreen.kt`, `CredentialRecoveryDialog.kt`) execute inside `withContext(Dispatchers.Default)` off the main thread.

4. **DNS Architecture Retained for v1.3.0:**
   - Retained UDP client-to-TUN (`198.18.0.2/32`, MTU 1500) with EDNS 1232-byte clamp, bounded concurrency, response cache, and upstream TCP-53 fallback on `TC=1` when the resolved payload fits within `deliveryLimit <= 1472B`.
   - Client-initiated TCP-53/853 to `198.18.0.2` receives an immediate RFC 9293 TCP RST; DoH and Android Private DNS bypass limitations are documented in code and surfaced in UI via `PrivateDnsDetector`.

5. **Security Boundaries & Consumer vs. Device Owner Mode:**
   - UI explicitly differentiates **Consumer Mode** (Device Admin adds uninstall friction and revocation alerts; not an OS-enforced uninstall lock) from **Device Owner Mode** (OS-enforced `setUninstallBlocked` active while Strict Lock is enabled).

---

## 3. Security Improvements

### Manifest, Component, Backup & Data Exposure Audit
| Surface | Configuration | Verification |
|---|---|---|
| Cloud Backup & Device Transfer | `android:allowBackup="false"`, `android:fullBackupContent="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"` excluding `root`, `file`, `database`, `sharedpref`, `external` | Credentials, rules, and recovery timers cannot be extracted via ADB backup, cloud backup, or D2D transfer. |
| Cleartext HTTP Traffic | `android:usesCleartextTraffic="false"` | Disallows accidental cleartext HTTP from app process. |
| `MainActivity` | `exported="true"`, `MAIN`/`LAUNCHER` only | No custom deep links or external intent parameters. |
| `BlockedOverlayActivity` | `exported="false"`, `excludeFromRecents="true"`, `launchMode="singleInstance"`, `showWhenLocked="true"` | Cannot be launched by third-party apps. |
| `FocusVpnService` | `exported="false"`, `permission="android.permission.BIND_VPN_SERVICE"`, `foregroundServiceType="specialUse"` | Bindable only by Android OS. |
| `BlockerAccessibilityService` | `exported="false"`, `permission="android.permission.BIND_ACCESSIBILITY_SERVICE"` | Bindable only by Android OS; dynamic broadcast receivers (`SCREEN_OFF`, `PACKAGE_ADDED/REMOVED`) use `RECEIVER_NOT_EXPORTED`. |
| `FocusDeviceAdminReceiver` | `exported="true"` (OS requirement), `permission="android.permission.BIND_DEVICE_ADMIN"`, empty `<uses-policies />` | Requests zero destructive device-admin policies (no wipe/lock/password control). |
| `FocusWatchdogReceiver` | `exported="false"`, `directBootAware="false"`, validates `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` | Cannot be spoofed by third-party apps. |
| Content / File Providers | None declared | Zero shared filesystem or content URI surface. |

### Credential Security Review (OWASP & Argon2id Evaluation)
- **OWASP Guidance Comparison:** Current OWASP Password Storage Cheat Sheet recommends `600,000` iterations for server-side `PBKDF2-HMAC-SHA256` and `Argon2id` (`m=19 MiB, t=2, p=1` or `m=46 MiB, t=1, p=1`) as the primary recommendation.
- **Mobile Tradeoff for `120,000` Iterations:** On a mid-range ARM64 Android 15 device (Motorola Edge 40), `120,000` iterations already measured **831 ms median** (`hash`) and **912 ms median** (`verify`). Scaling linearly to `600,000` iterations projects to **~4.2–4.6 s per verification** and **~13 s** when saving 3 secrets sequentially (password, pattern, recovery key) during onboarding/reset — unacceptable on lower-end API 26–30 devices where CPU throughput is 2–4x slower. Because Sentinel's threat model is on-device self-commitment with non-extractable private storage (`allowBackup="false"`, `data_extraction_rules` excluding all domains) plus persistent Gauntlet lockout, `120,000` iterations is the pragmatic v1.3.0 baseline.
- **Argon2id Compatibility (API 26+):** Android's `javax.crypto` / Conscrypt provider does **not** include Argon2id on API 26–35. Adopting Argon2id requires bundling a native JNI/NDK C library (e.g., `argon2kt` / `libsodium`) across `arm64-v8a`, `armeabi-v7a`, `x86_64`, increasing APK size and memory footprint (19–64 MiB transient allocations can trigger LMK pressure on 2–3 GB API 26–29 devices).
- **Recommended Future Migration Plan (Post-v1.3.0):**
  1. Introduce a versioned hash prefix (`a2id$m=19456,t=2,p=1$<saltB64>$<hashB64>`) alongside `p1$` in `SecretHasher`.
  2. Benchmark native `argon2id` (`m=19 MiB, t=2, p=1`) on API 26 low-RAM hardware and API 35 hardware before switching.
  3. Opportunistically rehash `p1$` credentials on next successful Gauntlet unlock (plaintext available in memory) without forcing user resets.

---

## 4. Remaining Architectural Limitations

1. **Client-to-TUN TCP-53 / Large DNS Payloads (>1472B):** `FocusVpnService` routes `198.18.0.2/32` without a bundled userspace TCP stack. Upstream `TC=1` truncated UDP responses are retried over upstream TCP-53 and delivered to the client if the full response fits within `deliveryLimit` (<= 1472B). If a DNS response exceeds the client's UDP/EDNS buffer (>1472B), the client receives `TC=1` and any subsequent client TCP-53 SYN to `198.18.0.2` receives an immediate RFC 9293 TCP RST.
2. **Android Private DNS (DoT) & Browser DoH Bypass:** Encrypted DNS (Android Private DNS in strict/opportunistic mode, Chrome Secure DNS / DoH) bypasses local UDP-53 VPN inspection. Sentinel detects Android Private DNS via `PrivateDnsDetector` and warns the user on `ShieldScreen`; Accessibility-based browser URL-bar guarding remains active as an independent layer.
3. **Consumer Mode Anti-Tamper Ceiling:** Without Device Owner provisioning (which requires a factory-reset or ADB-provisioned device), ordinary Android Device Admin cannot prevent a determined user from deactivating Device Admin or using Safe Mode / ADB to uninstall Sentinel. Consumer Mode provides intentional friction, Settings tamper interception scoped to Sentinel, and watchdog notifications.
4. **Android 15+ Boot FGS Restriction:** Starting a `specialUse` foreground VPN service directly from `BOOT_COMPLETED` can be restricted by Android 15+. `FocusWatchdogReceiver` catches this and posts a 1-tap `WatchdogNotifier.notifyVpnResumeRequired()` notification; Android's system "Always-on VPN" remains the strongest boot-time guarantee.
5. **Opt-In Public IPv6 Fallback on NAT64/DNS64 Carriers:** When a user explicitly enables Public DNS Fallback and the carrier's DNS64 server is unreachable, public IPv6 resolvers (`2606:4700:4700::1111`, `2001:4860:4860::8888`) can resolve native IPv6 records (`AAAA`) but cannot synthesize carrier-specific NAT64 prefixes for IPv4-only destinations.

---

## 5. Test Results and Commands

### Executed in This Release-Readiness Pass

| Check | Command | Result | Details |
|---|---|---|---|
| All JVM Unit Tests | `bash ./gradlew testDebugUnitTest --no-daemon --rerun-tasks` | **PASS** | **90/90 passed** (`:core:data` 24, `:core:blocker` 53, `:app` 13; 0 failures, 0 errors). Includes DataStore corruption, truncated protobuf, `IOException`, `RecoveryTimerBackupStore`, opt-in DNS privacy, IPv6/NAT64, TC=1 TCP fallback, Room `MIGRATION_1_2` metadata, and anti-tamper regression tests. |
| Android Lint | `bash ./gradlew lintDebug --no-daemon` | **PASS** | 0 errors across `:app`, `:core:blocker`, `:core:data`. |
| Debug Build | `bash ./gradlew assembleDebug --no-daemon` | **PASS** | `app/build/outputs/apk/debug/app-debug.apk` (**20 MB**). |
| Release Build (R8 + Resource Shrinking + `lintVitalRelease`) | `bash ./gradlew assembleRelease --no-daemon` | **PASS** | `app/build/outputs/apk/release/app-release-unsigned.apk` (**2.6 MB**). |
| Instrumented Test Compilation | `bash ./gradlew compileDebugAndroidTestKotlin --no-daemon` | **PASS** | `:core:data` and `:app` `androidTest` sources compiled cleanly. |
| Connected Android Instrumented Tests (Current Pass) | `adb devices -l` | **NOT RUN (NO DEVICE ATTACHED)** | No physical device or emulator was attached via ADB during this pass; extended 60k/120k/300k/600k benchmark was compiled but not executed on hardware yet. |

### Previously Executed on Connected Physical Device (Motorola Edge 40, Android 15 / API 35, `arm64-v8a`)
- `bash ./gradlew :core:data:connectedDebugAndroidTest --no-daemon` — **2/2 PASS** on `motorola edge 40` (serial `ZD222F2MMD`):
  - `migration1To2PreservesAllUserRulesAppLimitsAndLogsWithoutDestruction`: Verified SQLite v1 -> Room v2 migration preserves `app_limits`, deduplicates `blocked_targets` before creating unique index, and preserves `block_logs`.
  - `benchmarkPbkdf2120kIterationsOnTargetDeviceAndVerifyLegacyHash`: Verified 120,000-iteration PBKDF2 hashing/verification and 60,000-iteration legacy hash compatibility on hardware.

---

## 6. Performance Measurements & Lifecycle Review

### Measured Hardware Metrics (Motorola Edge 40, Android 15 / API 35, `arm64-v8a`)
- **PBKDF2-HmacSHA256 (120,000 iterations, 10 runs after warmup):**
  - `SecretHasher.hash`: min `637 ms`, median **`831 ms`**, avg `866.7 ms`, max `1172 ms`.
  - `SecretHasher.verify`: min `590 ms`, median **`912 ms`**, avg `899.5 ms`, max `1167 ms`.
  - Sequential 3-credential write (`password`, `pattern`, `recoveryKey`): ~`2.5–2.7 s` off main thread.
- **Release APK Footprint:** `2.6 MB` (`app-release-unsigned.apk` with R8 minification and resource shrinking enabled).
- **Pending Live Device Measurements (Device Currently Disconnected):** Cold/warm launch (`am start -W`), live memory (`dumpsys meminfo com.sentinel.app`), and the extended 60k/120k/300k/600k CPU/heap PBKDF2 sweep require reconnecting a physical test device.

### Lifecycle & Resource Architecture Review (Code-Verified; No Speculative Optimizations Made)
- **Cold/Warm Launch & Main Thread:** `BlockerApplication` initializes `AppContainer` with lazy Room/DataStore instances; legacy credential migration and default seeding run on `Dispatchers.IO`. `InstalledAppsProvider` defers icon decoding to an `LruCache(64)` on `Dispatchers.IO`.
- **Activity Recreation & Rotation:** `FocusShieldNavHost` uses `rememberSaveable` for `activeTab`, `showFullScreenCredentialsSetup`, `isRecoveryCredentialReset`, and `showPostCredentialsStrictWarning`. ViewModels use `StateFlow` with `SharingStarted.WhileSubscribed(5_000)`.
- **Process Death:** Persistent security state (Strict Lock, schedules, Gauntlet failed attempts/monotonic lockout, 24h recovery timer + independent backup, Room rules) survives process death; transient in-flight `PendingGuardedAction` resets safely to `MAIN` (fail-closed — never bypasses the Gauntlet).
- **Screen Lock/Unlock & Battery:** `BlockerAccessibilityService` registers `ACTION_SCREEN_OFF` (`RECEIVER_NOT_EXPORTED`) and immediately cancels `usageWatchJob`. Timed app monitoring uses zero-polling single-shot `delay(remainingMs)`.
- **Accessibility Event Processing:** Irrelevant packages return in O(1) before any node traversal; browser URL inspection uses scoped view IDs with `400 ms` content-change throttling; Settings content storms use `100 ms` throttling while `TYPE_WINDOW_STATE_CHANGED` is unthrottled; `AccessibilityNodeInfo` nodes are recycled via `recycleQuietly`.
- **Reboot, Doze, VPN Reconnection & Network Transitions:** `FocusWatchdogReceiver` checkpoints recovery timers, syncs Device Owner uninstall lock, and resumes VPN or posts a 1-tap notification on Android 15+. `AndroidUnderlyingNetworkTracker` tracks physical network capabilities (`NOT_VPN`, `INTERNET`, `VALIDATED`, non-captive-portal, non-suspended), invalidates `DnsResponseCache` on network/rule changes, and retries once on network generation change.

---

## 7. Physical-Device Test Checklist

Reconnect a physical Android device (and ideally one API 26–29 low-RAM device plus one API 35 device) and execute:

- [ ] **Instrumented Suite & Extended PBKDF2 Benchmark:** Run `bash ./gradlew :core:data:connectedDebugAndroidTest --no-daemon` and inspect `adb logcat -d -s SentinelBenchmark` for 60k/120k/300k/600k latency, CPU time, and heap delta.
- [ ] **Launch & Memory Baselines:** Measure cold/warm launch via `adb shell am start -W com.sentinel.app/.MainActivity` and resident memory via `adb shell dumpsys meminfo com.sentinel.app` while idle and with Deep DNS Shield active.
- [ ] **DataStore Corruption Recovery UX:** Corrupt `files/datastore/focus_shield_settings.preferences_pb` (debuggable build via `run-as com.sentinel.app`), relaunch, verify `StorageRecoveryModeCard` appears with Strict Lock active, start 24h timer, reboot device, verify timer progress persists.
- [ ] **Opt-In Public DNS Fallback:** Confirm switch is OFF by default; verify DNS works on Wi-Fi, Cellular, IPv6-only/NAT64 carrier, and Captive Portal Wi-Fi -> Cellular handoff; confirm toggling ON/OFF takes effect without restarting VPN.
- [ ] **Anti-Tamper & Legitimate Settings Access:** With Strict Lock ON, verify ordinary App Info / Force Stop on *unrelated* apps works normally, Accessibility Settings list does not trap the user, and Sentinel's own Force Stop / Clear Data / Device Admin deactivation dialogs are intercepted cleanly with Back + Toast.
- [ ] **Reboot, Battery Saver & Doze:** Reboot with Strict Lock + VPN enabled; verify `FocusWatchdogReceiver` resumes VPN or posts the 1-tap resume notification; test Doze (`adb shell dumpsys deviceidle force-idle`) and wake-up DNS resolution.
- [ ] **Rotation & Process Death:** Rotate screen during Gauntlet, Onboarding, and ShieldScreen; simulate process death (`Don't keep activities` / `am kill`) and verify no crash or Gauntlet bypass.
- [ ] **Release APK Smoke Test:** Sign and install `app-release-unsigned.apk` to verify R8 keep rules for Room, DataStore, Compose, AccessibilityService, VpnService, and DeviceAdminReceiver.

---

## 8. Known Risks and Release Blockers

### Release Blockers (Must Complete Before Store / Public Distribution)
1. **Release Signing Configuration:** `assembleRelease` currently produces `app-release-unsigned.apk`. Configure a release keystore (outside version control) and test the signed release APK/AAB on physical hardware.
2. **Physical-Device Verification of New Pass Changes:** Reconnect a physical device to execute the checklist in Section 7 (especially the extended PBKDF2 benchmark, cold/warm launch + `meminfo`, and manual verification of `StorageRecoveryModeCard` and opt-in Public DNS Fallback).

### Known Non-Blocking Risks (Documented & Mitigated)
- **Play Store Policy Review:** `QUERY_ALL_PACKAGES`, `PACKAGE_USAGE_STATS`, `BIND_ACCESSIBILITY_SERVICE`, and `VpnService` require clear Play Console declarations and in-app prominent disclosure (already implemented in `OnboardingFlowScreen`).
- **Low-End API 26–28 PBKDF2 Latency:** `120,000` iterations may take `1.5–2.5 s` on older ARMv7/low-clock devices; verification runs off the main thread with a `"Verifying…"` button state so ANRs are avoided.
- **No Client-Side TCP-53 on TUN:** Rare DNS responses exceeding `1472B` (e.g., large DNSSEC/TXT records) will fail over the optional local DNS VPN; users can disable Deep DNS Shield while keeping Accessibility browser/app blocking active.

---

## 9. Final Production Readiness Assessment

**Status: CONDITIONAL GO (Engineering Complete; Pending Release Signing & Physical-Device Sign-Off)**

All automated engineering gates pass cleanly:
- **90/90 JVM unit tests pass** across `:core:data`, `:core:blocker`, and `:app`.
- **Android Lint passes** with zero errors across all modules.
- **Debug and R8-minified Release builds pass** (`2.6 MB` release APK).
- All seven release-readiness workstreams (fail-closed DataStore recovery UX + independent recovery timer backup, opt-in public DNS fallback with explicit disclosure, OWASP/Argon2id credential review, DNS architecture documentation, Consumer vs. Device Owner security boundaries, lifecycle review, and regression tests) are implemented with minimal, surgical changes and zero new dependencies.

Once the release artifact is signed and the physical-device checklist in Section 7 is signed off on hardware, Sentinel `1.3.0` is ready for production release.
