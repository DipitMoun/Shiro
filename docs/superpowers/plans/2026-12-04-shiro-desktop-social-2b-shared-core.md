# Shiro Desktop Social, part 2b: shared social core — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The social data layer (`app/src/main/java/eu/kanade/tachiyomi/data/social`, 75 files, about 10,000 lines) lives in a module the desktop app can use, with Android behaviour, stored data and APK size unchanged.

**Architecture:** Two new plain Kotlin/JVM modules, which an Android app can depend on like any Java library. `platform-api` holds the small platform interfaces every feature will reuse (key-value settings, app directories, logging). `social-core` receives the social code with its package names unchanged, compiled against the Matrix SDK API taken from the `sdk-android` AAR already in the Gradle cache (`compileOnly`, so nothing is added to the APK). What only Android can do (foreground sync service, Firebase push, Keystore, Bitmap, notifications, library and extension access) stays in `app` behind interfaces declared in `social-core`. The desktop implementations of these interfaces come in part 2c.

**Tech Stack:** Kotlin 2.4.0 (JVM 17), kotlinx-coroutines, kotlinx-serialization, OkHttp 5.4.0, JUnit 5 + Kotest, Gradle.

**Spec:** `docs/superpowers/specs/2026-12-04-shiro-desktop-design.md` (module layout, platform table, anti-goals "The Android APK gets heavier" and "Android regressions"). Part of step 2, see the split in `docs/superpowers/plans/2026-12-04-shiro-desktop-social-2a-matrix-jvm.md`.

## Global Constraints

- The Android APK must not get heavier: no new external artifact in `releaseRuntimeClasspath` (`node tools/apk-guard/check.js` says "none new"), arm64-v8a APK within 1 % of 84,065,313 bytes.
- Existing users keep everything on update: same SharedPreferences file names (`social_activity`, `social_invites`, `social_home`, `social_library`, `social_thread_subs`, `social_push`, `social_notification_cursor`, `social_status`, `social_story`, the `RoomNotificationLevels` and `MatrixStoreKeyProvider` ones), same keys, same Matrix store folders (`filesDir/social/matrix/data`, `cacheDir/social/matrix/cache`), same Keystore alias.
- Package names of moved files do not change (`eu.kanade.tachiyomi.data.social...`): moves are `git mv`, so history follows and `app` imports stay valid.
- `platform-api` and `social-core` never depend on Android (`android.*`, `androidx.*`), on `app`, `domain`, `core:common` or `data`. They are `kotlin("jvm")` modules; the compiler enforces it.
- No new library anywhere: only what `app` already ships (coroutines, serialization, OkHttp, Injekt is not needed in the new modules).
- The moved tests keep passing, now as `:social-core:test`.
- Commit messages: French without accents, plain ASCII, no Co-Authored-By or "Generated with" line.

## Review Focus

1. **Update over 0.23.0 without signing in again**: an Android user updating keeps the Matrix session, friends, threads, notification levels and story state. Pinned by keeping names (Global Constraints) and by the author's manual check in Task 5.
2. **A moved class referenced by R8 keep rules or by serialization**: rules in `app/proguard-rules.pro` match by package, which does not change; Task 5 builds the release APK and the author checks the social features on it, not on a debug build.
3. **Initialisation order**: the log sink and the `KeyValueStores` must be registered in Injekt before the first social service starts; Task 1 registers them in the same place as the other app singletons.
4. **Matrix API mismatch**: `social-core` compiles against the classes of `sdk-android 26.10.23`, the exact runtime of Android, so Android cannot break this way. The desktop runtime (part 2a) comes from the same matrix-rust-sdk commit; checking both expose the same public API is part 2c.
5. **Tests touching the native SDK on a plain JVM**: the moved tests use fakes and must not load `libmatrix_sdk_ffi`; if one does, it fails with `UnsatisfiedLinkError` in Task 2 or 4 and gets a fake instead.

---

### Task 1: `platform-api`, the platform interfaces

**Files:**
- Create: `platform-api/build.gradle.kts` (`kotlin("jvm")`, toolchain 17, tests on JUnit Platform with `libs.bundles.test`)
- Create: `platform-api/src/main/kotlin/shiro/platform/KeyValueStore.kt`, `AppDirectories.kt`, `Log.kt`, `InMemoryKeyValueStore.kt`
- Test: `platform-api/src/test/kotlin/shiro/platform/InMemoryKeyValueStoreTest.kt`, `LogTest.kt`
- Create: `app/src/main/java/eu/kanade/tachiyomi/platform/AndroidPlatform.kt` (Android implementations)
- Modify: `settings.gradle.kts`, `app/build.gradle.kts` (`implementation(projects.platformApi)`), the app's Injekt module where other singletons are registered, and `App.onCreate` for the log sink

