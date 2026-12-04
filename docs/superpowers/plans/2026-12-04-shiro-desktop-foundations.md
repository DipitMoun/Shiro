# Shiro Desktop Foundations Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship a first Shiro desktop app (Windows, macOS, Linux) that opens with the Shiro look and tells the user when a newer version is out, built and attached to each GitHub release by CI, while proving the Android APK did not get heavier.

**Architecture:** A new `desktop` Gradle module (Kotlin JVM + Compose Multiplatform) lives next to `app`; Android never depends on it. The version number moves to `gradle.properties` so both apps share it. A GitHub Actions workflow builds the four installers when a release is published and attaches them with a `desktop.json` manifest that the desktop app reads. A second workflow guards the Android APK (new runtime artifacts, size over +1 %). Turning the shared modules multiplatform starts with Step 2 (Social), where the first code actually moves; Foundations only lays the build, packaging and release pieces both steps rely on.

**Tech Stack:** Kotlin 2.4.0, Compose Multiplatform 1.12.2 (desktop), kotlinx-serialization, OkHttp 5.4.0, JUnit 5 + Kotest assertions, Node 24 for release tooling (`node:test`), GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-04-shiro-desktop-design.md` (step 1 "Foundations", plus the "Calls made while writing" and "Answers from the author" sections).

## Global Constraints

- The Android APK must not get heavier: no dependency added to `app` or to any module `app` depends on. Desktop-only libraries go in `desktop` only.
- CI fails if the Android release runtime classpath gains an artifact the previous release did not have, or if the arm64-v8a APK grows by more than 1 % over the previous release (0.23.0 arm64 asset: 84,065,313 bytes).
- One version number for both apps; desktop and Android share tags `v<versionName>`.
- `releases/latest/download/latest.json` must keep working for Android: the desktop workflow only adds assets to an existing release, it never creates or re-flags releases.
- The Android GitHub-API update fallback may only pick `.apk` assets.
- Installers ship unsigned; each release links a short install guide for macOS and Windows warnings.
- Targets: Windows x64 (MSI), macOS arm64 and x64 (DMG), Linux x64 (DEB).
- No API key in the desktop app; no backend beyond the existing Workers.
- Commit messages: plain ASCII, no em-dash, no backticks, no Co-Authored-By or "Generated with" lines. Work on branch `desktop/foundations` from `main`.
- User-facing text is French, written plainly (no marketing tone).

## Review Focus

1. **Offline or broken update check**: no network, HTTP 404 (release without `desktop.json`), or malformed JSON must leave the app usable with no banner and no crash. Pinned in Task 3.
2. **Platform with no installer** (Windows arm64, Linux arm64): an available update must still be announced, linking to the release page instead of a file. Pinned in Task 3.
3. **macOS rejects versions starting with 0**: jpackage refuses `0.23.0` for DMG; packaging must use `1.0.<versionCode>` while the app shows `versionName`. Pinned in Task 4 (packaging) and Task 1 (generated build info).
4. **Tag and version out of sync**: a release tag that does not match `shiro.versionName` must stop the desktop workflow before building. Pinned in Task 5.
5. **Release without an arm64 APK when guarding size**: the guard must fail with a clear message instead of passing silently. Pinned in Task 6.

---

### Task 1: Shared version number and the empty desktop module

**Files:**
- Modify: `gradle.properties` (add two properties)
- Modify: `app/build.gradle.kts:86-87`
- Modify: `gradle/libs.versions.toml` (plugin and libraries below)
- Modify: `build.gradle.kts` (root, `apply false` for the Compose plugin)
- Modify: `settings.gradle.kts` (`include(":desktop")`)
- Create: `desktop/build.gradle.kts`
- Create: `desktop/src/main/kotlin/shiro/desktop/Main.kt`
- Test: `desktop/src/test/kotlin/shiro/desktop/BuildInfoTest.kt`
- Modify: `tools/release/README.md` (step 1 now points at `gradle.properties`)

**Interfaces:**
- Produces: `object BuildInfo { const val VERSION_NAME: String; const val VERSION_CODE: Int; const val DESKTOP_MANIFEST_URL: String; const val RELEASES_PAGE_URL: String }` in package `shiro.desktop`, generated at build time into `desktop/build/generated/buildinfo/shiro/desktop/BuildInfo.kt`.
- Produces: Gradle properties `shiro.versionCode` and `shiro.versionName`, read by `app` and `desktop`.

- [ ] **Step 1: Create branch `desktop/foundations` from `main`.**

- [ ] **Step 2: Move the version to `gradle.properties`.** Add `shiro.versionCode=166` and `shiro.versionName=0.23.0`. In `app/build.gradle.kts` replace the literals with `providers.gradleProperty("shiro.versionCode").get().toInt()` and `providers.gradleProperty("shiro.versionName").get()`.

- [ ] **Step 3: Check Android still reports the same version.**

Run: `./gradlew :app:assembleDebug` then read `app/build/outputs/apk/debug/output-metadata.json`.
Expected: `"versionCode": 166`, `"versionName": "0.23.0-<commitCount>"` (debug suffix unchanged).

- [ ] **Step 4: Declare the desktop toolchain in the catalog.** In `gradle/libs.versions.toml`: version `jetbrains-compose = "1.12.2"`, plugin `jetbrains-compose = { id = "org.jetbrains.compose", version.ref = "jetbrains-compose" }`, library `kotlinx-coroutines-swing = "org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2"`. Root `build.gradle.kts`: `alias(libs.plugins.jetbrains.compose) apply false`. `settings.gradle.kts`: `include(":desktop")`.

- [ ] **Step 5: Write the failing test** `BuildInfoTest`:

```kotlin
@Test fun `version comes from gradle properties`() {
    BuildInfo.VERSION_NAME shouldBe "0.23.0"
    BuildInfo.VERSION_CODE shouldBe 166
}
@Test fun `manifest is the desktop json of the latest release`() {
    BuildInfo.DESKTOP_MANIFEST_URL shouldBe "https://github.com/DipitMoun/Shiro/releases/latest/download/desktop.json"
    BuildInfo.RELEASES_PAGE_URL shouldBe "https://github.com/DipitMoun/Shiro/releases/latest"
}
```

- [ ] **Step 6: Run it to verify it fails.**

Run: `./gradlew :desktop:test`
Expected: FAIL (module or `BuildInfo` missing).

- [ ] **Step 7: Create `desktop/build.gradle.kts`.** Plugins: `kotlin("jvm")`, `kotlin("plugin.compose")`, `kotlin("plugin.serialization")`, `alias(libs.plugins.jetbrains.compose)` (no versions on the Kotlin ones: buildSrc puts Kotlin 2.4.0 on the classpath). Dependencies: `compose.desktop.currentOs`, `compose.material3`, `libs.kotlinx.coroutines.swing`, `kotlinx.serialization.json`, `libs.okhttp.core`; tests: `libs.bundles.test`, `kotlinx.coroutines.test`, `useJUnitPlatform()`. JVM toolchain 17. A `generateBuildInfo` task writes `BuildInfo.kt` from the two Gradle properties and the two URLs above into `build/generated/buildinfo`, registered as a source dir and run before `compileKotlin`. `compose.desktop.application.mainClass = "shiro.desktop.MainKt"` (packaging settings come in Task 4).

- [ ] **Step 8: Create `Main.kt`** with `fun main() = application { Window(onCloseRequest = ::exitApplication, title = "Shiro") { } }` (content comes in Task 2).

- [ ] **Step 9: Run the test to verify it passes, and check the window opens.**

Run: `./gradlew :desktop:test` then `./gradlew :desktop:run`
Expected: test PASS; an empty window titled "Shiro" opens and closes cleanly.

- [ ] **Step 10: Check the Android build did not pick up anything.**

Run: `./gradlew :app:dependencies --configuration releaseRuntimeClasspath > before-after.txt` on `main` and on the branch, diff the two.
Expected: no difference.

- [ ] **Step 11: Update `tools/release/README.md` step 1** to say: bump `shiro.versionCode` and `shiro.versionName` in `gradle.properties`.

- [ ] **Step 12: Commit.** `git commit -m "build(desktop): shared version in gradle.properties, empty desktop module"`

### Task 2: The Shiro window

**Files:**
- Create: `desktop/src/main/kotlin/shiro/desktop/ui/ShiroTheme.kt`
- Create: `desktop/src/main/kotlin/shiro/desktop/ui/HomeScreen.kt`
- Create: `desktop/src/main/resources/shiro-logo.png` (copy of `.github/assets/logo.png`, 512 px)
- Modify: `desktop/src/main/kotlin/shiro/desktop/Main.kt`

**Interfaces:**
- Consumes: `BuildInfo` (Task 1).
- Produces: `@Composable fun ShiroTheme(content: @Composable () -> Unit)`; `@Composable fun HomeScreen()` (Task 3 adds the update banner parameters).

- [ ] **Step 1: `ShiroTheme`**: Material 3 dark scheme with background and surface `#0B0E12`, onBackground `#F0F4F8`, secondary text `#98A4B3`, primary `#F0F4F8`, error `#B3261E`. No gradient.

