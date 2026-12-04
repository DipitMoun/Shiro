# Shiro Desktop Social, part 2a: Matrix SDK on the JVM — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The desktop app can load the same Matrix Rust SDK as Android (same commit, same Kotlin API) on Windows x64, macOS arm64, macOS x64 and Linux x64.

**Architecture:** A GitHub Actions workflow builds `matrix-sdk-ffi` from matrix-rust-sdk at the commit behind `sdk-android 26.10.23`, for the four desktop targets, generates the Kotlin bindings for plain JVM (no Android cleaner), and attaches them to a pre-release of this repository. A desktop-only Gradle module `:matrix-sdk-jvm` downloads those assets, checks their SHA-256, compiles the bindings and ships the natives where JNA finds them. Android never depends on it.

**Tech Stack:** Rust stable (toolchain pinned by matrix-rust-sdk), UniFFI (the `uniffi-bindgen` of matrix-rust-sdk), JNA 5.17.0, Kotlin 2.4.0, Gradle, GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-04-shiro-desktop-design.md` (step 2 "Social", platform table row "Matrix", anti-goal "Breaking encrypted chat between Android and desktop").

## How step 2 is split

Each part is its own plan, written once the previous one has landed, because each depends on what the previous one teaches.

| Part | What it delivers | Why in this order |
|---|---|---|
| **2a Matrix on the JVM** (this plan) | Matrix natives + JVM bindings for the 4 desktop targets, loaded by the desktop app | Biggest risk of step 2: if the SDK does not build or load on a desktop OS, every later part changes |
| 2b Shared social core | New module `social-core` (Kotlin Multiplatform, Android + JVM). The Matrix data layer of `app/.../data/social` (75 files, 21 touching Android) moves there behind small platform interfaces: settings and secret storage, files, image decoding, background sync. Android behaviour and APK size unchanged | First real code sharing; done on the data layer before screens so Android regressions stay easy to spot |
| 2c Sign-in and sync on desktop | Desktop implementations of those interfaces, sign-in to matrix.org or another server, session kept between launches, sync while the app runs, desktop notifications | Makes a desktop account real |
| 2d Shared social screens | Friends, activity, series threads, moments and stories (viewing) as shared Compose screens; desktop frame with a side navigation rail | What friends actually see |
| 2e Encrypted chat and key backup | Chat on desktop; Matrix key backup with a recovery key on Android and desktop; interop check phone to PC | Closes step 2; ends with a desktop release |

## Global Constraints

- Same SDK as Android: matrix-rust-sdk commit `8de215a0aa0026afa5754ae5f05a6d168d1a1d60` (the commit behind `org.matrix.rustcomponents:sdk-android:26.10.23`, see `gradle/libs.versions.toml`). Bindings package names stay exactly as in sdk-android: `org.matrix.rustcomponents.sdk`, `uniffi.matrix_sdk`, `uniffi.matrix_sdk_base`, `uniffi.matrix_sdk_common`, `uniffi.matrix_sdk_contentscanner`, `uniffi.matrix_sdk_crypto`, `uniffi.matrix_sdk_sqlite`, `uniffi.matrix_sdk_ui`, `uniffi.ruma_events`.
- Targets and JNA resource folders: `x86_64-pc-windows-msvc` → `win32-x86-64/matrix_sdk_ffi.dll`; `aarch64-apple-darwin` → `darwin-aarch64/libmatrix_sdk_ffi.dylib`; `x86_64-apple-darwin` → `darwin-x86-64/libmatrix_sdk_ffi.dylib`; `x86_64-unknown-linux-gnu` → `linux-x86-64/libmatrix_sdk_ffi.so`.
- Artifacts live on a release of this repository tagged `matrix-sdk-jvm-v26.10.23`, created as a pre-release with `--latest=false`. The workflow never creates, edits or re-flags any other release: `releases/latest/download/latest.json` must keep pointing at the Android release.
- Android must not depend on `:matrix-sdk-jvm`: the apk-guard baseline and the Android `releaseRuntimeClasspath` stay identical.
- No Rust toolchain on the author's machine (disk and connection): Rust builds run on CI only. Local work only downloads the published artifacts.
- Commit messages: French without accents, plain ASCII, no Co-Authored-By or "Generated with" line.

## Review Focus

1. **Bindings and native from different commits**: UniFFI checks an API checksum on first call and throws. Every artifact comes from the one pinned commit, and the load test calls into the native (Task 2) on every OS (Task 3).
2. **The artifacts release becoming "latest"** would break Android updates. Task 1 creates it with `--prerelease --latest=false`, and its verification checks `releases/latest` still answers the Android version.
3. **Clean Windows machine without the Visual C++ runtime**: the DLL is built with a static CRT (`-C target-feature=+crt-static`), checked in Task 1 with `dumpbin /dependents` (no `VCRUNTIME140.dll`).
4. **Apple arm64 vs Intel**: JNA must pick `darwin-aarch64` or `darwin-x86-64`; Task 3 runs the load test on both macOS runners.
5. **Corrupted or missing download**: the Gradle download task verifies each file against the published `SHA256SUMS` and fails naming the file; once in the Gradle cache the module builds offline.

---

### Task 1: Workflow that builds the SDK for the desktop targets

**Files:**
- Create: `.github/workflows/matrix-sdk-jvm.yml`
- Create: `tools/matrix-sdk-jvm/uniffi-jvm.toml`
- Create: `tools/matrix-sdk-jvm/README.md` (French: what the workflow does, how to bump the SDK when Android's sdk-android version changes)

**Interfaces:**
- Produces, on release `matrix-sdk-jvm-v26.10.23`: `matrix-sdk-jvm-bindings-26.10.23.zip` (generated Kotlin sources), `matrix-sdk-jvm-natives-26.10.23.jar` (the four natives under their JNA folders), `SHA256SUMS` (sha256 and file name per line, `sha256sum` format).

- [ ] **Step 1: Read how matrix-rust-sdk builds for Android** at the pinned commit: `bindings/matrix-sdk-ffi/uniffi.toml` and the `xtask kotlin` command. Write `uniffi-jvm.toml` as a copy of that `uniffi.toml` with `android = false` and `android_cleaner = false` in its `[bindings.kotlin]` section, everything else unchanged.

- [ ] **Step 2: Write the workflow.** Triggers: `workflow_dispatch` (input `sdk_version`, default `26.10.23`; input `sdk_commit`, default the pinned SHA) and `push` on paths `tools/matrix-sdk-jvm/**` and the workflow file, where the publish job is skipped. Jobs:
  - `natives` (matrix over the four targets: `windows-latest`, `macos-15`, `macos-15-intel`, `ubuntu-22.04`): check out `matrix-org/matrix-rust-sdk` at `sdk_commit`; install the toolchain from its `rust-toolchain.toml` plus the target; `cargo build -p matrix-sdk-ffi --release --target <triple>`; on Windows set `RUSTFLAGS=-C target-feature=+crt-static` and print `dumpbin /dependents` of the DLL; upload the library as artifact `native-<jna-folder>`. Use `Swatinem/rust-cache` keyed on target and commit.
  - `bindings` (needs the Linux native): `cargo run -p uniffi-bindgen -- generate --library <libmatrix_sdk_ffi.so> --language kotlin --config <shiro>/tools/matrix-sdk-jvm/uniffi-jvm.toml --out-dir kotlin`; fail if `grep -r "android\." kotlin` finds a non-comment line; zip as `matrix-sdk-jvm-bindings-<version>.zip`.
  - `publish` (needs both, `workflow_dispatch` only): build the natives jar (`jar cf` with the four JNA folders), write `SHA256SUMS`, then `gh release create matrix-sdk-jvm-v<version> --prerelease --latest=false --title "Matrix SDK JVM <version>" --notes "Natives et bindings JVM de matrix-rust-sdk <commit>, pour la version ordinateur."` if absent, and `gh release upload ... --clobber`.

- [ ] **Step 3: Run it by hand** (`workflow_dispatch` with defaults).

Expected: four `natives` jobs and `bindings` green; release `matrix-sdk-jvm-v26.10.23` marked pre-release with three assets; Windows log shows no `VCRUNTIME140.dll`; `gh api repos/DipitMoun/Shiro/releases/latest --jq .tag_name` still prints the Android release tag.

- [ ] **Step 4: Commit.** `git commit -m "ci(matrix): SDK Matrix compile pour Windows, macOS et Linux"`

### Task 2: Desktop-only module `:matrix-sdk-jvm`

**Files:**
- Create: `matrix-sdk-jvm/build.gradle.kts`
- Modify: `settings.gradle.kts` (`include(":matrix-sdk-jvm")`), `gradle/libs.versions.toml` (`jna = "net.java.dev.jna:jna:5.17.0"`)
- Test: `matrix-sdk-jvm/src/test/kotlin/shiro/matrix/MatrixSdkLoadTest.kt`

**Interfaces:**
- Consumes: the three release assets of Task 1.
- Produces: project `:matrix-sdk-jvm` exposing the bindings (`org.matrix.rustcomponents.sdk.*` and the `uniffi.*` packages) as `api`, with JNA and kotlinx-coroutines as `api`, and the natives jar on the runtime classpath. Gradle properties `shiro.matrixSdkVersion=26.10.23` and `shiro.matrixSdkCommit=8de215a0aa0026afa5754ae5f05a6d168d1a1d60` in `gradle.properties`.

- [ ] **Step 1: Write the failing test** `MatrixSdkLoadTest`: one test `the native answers with the pinned commit` that calls `sdkGitSha()` (free function of `org.matrix.rustcomponents.sdk`) and asserts it starts with `"8de215a"`. A second test `bindings come from the same build as the native` constructs `ClientBuilder()` and calls `.homeserverUrl("https://matrix.org")`, asserting no exception (UniFFI's checksum check runs on first use).

- [ ] **Step 2: Run it to verify it fails.**

Run: `./gradlew :matrix-sdk-jvm:test`
Expected: FAIL (module missing).

- [ ] **Step 3: Write `matrix-sdk-jvm/build.gradle.kts`.** Kotlin JVM, toolchain 17. A `downloadMatrixSdk` task fetches the three assets from `https://github.com/DipitMoun/Shiro/releases/download/matrix-sdk-jvm-v${shiro.matrixSdkVersion}/` into `build/matrix-sdk/`, verifies each against `SHA256SUMS` (fail with "Checksum mismatch for <file>"), and is skipped when the verified files are already there. Unzip the bindings into a generated source dir compiled by `compileKotlin`; add the natives jar with `runtimeOnly(files(...))`. Suppress warnings only for the generated sources.

- [ ] **Step 4: Run the test to verify it passes** (Windows, locally).

Run: `./gradlew :matrix-sdk-jvm:test`
Expected: PASS.

- [ ] **Step 5: Check Android did not pick anything up.**

Run: `./gradlew -q :app:dependencies --configuration releaseRuntimeClasspath > deps.txt && node tools/apk-guard/check.js --deps deps.txt --baseline tools/apk-guard/android-runtime-artifacts.txt`
Expected: "none new".

- [ ] **Step 6: Commit.** `git commit -m "build(matrix): module matrix-sdk-jvm pour la version ordinateur"`

### Task 3: The desktop app ships and loads the SDK

**Files:**
- Modify: `desktop/build.gradle.kts` (`implementation(projects.matrixSdkJvm)`)
- Modify: `.github/workflows/desktop-release.yml` (run `:matrix-sdk-jvm:test` in each `package` job before packaging)
- Modify: `docs/superpowers/specs/2026-12-04-shiro-desktop-design.md` ("Left to the builder": record that Matrix natives come from release `matrix-sdk-jvm-v<version>`, and the installer size measured below)

**Interfaces:**
- Consumes: `:matrix-sdk-jvm` (Task 2).

- [ ] **Step 1: Depend on it from `desktop`** and build the app image.

Run: `./gradlew :desktop:createDistributable`
Expected: `matrix_sdk_ffi.dll` is inside the app's jars under `win32-x86-64/`; `Shiro.exe` starts and the home window shows as before.

- [ ] **Step 2: Add the load test to `desktop-release.yml`** (`./gradlew :matrix-sdk-jvm:test` in each `package` job) and push the branch.

Expected: the load test passes on the four runners, including both macOS ones; the four installers build. Note each installer's size.

- [ ] **Step 3: Record the outcome in the spec** (artifact source, installer sizes before and after) and commit. `git commit -m "feat(desktop): SDK Matrix embarque dans la version ordinateur"`
