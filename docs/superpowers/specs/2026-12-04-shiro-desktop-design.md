# Shiro desktop (Windows, macOS, Linux) — design

Date: 2026-12-04. Status: approved by the author.

## Intent

Shiro only runs on Android. Friends of the author who use iPhones keep asking for a way in. A desktop version lets anyone on Windows, macOS or Linux do everything the Android app does: library, extensions, video player, manga reader, Telegram channels, Social (friends, series threads, moments, stories, chat), openings with lyrics.

The first thing it must make possible: a friend on an iPhone installs Shiro on their computer, signs in, sees the author's moments in a series thread, and watches the same episode.

## Goals

- Feature parity with the Android app, reached step by step. Each step ships a usable desktop release.
- One codebase: a feature written once works on Android and desktop.
- Installers for Windows, macOS and Linux built by GitHub Actions and published in this repository's releases, next to the APKs.
- Desktop and Android users talk to each other in the same Matrix rooms, encrypted chats included, and see the same library rooms, moments and stories.
- The desktop app updates itself from GitHub releases, like the Android app does.

## Non-goals

- An iOS app. Extensions are JVM code and cannot run on iOS.
- A web version.
- Syncing library and progress between a phone and a computer in this project. Importing an Android backup on desktop is in scope (step 7), live sync is not.
- Redesigning the Android UI. Android screens stay as they are unless a shared screen needs a small change to compile on both.

## Anti-goals (failure even if it technically works)

- **The Android APK gets heavier.** Hard rule from the author. The arm64-v8a APK of 0.23.0 is 80.2 MB; every step checks it. Desktop-only libraries (mpv/FFmpeg builds, TDLib desktop natives, Matrix desktop natives, Compose Desktop, the Android compatibility layer for extensions) live in the `desktop` module or in `jvmMain` source sets that Android never pulls in. A shared module may grow the APK only by the size of code that moved, not by new dependencies.
- **Android regressions.** Moving code to shared modules must not change Android behaviour. Each migration step ends with the Android app building, installing and passing a manual check of the touched features by the author.
- **Breaking encrypted chat between Android and desktop.** Desktop must use the same Matrix crypto as Android (matrix-rust-sdk), not a second implementation that could disagree on keys or history sharing.
- **A server to run.** No backend beyond the Cloudflare Workers that already exist (AI recognition, push relay).

## Constraints

- Kotlin everywhere. Compose Multiplatform for the desktop UI.
- Same Matrix accounts and homeserver choice as Android (matrix.org by default).
- API keys never ship in the app (existing rule): desktop calls the same Workers as Android.
- Licences: Apache-2.0 project. Any code reused from Suwayomi (MPL-2.0) keeps its licence headers in its own files. No GPL-only dependency in the shipped binary unless the author agrees (rules out VLC-based players).
- The author's connection is unreliable: large downloads (toolchains, native libraries) are done in one go when the connection is good, and CI does the heavy builds.

## Current state (what the code gives us)

- Modules already multiplatform (`commonMain` + `androidMain`): `source-api`, `source-local`, `i18n`.
- Android-only modules: `core:common`, `core:archive`, `core-metadata`, `domain`, `data` (SQLDelight with an Android driver), `presentation-core`, `presentation-widget`, and `app` (about 1,200 Kotlin files, of which 115 for Social and 41 for Telegram).
- SQLDelight is multiplatform: the schemas in `data` can be shared, with a JVM SQLite driver on desktop.
- Android-specific libraries in use: mpv-android (player), `io.github.tdlib-android:core` (Telegram), `org.matrix.rustcomponents:sdk-android` (Matrix), Firebase (push).

## Approaches considered

**A. Shared core, two apps (chosen by the author).** `domain`, `data`, `core` and the reusable parts of `app` become Kotlin Multiplatform modules, one at a time. Android keeps its app module. A new `desktop` module (Compose Desktop) depends on the shared modules and adds desktop implementations of the platform pieces. One codebase, both apps stay identical. Cost: touching the Android modules, with regression risk to control at each step. The author accepted it on the condition that the mobile app does not get heavier.

**B. A separate desktop app copying what it needs.** Faster start, Android untouched, but every feature done twice and the two apps drift within weeks given the release pace. Rejected.