- [ ] **Step 2: `HomeScreen`**: centred column: logo 120 dp, "Shiro" (32 sp, semi-bold), "Version ordinateur ${BuildInfo.VERSION_NAME}" (14 sp, `#98A4B3`), then "Cette première version pose les bases. Les amis, les fils et les moments arrivent dans la prochaine." (14 sp, max width 420 dp, centred).

- [ ] **Step 3: Wire it in `Main.kt`**: window 1100×720 dp, minimum 800×560, icon `painterResource("shiro-logo.png")`, `ShiroTheme { HomeScreen() }`.

- [ ] **Step 4: Look at it.**

Run: `./gradlew :desktop:run`
Expected: ink background, logo, name, version line, sentence; taskbar icon is the Shiro logo.

- [ ] **Step 5: Commit.** `git commit -m "feat(desktop): Shiro home window"`

### Task 3: Update check

**Files:**
- Create: `desktop/src/main/kotlin/shiro/desktop/update/DesktopManifest.kt`
- Create: `desktop/src/main/kotlin/shiro/desktop/update/UpdateChecker.kt`
- Modify: `desktop/src/main/kotlin/shiro/desktop/Main.kt`
- Modify: `desktop/src/main/kotlin/shiro/desktop/ui/HomeScreen.kt` (becomes `HomeScreen(update: UpdateResult?, onDownload: (String) -> Unit)`)
- Test: `desktop/src/test/kotlin/shiro/desktop/update/UpdateCheckerTest.kt`

