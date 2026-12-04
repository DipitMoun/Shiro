# Shiro Privacy Policy

**Last updated: 2026-12-04**

Shiro is a free, open-source anime and manga app for Android, forked from Aniyomi and Mihon and distributed under the [Apache License 2.0](./LICENSE). This page explains what data Shiro handles, where it goes, and why.

Shiro has no account system of its own, no ads, no analytics and no automatic crash reports.

## Stored on your device only

- Your library, collections, watching and reading progress, history and settings.
- Downloaded episodes and chapters.
- Your Telegram session and your Matrix credentials. They are used only to talk to Telegram and to the Matrix server you chose.
- Backups you create, saved wherever you decide.

## Sent to other services, only when you use the related feature

| Feature | Service | What is sent |
|---|---|---|
| Extensions | The sources you installed yourself | The requests you trigger by browsing, watching or reading. Each source decides what it fetches. |
| Extension repositories | GitHub, or the host of the repository you added | A request for the repository's extension list. |
| Trackers | AniList, MyAnimeList, Kitsu, MangaUpdates, Shikimori, Simkl, Bangumi, Komga, Kavita, Jellyfin, Suwayomi (those you sign in to) | Your progress on the series you track. |
| Telegram | Telegram | Everything a Telegram client needs to read the channels you picked, through your own account. |
| Telegram series recognition | AniList and MangaDex | Series titles found in your channels, to find the matching series page. |
| Telegram series recognition | Shiro's recognition service (a Cloudflare Worker run by the Shiro developer) | Series titles, candidate AniList titles and the text of announcement posts, with links and @mentions removed beforehand. Never your account, your files or your private messages. Your IP address is used to apply a daily request limit. Answers are cached and shared between users. |
| Social | The Matrix server you chose (matrix.org by default) | Your profile, your messages and the series you share. Private chats are end-to-end encrypted. Your library room, which lets friends see the series in your library, is not encrypted; you can hide any series from it. |
| Social notifications | Shiro's push relay (a Cloudflare Worker) and Firebase Cloud Messaging | Only room and event identifiers, never the content of a message. Shiro fetches the message itself once the notification arrives. |
| Openings and endings | AnimeThemes | The series you are looking at, to list its themes, then the audio or video you play. |
| Lyrics | LRCLIB | The title and artist of the song playing. |
| Updates | GitHub | A check of this repository's latest release, and the download of the update when you accept it. |

## Never collected

- Advertising identifiers.
- Usage analytics or behavioural tracking.
- Automatic crash reports.
- Your contacts, photos or files, except the image or clip you choose to post in a story.

## Your choices

- Every feature above is optional: Shiro works as a local player and reader without Telegram, Social or trackers.
- Signing out of Telegram, Matrix or a tracker in Shiro's settings stops all traffic to that service.
- Uninstalling Shiro removes everything it stored on your device, except the storage folder you picked for downloads and backups.

## Contact

For any question about this policy, open an issue at https://github.com/DipitMoun/Shiro/issues