**Interfaces (produces):**
- `interface KeyValueStore { fun getString(key: String, default: String?): String?; fun getStringSet(key: String, default: Set<String>): Set<String>; fun getLong(key: String, default: Long): Long; fun getBoolean(key: String, default: Boolean): Boolean; fun contains(key: String): Boolean; fun all(): Map<String, Any?>; fun edit(block: KeyValueEditor.() -> Unit) }` and `interface KeyValueEditor { fun putString(key: String, value: String?); fun putStringSet(key: String, value: Set<String>?); fun putLong(key: String, value: Long); fun putBoolean(key: String, value: Boolean); fun remove(key: String); fun clear() }` — the subset of SharedPreferences the social code uses, so call sites barely change. `edit` applies asynchronously like `SharedPreferences.edit {}`.
- `fun interface KeyValueStores { fun open(name: String): KeyValueStore }`
- `interface AppDirectories { val dataDir: File; val cacheDir: File }`
- `enum class LogPriority { VERBOSE, DEBUG, INFO, WARN, ERROR }`, `fun interface LogSink { fun log(priority: LogPriority, tag: String, message: String, throwable: Throwable?) }`, `object ShiroLog { @Volatile var sink: LogSink }` (default prints nothing) and `inline fun Any.logcat(priority: LogPriority = LogPriority.DEBUG, throwable: Throwable? = null, message: () -> String)`, same shape as `tachiyomi.core.common.util.system.logcat`, tag = the caller's simple class name.
- `class InMemoryKeyValueStore : KeyValueStore` and `class InMemoryKeyValueStores : KeyValueStores` (tests, and desktop until 2c).
- Android: `class AndroidKeyValueStores(context: Context)` (opens `context.getSharedPreferences(name, MODE_PRIVATE)`, so existing files are read as they are), `class AndroidAppDirectories(context: Context)` (`filesDir`, `cacheDir`), and a `LogSink` forwarding to the logcat function already used by the app.

- [ ] **Step 1: Write the failing tests.** `InMemoryKeyValueStoreTest`: `returns defaults for missing keys`, `edit writes every type and remove deletes`, `clear empties the store`, `string sets are copied, not shared` (mutating the set passed to `putStringSet` does not change the stored value), `stores with different names are independent`. `LogTest`: `logcat forwards priority, class name and message to the sink`, `message lambda is not evaluated when the sink is the default`.
- [ ] **Step 2: Run them, expect FAIL** (`./gradlew :platform-api:test`, module missing).
- [ ] **Step 3: Implement** the interfaces and in-memory stores, then the Android classes and their Injekt registration (`KeyValueStores`, `AppDirectories`) and the sink installation at the start of `App.onCreate`.
- [ ] **Step 4: Run** `./gradlew :platform-api:test :app:compileDebugKotlin`. Expected: PASS, app compiles.
- [ ] **Step 5: Guard.** `./gradlew -q :app:dependencies --configuration releaseRuntimeClasspath > deps.txt && node tools/apk-guard/check.js --deps deps.txt --baseline tools/apk-guard/android-runtime-artifacts.txt`. Expected: "none new".
- [ ] **Step 6: Commit.** `git commit -m "feat(platform): interfaces communes reglages, dossiers et journal"`

### Task 2: `social-core` module and the code that needs nothing from the platform

**Files:**
- Create: `social-core/build.gradle.kts`
- Modify: `settings.gradle.kts`, `app/build.gradle.kts` (`implementation(projects.socialCore)`)
- Move (`git mv` from `app/src/main/java/eu/kanade/tachiyomi/data/social/` to `social-core/src/main/kotlin/eu/kanade/tachiyomi/data/social/`, same relative path): `WorkSourceRef.kt`, `audience/AudiencePolicy.kt`, `identity/WorkIdentity.kt`, `activity/SocialActivity.kt`, `activity/ActivityFeedStore.kt`, `home/HomeThreads.kt`, `home/HomeRoomModel.kt`, `home/WorkMentions.kt`, `home/ExtraContent.kt`, `matrix/SocialMatrixContracts.kt`, `matrix/RoomIdentity.kt`, `matrix/MomentPayload.kt`, `matrix/MatrixSessionManager.kt`, `matrix/PendingMatrixSessionManager.kt`, every `matrix/session/*` file except `PersistentSessionCredentialStore.kt`, `matrix/room/MatrixRoomTransport.kt`, `RoomBindingStore.kt`, `InMemoryRoomBindingStore.kt`, `RoomSourceReader.kt`, `matrix/timeline/*`, `matrix/command/*`, `matrix/push/PushRegistrar.kt`, `InMemoryPushRegistrar.kt`, `RustPushRegistrar.kt`, `story/StoryModels.kt`, `story/StoryRules.kt`, `story/ThemeResolver.kt`. Before moving each file, check it has no `android`, `androidx`, `tachiyomi.core`, `tachiyomi.domain`, `eu.kanade.tachiyomi.ui` or `extension` import; a file that does waits for Task 3 or 4.
- Move the matching tests from `app/src/test/java/eu/kanade/tachiyomi/data/social/` to `social-core/src/test/kotlin/...`, fakes included.