**Interfaces:**
- Consumes: `BuildInfo` (Task 1), `HomeScreen` (Task 2).
- Produces:
  - `@Serializable data class DesktopManifest(val versionCode: Int, val versionName: String, val notes: String = "", val downloads: Map<String, String> = emptyMap())`. Keys of `downloads`: `windows-x64`, `macos-arm64`, `macos-x64`, `linux-x64`. Task 5 writes this file.
  - `fun platformKey(osName: String, osArch: String): String?` maps `System.getProperty("os.name")` / `os.arch` to one of the keys above, `null` otherwise (`amd64` and `x86_64` mean x64; `aarch64` means arm64).
  - `sealed interface UpdateResult { data object UpToDate; data class Available(val versionName: String, val notes: String, val downloadUrl: String); data class Failed(val reason: String) }`
  - `class UpdateChecker(private val fetchText: suspend (url: String) -> String, private val manifestUrl: String, private val currentVersionCode: Int, private val platform: String?, private val releasesPageUrl: String) { suspend fun check(): UpdateResult }`

- [ ] **Step 1: Write the failing tests** (manifest JSON built in the test, `fetchText` is a lambda):

```kotlin
@Test fun `newer version with an installer for this platform`() =
    checker(manifest(versionCode = 167, downloads = mapOf("windows-x64" to "https://x/shiro-0.23.1-windows-x64.msi")), platform = "windows-x64")
        .check() shouldBe UpdateResult.Available("0.23.1", "", "https://x/shiro-0.23.1-windows-x64.msi")
@Test fun `same version is up to date`()          // versionCode 166 -> UpToDate
@Test fun `older manifest is up to date`()        // versionCode 150 -> UpToDate
@Test fun `newer version without installer for this platform links the release page`()
    // platform "linux-arm64" or null -> Available(..., downloadUrl = "https://github.com/DipitMoun/Shiro/releases/latest")
@Test fun `network error gives Failed`()          // fetchText throws IOException -> Failed
@Test fun `missing desktop json gives Failed`()   // fetchText throws an exception carrying HTTP 404 -> Failed
@Test fun `malformed json gives Failed`()         // fetchText returns "<html>" -> Failed
@Test fun `platform keys`() {
    platformKey("Windows 11", "amd64") shouldBe "windows-x64"
    platformKey("Mac OS X", "aarch64") shouldBe "macos-arm64"
    platformKey("Mac OS X", "x86_64") shouldBe "macos-x64"
    platformKey("Linux", "amd64") shouldBe "linux-x64"
    platformKey("Linux", "aarch64") shouldBe null
}
```

