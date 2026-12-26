# Sentinel

Sentinel is an on-device Android app and website blocker. Most blockers let you turn them off in two taps when you get bored. Sentinel puts real friction in front of changing your rules, turning off protection, or uninstalling the app so you have time to reconsider before opening a distracting app or site.

Everything runs locally on the phone. There is no backend, no account, and no analytics.

## What it does

- **Quick Pick:** Block popular social and streaming services in one tap, adding both the app and its websites together.
- **App timers and Rewire Mode:** Set daily minute limits, instant blocks, or a 4-phase gradual Rewire Mode unwind on any installed app. Usage is tracked on demand through `UsageStatsManager` and resets at midnight.
- **Play Store and uninstalled app blocking:** Add an app name (like Reddit) to block it from opening, stop you from reinstalling it on Google Play, and block its web domains.
- **Browser website blocking without a VPN:** Blocks domains across Chrome, Brave, Firefox, Edge, Opera, Samsung Internet, DuckDuckGo, and in-app Custom Tabs using `AccessibilityService`. Because the core blocker does not require a VPN, third-party VPNs like ProtonVPN or Tailscale keep working. When a site is blocked, Sentinel opens a safe tab in that browser so you do not get trapped on the blocked page next time you open it.
- **Web Browsers guard:** Detects browsers installed on your phone. You can add unlisted browsers to cover, or block unlisted browsers to stop bypasses.
- **Adult Content Filter:** Built-in on-device list covering 930,000+ adult websites, with an option to add extra domains.
- **Optional local DNS shield:** Off-by-default on-device `VpnService` that sinkholes blocked domains over UDP port 53 without sending traffic to any remote server. Leave it off if you use another VPN.
- **Strict lock and focus schedules:** Turn on Strict Lock manually or on a schedule (Deep Work, Bedtime, Weekend). While active, loosening rules or turning off protection requires finishing the unlock gauntlet.
- **Anti-tamper and recovery:** Uses Device Admin and Settings guards to block impulsive force-stops, uninstalls, and permission revokes. Generates an offline 16-character recovery passcode during setup, plus a 24-hour fallback timer if you forget your password or pattern.
- **Light and Dark themes:** Switch between Dark, Light, or System appearance in Shield settings.

## Project modules

- `:app`: Jetpack Compose Material 3 UI, navigation, ViewModels, and the block overlay.
- `:core:blocker`: `AccessibilityService` guards, URL/domain matcher, daily usage tracker, Device Admin receiver, and the optional local DNS `VpnService`.
- `:core:data`: Room database for app limits, block rules, Rewire schedules, and local block logs, plus Jetpack DataStore for settings and salted PBKDF2 credential hashes.

## Requirements

- Android 8.0+ (minSdk 26, targetSdk 35)
- Android Studio or Gradle with JDK 17+

## Build and test

```bash
# Run JVM unit tests across all modules
./gradlew testDebugUnitTest

# Build and install the debug APK on a connected device
./gradlew :app:installDebug
```

## Permissions used

Sentinel asks for Usage Access, Accessibility Service, and Device Admin to enforce timers, detect blocked sites, and prevent impulsive uninstalls. All checks happen on the device, and no URLs, passwords, or usage history leave the phone.