**Interfaces:**
- Consumes: `platform-api` (Task 1) for `logcat`.
- Produces: `:social-core` with `api(projects.platformApi)`, `compileOnly` and `testImplementation` on the Matrix API.

- [ ] **Step 1: Write `social-core/build.gradle.kts`.** `kotlin("jvm")`, `kotlin("plugin.serialization")`, toolchain 17. Matrix API: a task `extractMatrixApi` resolves `org.matrix.rustcomponents:sdk-android:<version from libs.matrix.sdk.android>@aar` through a detached configuration and copies its `classes.jar` to `build/matrix-api/sdk-android-classes.jar`; that file is `compileOnly` and `testImplementation`, with `libs.jna` as `compileOnly`/`testImplementation`. Dependencies: `api(projects.platformApi)`, `implementation` of coroutines core, serialization json and OkHttp (versions from the existing catalogs), tests with `libs.bundles.test` and coroutines test.
- [ ] **Step 2: Move the files and tests** listed above; replace `tachiyomi.core.common.util.system.logcat` imports by `shiro.platform.logcat` (and `logcat.LogPriority` by `shiro.platform.LogPriority`) in moved files only.
- [ ] **Step 3: Run** `./gradlew :social-core:test :app:compileDebugKotlin`. Expected: the moved tests pass in their new module with the same count as before the move in `app`; app compiles.
- [ ] **Step 4: Guard** as in Task 1. Expected: "none new".
- [ ] **Step 5: Commit.** `git commit -m "refactor(social): module social-core, premiere partie du code partage"`

### Task 3: services that only needed SharedPreferences, files or a URI

**Files:**
- Modify then move to `social-core`: `activity/SocialActivityService.kt`, `friends/SocialInviteMonitor.kt`, `friends/SocialFriends.kt`, `friends/SocialFriendInviteAccepter.kt`, `friends/SocialFriendRemover.kt`, `home/HomeRoomService.kt`, `home/RoomNotificationLevels.kt`, `home/ThreadSubscriptions.kt`, `matrix/sync/SocialNotificationCursor.kt`, `status/SocialStatusService.kt`, `story/SocialStoryService.kt`, `story/AnimeThemesClient.kt`, `matrix/room/PersistentRoomBindingStore.kt`, `matrix/session/PersistentSessionCredentialStore.kt`, `matrix/media/SocialMediaLoader.kt`, with their tests.
- Modify: the Injekt registrations of these classes in `app`.

**Interfaces:**
- Consumes: `KeyValueStores`, `AppDirectories`, `logcat` (Task 1).
- Changes: each class takes `stores: KeyValueStores` (and `dirs: AppDirectories` when it used `filesDir`/`cacheDir`) instead of `Context`, and opens exactly the preferences name it used before. `android.net.Uri` becomes `java.net.URI`; `android.util.LruCache` becomes a small `SimpleLruCache<K, V>(maxSize: Int)` in `social-core` (`LinkedHashMap` in access order). `AnimeThemesClient` takes an `OkHttpClient` instead of `NetworkHelper`.
- Where a class used `SocialNotificationHelper` / `SocialNotificationState`, or `GetLibraryAnime` / `GetLibraryManga`, leave it for Task 4.