- [ ] **Step 2: Run them to verify they fail.**

Run: `./gradlew :desktop:test --tests "shiro.desktop.update.*"`
Expected: FAIL (classes missing).

- [ ] **Step 3: Implement `DesktopManifest.kt` and `UpdateChecker.kt`.** JSON with `ignoreUnknownKeys = true`. Any exception from fetching or parsing becomes `Failed(message)`; nothing is rethrown.

- [ ] **Step 4: Run the tests to verify they pass.**

Run: `./gradlew :desktop:test`
Expected: PASS.

- [ ] **Step 5: Banner and wiring.** `HomeScreen(update, onDownload)`: when `update` is `UpdateResult.Available`, a bar pinned to the top reads "Shiro ${versionName} est disponible." with a text button "Télécharger" calling `onDownload(downloadUrl)`; nothing for the other results. In `Main.kt`, production `fetchText` uses one `OkHttpClient` (10 s timeouts, non-2xx throws `IOException("HTTP <code>")`), runs once at start in a `LaunchedEffect` on `Dispatchers.IO`; `onDownload` opens the URL with `java.awt.Desktop.getDesktop().browse(URI(url))`.

- [ ] **Step 6: Check against the real release.**

Run: `./gradlew :desktop:run`
Expected: no banner and no crash (the 0.23.0 release has no `desktop.json` yet, so the check fails quietly).

- [ ] **Step 7: Commit.** `git commit -m "feat(desktop): update check against desktop.json"`

### Task 4: Installers

**Files:**
- Modify: `desktop/build.gradle.kts` (`nativeDistributions`)
- Create: `desktop/icons/shiro.png` (512 px, same as the logo) and `desktop/icons/shiro.ico` (made with `ffmpeg -i desktop/icons/shiro.png -vf scale=256:256 desktop/icons/shiro.ico`)
- Modify: `.gitignore` (add `desktop/icons/shiro.icns`, generated on macOS in CI)

**Interfaces:**
- Produces: Gradle tasks `:desktop:packageMsi`, `:desktop:packageDmg`, `:desktop:packageDeb` writing to `desktop/build/compose/binaries/main/{msi,dmg,deb}/`.

- [ ] **Step 1: Configure `nativeDistributions`**: `targetFormats(Dmg, Msi, Deb)`; `packageName = "Shiro"`; `packageVersion = "1.0.${versionCode}"` (jpackage rejects a major version of 0 on macOS; the app itself shows `versionName`); `vendor = "DipitMoun"`; `description = "Anime, manga and Telegram channels with friends"`; `windows { menu = true; shortcut = true; perUserInstall = true; upgradeUuid = "6270a8e8-2db3-4356-8d6c-dea8980bb798"; iconFile = icons/shiro.ico }`; `macOS { bundleID = "io.github.DipitMoun.shiro.desktop"; iconFile = icons/shiro.icns only if the file exists }`; `linux { packageName = "shiro"; iconFile = icons/shiro.png }`. JVM modules: run `./gradlew :desktop:suggestRuntimeModules` and set `modules(...)` to its output.

- [ ] **Step 2: Build the Windows installer locally.**

