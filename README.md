# A S media-player

Personal, offline Android audio player built with Kotlin, Jetpack Compose, Media3 ExoPlayer/MediaSessionService, Room, DataStore and MediaStore.

Open this project in Android Studio or run `gradle :app:assembleDebug`. The debug APK uses the same private development keystore as the earlier personal build so it can be installed as an update. Keep that key private.

The app requests only local audio access and uses no internet permission. Media3 owns playback and its notification independently of the Compose activity. Home/back minimizes the UI and leaves active playback in the service. The player supports queues, local playlists, favorites, pinned songs, a sleep timer, offline LRC import, speed, EQ presets, themes and library filters.

Crossfade, loudness normalization and automated tempo matching are intentionally shown as unavailable until a compatible, tested audio implementation exists. The prompt asked to avoid fake premium switches.

## A PLAYER (video)

The `:videoapp` module is a separate offline video player (package `com.asvideo.offline`, version 2.2) in the style of XPlayer, rebuilt under Mohammed's own brand. It plays local videos in all common formats through Media3 ExoPlayer, including 4K on devices whose codecs support it. Features: MediaStore video library with search, folders, favorites and history, plus a Music tab (songs, folders, albums, artists) and a Playlist tab; playback speed 0.25x–4x; embedded and external subtitles (SRT/VTT/ASS) with size, colour and timing adjustment; swipe gestures for seek, brightness and volume; pinch zoom; aspect-ratio modes; screen lock; night mode; picture-in-picture; background audio; sleep timer; resume position; AB repeat; Visual Enhancer tint presets; a glass side menu with Network Stream; a theme picker with Auto mode and wallpaper accents; and an encrypted private folder unlocked with the phone screen lock. The whole UI uses iPhone-style liquid glass — a blurred gradient-mesh wallpaper, translucent panels, specular highlights, gradient hairline borders, soft glow shadows, a floating glass tab bar and a glass play-option sheet. The launcher icon is the frosted-glass aqua squircle with a white "A" and play triangle. Chromecast is intentionally not included. Build it with `gradle :videoapp:assembleDebug`.
