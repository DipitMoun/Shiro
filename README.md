<div align="center">

<img src="./.github/assets/shiro-logo.svg" alt="Shiro logo" width="96"/>

# Shiro

**Anime, manga and the files piling up in your Telegram channels, in one Android app.<br/>With your friends around to talk about them, without spoiling anything.**

[![Latest release](https://img.shields.io/github/v/release/DipitMoun/Shiro?label=release&labelColor=0B0E12&color=F0F4F8&style=flat-square)](https://github.com/DipitMoun/Shiro/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/DipitMoun/Shiro/total?label=downloads&labelColor=0B0E12&color=98A4B3&style=flat-square)](https://github.com/DipitMoun/Shiro/releases)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-F0F4F8?labelColor=0B0E12&style=flat-square&logo=android&logoColor=F0F4F8)](#install)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-B3261E?labelColor=0B0E12&style=flat-square)](./LICENSE)

<img src="./.github/assets/opening.gif" alt="Shiro opening animation: manga pages, the character 白 brushed in ink, then the logo" width="280"/>

[**Download the latest APK**](https://github.com/DipitMoun/Shiro/releases/latest) · [Privacy](./PRIVACY.md) · [Report a bug](https://github.com/DipitMoun/Shiro/issues)

</div>

---

Shiro (白, "white") is a fork of [Aniyomi](https://github.com/aniyomiorg/aniyomi), itself built on [Mihon](https://github.com/mihonapp/mihon). It keeps everything that makes them good, the mpv-based player, the reader, extensions and trackers, and adds what was missing for the way people actually watch and read today: Telegram channels full of episodes and scans, and friends to share it with.

## Features

### Watch and read

- A player built on mpv-android and a reader with paged, long-strip and webtoon modes, both inherited from Aniyomi.
- Extensions you add yourself, from the repositories you choose. Shiro ships with none.
- Library with nested collections, downloads, backups, and progress sync with AniList, MyAnimeList, Kitsu, MangaUpdates, Shikimori, Simkl and Bangumi.

### Your Telegram channels, sorted

- Sign in with your own Telegram account and pick the channels you already follow.
- Shiro reads each channel from its first message to its last, in the order things were posted, so a bare `Chapter 12.cbz` lands in the series announced just before it.
- Every series gets a proper page: cover, synopsis and numbered episodes or chapters, matched with AniList and MangaDex. You can merge, split or rename anything it gets wrong.
- New files show up once a day, or whenever you ask.

### Friends, threads and moments

- A social tab built on [Matrix](https://matrix.org): add friends, see what they are watching and reading.
- Every series has its own thread. Share a moment, an episode and a timestamp or a chapter and a page, straight from the player or the reader without leaving it.
- Moments from episodes you have not seen yet stay hidden until you get there.
- Private chats are end-to-end encrypted.
- 24-hour stories: an image or a clip, with the anime opening of your choice playing behind it.

### Openings, endings and their lyrics

- Every opening and ending of a series, from [AnimeThemes](https://animethemes.moe), in a full-screen player.
- Lyrics from [LRCLIB](https://lrclib.net): the line being sung lights up, tap a line to jump to it.
- The full opening video, one tap away.

### Light updates

- Shiro checks this repository's releases and updates itself. Most updates download a patch of about 12 MB instead of the full 80 MB APK.

## Install

1. Download the APK for your phone from the [latest release](https://github.com/DipitMoun/Shiro/releases/latest). Most phones from the last few years need `arm64-v8a`; older ones need `armeabi-v7a`.
2. Open it. If Android asks, allow installs from your browser or file manager.
3. Later updates arrive inside the app, with a notification.

Shiro needs Android 8.0 or newer. It is not on Google Play.

## Privacy

Shiro has no analytics, no ads and no automatic crash reports. Your library and history stay on your phone. Shiro only talks to a service when you use the feature that needs it: your Telegram account, your Matrix server, your trackers, the extensions you installed. The details are in [PRIVACY.md](./PRIVACY.md).

## Relationship to Aniyomi and Mihon

Shiro is an independent, unofficial fork. It is not affiliated with or endorsed by the Aniyomi or Mihon projects, so please report Shiro problems [here](https://github.com/DipitMoun/Shiro/issues), not to them.

Following their guidelines for forks, Shiro has its own name and icon, its own application ID (`io.github.DipitMoun.shiro`) so it installs next to Aniyomi or Mihon without conflict, its own update checker pointed at this repository, and none of their analytics or crash-reporting endpoints.

## Building

```bash
git clone https://github.com/DipitMoun/Shiro.git
cd Shiro
./gradlew :app:assembleDebug
```

You need JDK 17 and the Android SDK. Push notifications need your own `app/google-services.json`; without it the app builds and runs with push turned off.

## Contributing

Bug reports and pull requests are welcome on this repository. For anything big, open an issue first so we can talk about it. See the [contributing guide](./CONTRIBUTING.md) and the [code of conduct](./CODE_OF_CONDUCT.md).

## Credits

Shiro stands on the work of many people:

- [Aniyomi](https://github.com/aniyomiorg/aniyomi), [Mihon](https://github.com/mihonapp/mihon) and the Tachiyomi project before them, and all of their contributors.
- [mpv-android](https://github.com/mpv-android/mpv-android), [matrix-rust-sdk](https://github.com/matrix-org/matrix-rust-sdk), [TDLib](https://github.com/tdlib/td).
- [AniList](https://anilist.co), [MangaDex](https://mangadex.org), [AnimeThemes](https://animethemes.moe) and [LRCLIB](https://lrclib.net) for the data that fills series pages, openings and lyrics.

## Disclaimer

The developers of this application have no affiliation with the content providers available through it, and the application hosts zero content.

## License

<pre>
Copyright © 2015 Javier Tomás
Copyright © 2024 Mihon Open Source Project
Copyright © 2024 Aniyomi Open Source Project
Copyright © 2026 DipitMoun

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
</pre>