Run: `./gradlew :desktop:packageMsi`
Expected: `desktop/build/compose/binaries/main/msi/Shiro-1.0.166.msi` exists. Installing it without admin rights puts Shiro in the Start menu with the Shiro icon, and it opens the home window. Uninstall afterwards.

- [ ] **Step 3: Commit.** `git commit -m "build(desktop): MSI, DMG and DEB packaging"`

### Task 5: Release workflow and desktop.json

**Files:**
- Create: `tools/release/make-desktop-json.js`
- Test: `tools/release/make-desktop-json.test.js`
- Create: `.github/workflows/desktop-release.yml`
- Create: `docs/desktop/INSTALLER.md`
- Modify: `tools/release/README.md` (desktop section)

**Interfaces:**
- Consumes: `DesktopManifest` JSON shape (Task 3), packaging tasks (Task 4).
- Produces: `buildDesktopManifest({ versionName, versionCode, notes, files, baseUrl }) -> object` exported from `make-desktop-json.js`, where `files` are the installer file names; CLI `node tools/release/make-desktop-json.js --dir <folder> --version-name 0.23.1 --version-code 167 [--notes-file WHATS-NEW.md] [--base-url URL]` writes `<folder>/desktop.json`. Installer names: `shiro-<versionName>-windows-x64.msi`, `shiro-<versionName>-macos-arm64.dmg`, `shiro-<versionName>-macos-x64.dmg`, `shiro-<versionName>-linux-x64.deb`.

- [ ] **Step 1: Write the failing tests** with `node:test`:

```js
test("maps installer names to platform keys", () => {
  const m = buildDesktopManifest({ versionName: "0.23.1", versionCode: 167, notes: "", baseUrl: "https://github.com/DipitMoun/Shiro/releases/download/v0.23.1",
    files: ["shiro-0.23.1-windows-x64.msi", "shiro-0.23.1-macos-arm64.dmg", "shiro-0.23.1-macos-x64.dmg", "shiro-0.23.1-linux-x64.deb"] });
  assert.deepEqual(m.downloads, {
    "windows-x64": "https://github.com/DipitMoun/Shiro/releases/download/v0.23.1/shiro-0.23.1-windows-x64.msi",
    "macos-arm64": ".../shiro-0.23.1-macos-arm64.dmg", "macos-x64": ".../shiro-0.23.1-macos-x64.dmg", "linux-x64": ".../shiro-0.23.1-linux-x64.deb" });
  assert.equal(m.versionCode, 167);
});
test("a missing installer is simply absent", () => { /* only the .msi -> downloads has one key */ });
test("files of another version are ignored", () => { /* shiro-0.23.0-windows-x64.msi with versionName 0.23.1 -> no key */ });
test("notes come from the first Quoi de neuf section", () => { /* same extraction as make-release.js */ });
```

- [ ] **Step 2: Run them to verify they fail.**

Run: `node --test tools/release/make-desktop-json.test.js`
Expected: FAIL (module missing).

- [ ] **Step 3: Implement `make-desktop-json.js`**, reusing the notes extraction of `make-release.js` (move its `notes()` into a small shared `tools/release/notes.js` and require it from both).

- [ ] **Step 4: Run the tests to verify they pass.**

Run: `node --test tools/release/make-desktop-json.test.js && node tools/release/selftest.js`
Expected: PASS, and the existing selftest still passes.

