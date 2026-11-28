# A S media-player

Personal, offline Android audio player built with Kotlin, Jetpack Compose, Media3 ExoPlayer/MediaSessionService, Room, DataStore and MediaStore.

Open this project in Android Studio or run `gradle :app:assembleDebug`. The debug APK uses the same private development keystore as the earlier personal build so it can be installed as an update. Keep that key private.

The app requests only local audio access and uses no internet permission. Media3 owns playback and its notification independently of the Compose activity. Home/back minimizes the UI and leaves active playback in the service. The player supports queues, local playlists, favorites, pinned songs, a sleep timer, offline LRC import, speed, EQ presets, themes and library filters.

Crossfade, loudness normalization and automated tempo matching are intentionally shown as unavailable until a compatible, tested audio implementation exists. The prompt asked to avoid fake premium switches.

## A PLAYER (video)

The `:videoapp` module is a separate offline video player (package `com.asvideo.offline`, version 2.1) in the style of XPlayer, rebuilt under Mohammed's own brand. It plays local videos in all common formats through Media3 ExoPlayer, including 4K on devices whose codecs support it. Features: MediaStore library with search, folders, favorites and history; playback speed 0.25x–4x; embedded and external subtitles (SRT/VTT/ASS) with size, colour and timing adjustment; swipe gestures for seek, brightness and volume; pinch zoom; aspect-ratio modes; screen lock; night mode; picture-in-picture; background audio; sleep timer; resume position; and an encrypted private folder unlocked with the phone screen lock. The whole UI uses iPhone-style liquid glass — translucent panels, specular top edges, gradient hairline borders and soft shadows. Chromecast is intentionally not included. Build it with `gradle :videoapp:assembleDebug`.
