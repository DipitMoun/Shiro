# Shiro desktop 3a: Aniyomi extension host on the JVM

**Goal:** load real Aniyomi anime extensions in the desktop app: add a repo, install an extension, list its sources, and get popular, details, episodes, hosters and videos.

**Spec:** `docs/superpowers/specs/2026-12-04-shiro-desktop-design.md`, step 3. The row "Extensions" in the platform table: dex2jar plus stubs for the Android classes extensions touch.

**Proven by the 05/12 spike** (module `extension-spike`, never committed). FRAnime and Voiranime, pulled from a phone, ran unchanged. FRAnime gave catalogue, details, episodes, 9 hosters and Uqload m3u8 1080p. Voiranime gave catalogue, details, 1138 episodes and 7 hosters.

## Global constraints

- Nothing here reaches the Android APK: new JVM module `extension-host`, used only by `desktop`.
- No new big download. dex2jar is `de.femtopedia.dex2jar:dex-translator:2.4.39`, under 1 MB, already cached. No zstd (not cached).
- All stubs are written from scratch here, Apache-2.0. No Suwayomi file is copied.
- Supported extension lib versions: 14.0, 16.0, 17.0 (same as `AnimeExtensionLoader.SUPPORTED_LIB_VERSIONS`).
- Extension metadata keys are those of `AnimeExtensionLoader`:
  - `tachiyomi.animeextension.class` (`;` separated, a leading `.` means relative to the package);
  - `tachiyomi.animeextension.factory`;
  - `tachiyomi.animeextension.nsfw` (int 1);
  - `aniyomix.name`, `aniyomix.extensionLib` (int), `aniyomix.contentWarning` (int > 0);
  - `aniyomix.torrent` / `tachiyomi.animeextension.torrent`.
- Source preferences: same name as Android, `source_<id>`, persisted per name as JSON.

## Rulings

- `source-api` is compiled into `extension-host` from its `commonMain` sources through a Sync task. Three files are excluded:
  - the two `PreferenceScreen.kt` expect declarations;
  - `util/RxExtension.kt`;
  - `torrentutils/TorrentUtils.kt`.

  Plain JVM declarations replace them. Adding a `jvm()` target to `source-api` would make its `commonMain`, which imports `android.*` and `core:common`, compile for JVM: an Android-side change for no Android gain. Same trick as `social-core` in `desktop`. If wrong: a later migration of `source-api` to a real `jvmMain`.
- Torrent extensions are refused at load: TorrentUtils needs the torrent server, which is out of 3a.
- Only legacy repos (`index.min.json`) in 3a. The v2 store (`repo.json` with `indexV2`, protobuf) comes later; most anime repos still serve the legacy index.
- No APK signature check on desktop: the user adds the repo and installs on purpose, as on Android where they trust the repo key. The repo URL is stored with the install.
- WebView, MediaMetadataRetriever and Activity are not stubbed. An extension that needs them fails on that path only, and the error is reported. Cloudflare through the OS web view is a later step.

## Tasks

1. **Module and stubs.** Create `extension-host` (kotlin jvm + serialization) with the Sync tasks from the spike, the Android stubs, the JVM `NetworkHelper`, and `MemoryCookieJar`. Wire it into `settings.gradle.kts` and drop `extension-spike`.
   - Tests:
     - `Base64Test`: round trip with DEFAULT / NO_WRAP / URL_SAFE / NO_PADDING, and decoding with newlines.
     - `UriTest`: parse, host, path segments, query parameter decoding.
2. **Binary manifest.** `AxmlParser.parse(bytes): ApkManifest(packageName, versionCode: Long, versionName, metaData: Map<String, String>)`. Typed values become strings: int as decimal, boolean as `true`/`false`, string as is.
   - Test with a fixture built in the test by a small AXML writer:
     - package, versionCode, versionName;
     - metadata with a string value, an int value and a boolean value.
3. **Persistent preferences and the desktop Application.** `FileSharedPreferences(file)`: JSON map with typed entries, atomic write on apply/commit, change listeners. `DesktopApplication(dataDir, cacheDir)` returns one instance per name, under `dataDir/prefs/<name>.json`.
   - Tests:
     - values survive a new instance;
     - remove and clear work;
     - a string set keeps its values;
     - the listener is called with the key.
4. **Loader.** `ExtensionLoader.load(jar: File, manifest: ApkManifest, allowNsfw: Boolean): LoadResult` (`Success(InstalledExtension)`, `Error(reason)`).
   - Pure helpers, tested:
     - `sourceClassNames(pkg, meta)`: relative and absolute names, factory key;
     - `libVersion(meta, versionName)`;
     - `isNsfw(meta)`, `isTorrent(meta)`.
   - Classes load with a URLClassLoader whose parent is the host loader.
5. **Repos and install.** `ExtensionRepoClient.fetch(indexUrl)` parses the legacy index into `AvailableExtension(name, pkg, apkUrl, iconUrl, lang, versionCode, versionName, libVersion, nsfw, sources)`. `ExtensionHost`:
   - registers the Injekt singletons (`Application`, `Context`, `NetworkHelper`, `Json`);
   - keeps installed extensions under `dataDir/extensions/<pkg>/` (`ext.apk`, `ext.jar`, `info.json`);
   - `install`: download, convert, parse, load;
   - `uninstall`;
   - `repos` in a store file;
   - `installed: StateFlow`, `sources(): List<AnimeCatalogueSource>`.
   - Tests:
     - index parsing from a JSON string, including the `Aniyomi: ` name prefix and an empty sources list;
     - repo URL normalisation (a URL ending in `/index.min.json` or a bare base).
6. **Probe.** `ExtensionProbe` test, gated by `SHIRO_EXT_APK_DIR`: for each APK it converts, loads, and runs popular, details, episodes and hosters, as in the spike.