- [ ] **Step 1: Write the failing tests** for the new seams: `SimpleLruCacheTest` (`evicts the least recently used entry`, `get refreshes an entry`), and for two services with existing state, a test opening an `InMemoryKeyValueStores`, writing the values the old code wrote under the old keys, and checking the service reads them back: `ThreadSubscriptionsTest.reads subscriptions stored by the previous version`, `RoomNotificationLevelsTest.reads levels stored by the previous version` (keys taken from the current code).
- [ ] **Step 2: Run them, expect FAIL.**
- [ ] **Step 3: Change the constructors, move the files, update the Injekt registrations** (`AndroidKeyValueStores`, `AndroidAppDirectories`, the app's OkHttp client).
- [ ] **Step 4: Run** `./gradlew :social-core:test :app:compileDebugKotlin` and the guard. Expected: PASS, "none new".
- [ ] **Step 5: Commit.** `git commit -m "refactor(social): services sociaux sans Context, deplaces dans social-core"`

### Task 4: what touches the platform, behind interfaces

**Files:**
- Create in `social-core` (package `eu.kanade.tachiyomi.data.social.platform`): `SocialNotifier.kt`, `LibraryWorks.kt`, `AvatarImageProcessor.kt`, `MatrixStoreKeys.kt`
- Create in `app` (package `eu.kanade.tachiyomi.data.social.android`): `AndroidSocialNotifier.kt`, `AndroidLibraryWorks.kt`; make `SocialAvatarImageProcessor` implement `AvatarImageProcessor` and `MatrixStoreKeyProvider` implement `MatrixStoreKeys` (both stay in `app`)
- Modify then move to `social-core`: `home/LibraryRoomService.kt`, `matrix/RustMatrixClientFactory.kt`, `matrix/sync/SocialLiveListener.kt`, `SocialMessageNotifier.kt`, `SocialStoryNotifier.kt`, `matrix/room/RustMatrixRoomTransport.kt`, `SocialRoomService.kt`, `matrix/directory/*`, `matrix/profile/SocialOwnProfile.kt`, `SocialProfileEditor.kt`, `matrix/media/SocialAvatarLoader.kt`, `matrix/inbox/*`, `matrix/catalog/*`, with their tests, and whatever Task 2 or 3 left behind except the list below.
- Stays in `app`, Android only: `matrix/sync/MatrixSyncService.kt`, `matrix/push/ShiroFirebase.kt`, `ShiroMessagingService.kt`, `SocialPushManager.kt`, `matrix/profile/SocialAvatarImageProcessor.kt`, `matrix/MatrixStoreKeyProvider.kt`, `WorkSourceRefs.kt`, `ExtensionInstallHelper.kt`.

**Interfaces (produces):** each interface lists exactly the operations the moved code calls today, named after what they do for the user:
- `SocialNotifier`: the calls the notifiers, `SocialInviteMonitor`, `SocialActivityService` and `MatrixSyncService` make on `SocialNotificationHelper` and `SocialNotificationState` (read them, one method each).
- `LibraryWorks`: `suspend fun animeInLibrary(): List<LibraryWork>` and `suspend fun mangaInLibrary(): List<LibraryWork>`, where `data class LibraryWork` carries only the `Anime`/`Manga` fields the two services read.
- `AvatarImageProcessor`: the method(s) `SocialProfileEditor` / `SocialOwnProfile` call, taking and returning bytes or `java.net.URI`, never `Bitmap`.
- `MatrixStoreKeys`: the method(s) `RustMatrixClientFactory` calls on `MatrixStoreKeyProvider`.

- [ ] **Step 1: Write the failing tests**: `LibraryRoomServiceTest.publishes the works returned by LibraryWorks` with a fake `LibraryWorks`; `SocialMessageNotifierTest.notifies once per new message` with a recording fake `SocialNotifier` (cases taken from the current behaviour of the notifier).
- [ ] **Step 2: Run them, expect FAIL.**
- [ ] **Step 3: Extract the interfaces, write the Android implementations, change constructors, move the files, update Injekt.**
- [ ] **Step 4: Check nothing Android is left in `social-core`.** Run: `grep -rnE "^import (android|androidx|tachiyomi\.(core|domain)|eu\.kanade\.tachiyomi\.(ui|extension|network))" social-core/src` Expected: no output. `app/src/main/java/eu/kanade/tachiyomi/data/social/` holds only the files listed as staying.
- [ ] **Step 5: Run** `./gradlew :social-core:test :platform-api:test :app:testDebugUnitTest :app:compileDebugKotlin` and the guard. Expected: PASS, "none new".
- [ ] **Step 6: Commit.** `git commit -m "refactor(social): notifications, bibliotheque, avatars et cle du store derriere des interfaces"`

### Task 5: Android release check

**Files:** none changed unless the check finds something.

- [ ] **Step 1: Build the release APK** (`./gradlew :app:assembleRelease`) and run the guard with `--apk` on the arm64-v8a APK and `--reference-bytes 84065313`. Expected: "none new", size within 1 %.
- [ ] **Step 2: The author installs it over 0.23.0** without signing out, and checks: still signed in; friends list; activity; a series thread with its moments; a moment from an unseen episode stays hidden; a story with its opening; a notification for a new message; the library room still updates after adding a series. The author reports, Claude does not run adb tests unless asked.
- [ ] **Step 3: Record the result** in the ledger; fix anything found with a failing test first, then commit. `git commit -m "fix(social): ..."` only if needed.