- [ ] **Step 5: Write `desktop-release.yml`.**
  - Triggers: `release: types: [published]` and `workflow_dispatch` with inputs `tag` and `publish` (boolean, default true; release events always publish). Permissions: `contents: write`.
  - Job `check`: checks out the release tag on release events, and the ref the workflow was started from on manual runs (so a branch can be tried before any release), reads `shiro.versionName` and `shiro.versionCode` from `gradle.properties`, fails with "Tag vX does not match shiro.versionName Y" when `tag != "v" + versionName`. Exposes both as outputs.
  - Job `package` (needs `check`), matrix: `windows-latest` → `packageMsi`, key `windows-x64`; `macos-15` → `packageDmg`, key `macos-arm64`; `macos-15-intel` → `packageDmg`, key `macos-x64` (check the Intel runner label is still offered when implementing; if not, drop this entry and note it in the release guide); `ubuntu-22.04` → `packageDeb`, key `linux-x64`. JDK 17 Temurin, `gradle/actions/setup-gradle`. macOS jobs first build `desktop/icons/shiro.icns` from `shiro.png` with `sips` and `iconutil`. Renames the output to `shiro-<versionName>-<key>.<ext>` and uploads it as an artifact.
  - Job `publish` (needs `package`, skipped when `publish` is false): downloads all artifacts into `out/`, runs `make-desktop-json.js --dir out --version-name ... --version-code ...`, then `gh release upload <tag> out/* --clobber`. It never runs `gh release edit` or `create`.

- [ ] **Step 6: Write `docs/desktop/INSTALLER.md`** (French), three short sections:
  - Windows: open the `.msi`; if Windows shows "Windows a protégé votre ordinateur", click "Informations complémentaires" then "Exécuter quand même".
  - macOS: open the `.dmg`, drag Shiro into Applications; the first time, if macOS refuses to open it, go to Réglages Système > Confidentialité et sécurité and click "Ouvrir quand même". Pick `macos-arm64` for Apple chips (M1 and later), `macos-x64` for older Intel Macs.
  - Linux: `sudo apt install ./shiro-<version>-linux-x64.deb`.
  - One line at the top: the installers are not signed because Shiro is a free personal project; the code is public on GitHub.

- [ ] **Step 7: Add a "Version ordinateur" section to `tools/release/README.md`**: publishing the release as usual starts the workflow; after it finishes the release has four installers and `desktop.json`; add a link to `docs/desktop/INSTALLER.md` in the release notes.

- [ ] **Step 8: Dry run on CI without touching any release.** Push the branch and run the workflow by hand with `tag = v0.23.0`, `publish = false`, then once with `tag = v0.0.0`.

Expected: first run builds four artifacts named `shiro-0.23.0-<key>.<ext>` and skips `publish`; second run stops in `check` with the mismatch message.

- [ ] **Step 9: Commit.** `git commit -m "ci(desktop): build installers on release and publish desktop.json"`

### Task 6: Android guard (dependencies and APK size)

**Files:**
- Create: `tools/apk-guard/check.js`
- Test: `tools/apk-guard/check.test.js`
- Create: `tools/apk-guard/android-runtime-artifacts.txt` (generated baseline, committed)
- Create: `.github/workflows/android-guard.yml`

**Interfaces:**
- Produces, exported from `check.js`: `parseArtifacts(gradleDependenciesText) -> string[]` (sorted unique `group:artifact`, project modules and version numbers dropped); `newArtifacts(current, baseline) -> string[]`; `sizeVerdict(apkBytes, referenceBytes, maxGrowth = 0.01) -> { ok: boolean, growth: number }`. CLI: `node tools/apk-guard/check.js --deps deps.txt --baseline tools/apk-guard/android-runtime-artifacts.txt --apk <path> --reference-bytes <n>`; `--write-baseline` rewrites the baseline from `--deps`.

- [ ] **Step 1: Write the failing tests:**

```js
test("parses group:artifact from gradle dependencies output", () => {
  const text = "+--- com.squareup.okhttp3:okhttp:5.4.0\n|    \\--- com.squareup.okio:okio:3.9.0 -> 3.10.2\n+--- project :core:common\n\\--- org.jsoup:jsoup:1.18.1 (*)";
  assert.deepEqual(parseArtifacts(text), ["com.squareup.okhttp3:okhttp", "com.squareup.okio:okio", "org.jsoup:jsoup"]);
});
test("reports artifacts missing from the baseline", () => {
  assert.deepEqual(newArtifacts(["a:b", "c:d"], ["a:b"]), ["c:d"]);
});
test("a version bump of a known artifact is not new", () => { /* same group:artifact, other version -> [] */ });
test("growth up to 1 percent passes", () => {
  assert.equal(sizeVerdict(84_905_966, 84_065_313).ok, true);   // +1.0 %
  assert.equal(sizeVerdict(84_906_000, 84_065_313).ok, false);
});
test("missing reference size fails", () => {
  assert.throws(() => sizeVerdict(84_000_000, NaN), /reference/);
});
```

