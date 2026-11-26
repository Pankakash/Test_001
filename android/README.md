# AdFree Music (Android)

A small YouTube Music client for Android that plays audio **without ads**.

## How ads are avoided

| Layer | What it does |
|-------|--------------|
| **Direct stream extraction** ([NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor)) | Searches YouTube Music and pulls the raw audio stream URL on-device. The official player is never loaded, so pre-roll / mid-roll ad breaks are never requested. |
| **Piped fallback** | If direct extraction breaks (YouTube changes things often), the app falls back to public [Piped](https://github.com/TeamPiped/Piped) API instances, which also return plain audio streams. Several instances are tried in turn. |
| **SponsorBlock** | Ads that are *part of the upload* (sponsor reads, self-promotion, "subscribe" reminders, non-music intros in music videos) are skipped automatically using the community [SponsorBlock](https://sponsor.ajay.app) database. You can turn this off in Settings. |

## Features

- Search YouTube Music songs, or paste a YouTube / YouTube Music link
- Share a link from the YouTube app → "AdFree Music" to play it
- Background playback with a media notification and lock-screen controls (Media3)
- The search results become the play queue, and you can add tracks to it
- Stream source setting: Auto / Direct only / Piped only
- Expired stream URLs are fetched again automatically

## Build

Requirements: JDK 17 and the Android SDK (API 35).

```bash
cd android
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Or download the APK built by the **Android APK** GitHub Actions workflow
(Actions tab → latest run → *adfree-music-debug-apk*).

Minimum Android version: 8.0 (API 26).

## Project layout

```
app/src/main/java/com/adfree/music/
├── App.kt                    NewPipe init
├── data/
│   ├── NewPipeSource.kt      direct YouTube Music search + stream extraction
│   ├── PipedSource.kt        fallback via Piped API instances
│   ├── MusicRepository.kt    tries sources in order, caches stream URLs
│   ├── SponsorBlock.kt       segment lookup
│   └── Settings.kt
├── player/
│   └── PlaybackService.kt    ExoPlayer + MediaSession, lazy URL resolving, segment skipping
└── ui/
    ├── MainActivity.kt       Compose UI (search, mini player, full player, settings)
    └── PlayerViewModel.kt
```

## Notes

Using third-party clients may be against YouTube's Terms of Service. This
project is for personal and educational use. NewPipeExtractor is GPLv3, so
any distributed build of this app must also be GPLv3.