**C. A local Shiro server with a UI on top (Suwayomi's model).** Cleaner split, but a server process to manage on every user's machine and more moving parts, with no gain for the people this is for. Rejected.

## Design

### Module layout

```
core/common, core/archive, core-metadata, domain, data, source-api, source-local, i18n
    -> Kotlin Multiplatform: commonMain + androidMain + jvmMain (desktop)
shared-features (new, KMP): Social, Telegram, music, moments logic moved out of app,
    behind small platform interfaces
app (Android, unchanged role)          desktop (new, Compose Desktop, JVM)
```

Platform pieces are interfaces in `commonMain` with one implementation per platform:

| Piece | Android (existing) | Desktop |
|---|---|---|
| Database driver | SQLDelight Android driver | SQLDelight JDBC SQLite driver |
| Video player | mpv-android | libmpv through mediamp or a thin JNA binding, bundled mpv + FFmpeg per OS |
| Telegram | tdlib-android | tdlight-java with per-OS native classifiers |
| Matrix | sdk-android | matrix-rust-sdk FFI built for JVM (Windows x64, macOS arm64/x64, Linux x64) by our own GitHub Actions job, loaded with JNA |
| Web view (Cloudflare, logins) | Android WebView | OS web view: WebView2, WKWebView, WebKitGTK |
| Extensions | Android package manager + dex class loading | Android compatibility layer (approach of Suwayomi: dex2jar plus stubs for the Android classes extensions touch), extended to Aniyomi anime extensions |
| Push notifications | Firebase via the push relay | No push; Social keeps a sync connection open while the app runs, OS notifications through the desktop notification API |
| Preferences, files, network | Android APIs | java.util.prefs or files, java.nio, OkHttp (already shared) |
| Updates | GitHub releases + APK patches | GitHub releases: installer download, or the packager's update mechanism |

### Delivery steps

Each step ends with a desktop release (from step 1 on) and an unchanged-size Android build.

1. **Foundations.** Gradle setup for KMP and Compose Desktop; empty `desktop` app with the Shiro look; CI building Windows (MSI or EXE), macOS (DMG) and Linux (AppImage or DEB) on tag; update check against GitHub releases; APK size check in CI.
2. **Social.** Matrix FFI built for desktop; sign-in, friends, activity, series threads, moments (viewing), stories (viewing), encrypted chat. Shared Social logic moved out of `app`. A desktop user can already join Android friends.
3. **Anime.** Library, categories, anime extensions through the compatibility layer, episode sheet, player with mpv. Watching the same episode works.
4. **Manga.** Reader (paged, long strip, webtoon), manga extensions.
5. **Telegram.** Sign-in, channels, chronological reading, recognition (same Workers), series pages.
6. **Music and creation.** Openings and endings player, lyrics, opening video, sharing a moment from the player and reader, creating stories.
7. **The rest.** Trackers, backups compatible with Android (import an Android backup on desktop), downloads, settings parity.

### Testing

- Shared modules: the existing unit tests run on JVM; new logic gets JVM tests.
- Android: after each migration step, the author installs the build and checks the touched features (no adb tests unless asked, per the author's working rules).
- Desktop: CI builds the three installers; the author or testers check each step on their machines.
- Interop: at step 2, an Android account and a desktop account exchange messages in an encrypted chat and see each other's moments and stories.

## Decided by the author

- Approach A, on the condition that the Android app does not get heavier.
- Windows, macOS and Linux.
- Kotlin, reusing existing tools found online where they fit.

## Calls made while writing (the author can overrule)

- **Screens are shared.** Compose screens and their screen models move to `commonMain` along with the logic, feature by feature. Compose Multiplatform on Android resolves to the same androidx Compose artifacts the app already ships, so sharing screens adds no weight to the APK. Desktop uses the same screens with an adaptive frame: a side navigation rail instead of the bottom bar and wider grids when the window is wide, keyboard shortcuts in the player and reader.
- **One version number, one release.** Desktop and Android share version numbers and tags. A release carries the APKs, their patches and `latest.json` (Android) plus the three installers and a `desktop.json` (desktop updater). A desktop-only fix still makes a full release with the same APKs, so `releases/latest/download/latest.json` never breaks for Android. The fallback in `data/.../ReleaseServiceImpl.kt` that takes any asset without an ABI in its name is restricted to `.apk` files so an installer is never offered to Android.
- **APK size check.** CI fails if the Android release runtime classpath gains an artifact that the previous release did not have, or if the arm64-v8a APK grows by more than 1 % over the previous release. Moving code to shared modules passes both; a new dependency on Android does not.

## Left to the builder

- mediamp versus a thin libmpv binding, after a spike on the three OSes.
- Packaging tool: Compose's built-in jpackage tasks or Conveyor (free for open source, gives updates and signing workflows).
- How far each Android module can move to `commonMain` before a platform interface is needed.
- The exact list of Android classes the extension compatibility layer must stub for anime extensions.

## Answers from the author (2026-12-04)

1. **Same account on a phone and a computer: yes.** Step 2 adds Matrix key backup with a recovery key (the standard Matrix mechanism, as in Element), on Android and desktop, so a second device can read older encrypted chats. Only the phone publishes the library room; desktop reads friends' library rooms and does not publish its own.
2. **No bundled browser.** The system default browser cannot be used for Cloudflare challenges: the clearance cookie would stay in that browser, out of Shiro's reach. Desktop uses the web view that already ships with each OS instead (WebView2 on Windows 10/11, WKWebView on macOS, WebKitGTK on Linux) through a thin native binding, and reads its cookies into Shiro's HTTP client. Installer size stays small. The system default browser is still used for plain "open in browser" actions.
3. **No paid signing.** Installers ship unsigned. Each release includes a short guide: how to open an unsigned app on macOS, how to get past the SmartScreen warning on Windows.