- [ ] **Step 2: Run them to verify they fail.**

Run: `node --test tools/apk-guard/check.test.js`
Expected: FAIL.

- [ ] **Step 3: Implement `check.js`.** Exit code 1 with a message listing new artifacts, or the growth percentage, or "No arm64-v8a APK in the latest release, cannot compare size".

- [ ] **Step 4: Run the tests to verify they pass.**

Run: `node --test tools/apk-guard/check.test.js`
Expected: PASS.

- [ ] **Step 5: Generate the baseline from the current Android build.**

Run: `./gradlew :app:dependencies --configuration releaseRuntimeClasspath > deps.txt && node tools/apk-guard/check.js --deps deps.txt --write-baseline --baseline tools/apk-guard/android-runtime-artifacts.txt`
Expected: the baseline lists the current artifacts, one per line.

- [ ] **Step 6: Write `android-guard.yml`**: on push to any branch and on pull requests; JDK 17; `./gradlew :app:assembleRelease`; the dependencies report as in Step 5; reference size from `gh api repos/DipitMoun/Shiro/releases/latest --jq '.assets[] | select(.name | endswith("-arm64-v8a.apk")) | .size'`; then the check against `app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk`.

- [ ] **Step 7: Verify locally that the guard passes on the branch and fails on a planted change.**

Run the CLI with the local release APK and `--reference-bytes 84065313`.
Expected: pass. Then add a line `com.example:fake` to a copy of `deps.txt`: the check fails and names `com.example:fake`.

- [ ] **Step 8: Commit.** `git commit -m "ci(android): guard runtime artifacts and APK size"`

### Task 7: Android update fallback only takes APKs

**Files:**
- Modify: `data/src/main/java/tachiyomi/data/release/ReleaseServiceImpl.kt:37-43`
- Modify: `data/build.gradle.kts` (add `testImplementation(libs.bundles.test)` and `useJUnitPlatform()` if absent)
- Test: `data/src/test/java/tachiyomi/data/release/ReleaseServiceImplTest.kt`

**Interfaces:**
- Produces: `internal fun pickApkAsset(assets: List<Pair<String, String>>, abi: String): String?` in the companion of `ReleaseServiceImpl` (asset name to download link); `getDownloadLink` calls it with `Build.SUPPORTED_ABIS[0]`.

- [ ] **Step 1: Write the failing tests:**

```kotlin
@Test fun `picks the asset of the device abi`() =
    pickApkAsset(listOf("shiro-0.23.1-arm64-v8a.apk" to "A", "shiro-0.23.1-armeabi-v7a.apk" to "B"), "arm64-v8a") shouldBe "A"
@Test fun `never offers a desktop installer`() =
    pickApkAsset(listOf("shiro-0.23.1-windows-x64.msi" to "M", "desktop.json" to "J", "latest.json" to "L"), "arm64-v8a") shouldBe null
@Test fun `falls back to an apk without abi`() =
    pickApkAsset(listOf("shiro-0.23.1.apk" to "U", "shiro-0.23.1-linux-x64.deb" to "D"), "arm64-v8a") shouldBe "U"
```

- [ ] **Step 2: Run them to verify they fail.**

Run: `./gradlew :data:testDebugUnitTest --tests "tachiyomi.data.release.*"`
Expected: FAIL.

- [ ] **Step 3: Implement `pickApkAsset`**: only names ending in `.apk` are considered, then the existing ABI match, then an `.apk` without ABI.

- [ ] **Step 4: Run them to verify they pass.**

Run: same command.
Expected: PASS.

- [ ] **Step 5: Commit.** `git commit -m "fix(update): GitHub fallback only offers apk assets"`

---

After Task 7: the author reviews the branch, then decides when to merge into `main`. The first release made after the merge (version bump in `gradle.properties`, usual Android publishing) starts `desktop-release.yml`, and its release notes link `docs/desktop/INSTALLER.md`.
