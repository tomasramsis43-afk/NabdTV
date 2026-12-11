# jolo (Android TV / Phone IPTV player)

Kotlin + Jetpack Compose + Media3. Everything runs on the device; no middle server.
Architecture: `docs/ARCHITECTURE.md`.

## Run
1. Open in Android Studio (JDK 17) → Sync → run on Android TV / phone.
2. Or push to GitHub → Actions → "Build APK" → download `jolo-release.apk` from Releases (see `docs/RELEASE.md` for the signing key).
3. First launch: Xtream Codes login or M3U URL.

## Features
- Home: hero, continue watching, recommendations, favourites, on-air-now shelves.
- Live / Movies / Series with posters + metadata (Xtream, optional TMDB).
- Auto EPG: XMLTV matched by tvg-id then fuzzy name; manual override per channel.
- Catch-up (Xtream timeshift / M3U catchup-source) and scheduled / auto recording, reminders.
- Link health: passive (from playback) + throttled active checks; dead links hidden; auto failover to alternative sources.
- Recommendations on-device from watch history and favourites.
- Auto categorization + parental control (maturity level, PIN-locked / hidden categories).
- Player: HLS / DASH / MP4 / TS, hardware decoding with fallback, audio + subtitle tracks, subtitle styling, aspect ratio, speed, next-episode.
- Multi-view (2–4 channels), global search, channel number entry, custom groups, pinned categories.
- Night mode for audio (even volume: loud scenes down, quiet dialogue up), in Settings → Audio and the player's audio menu.
- Display frame-rate matching ("switch" mode): uses the stream's frame rate, or measures it from the shown frames when the stream has none (most live TS channels).
- Android TV home screen: a "jolo · Favourites" row (Android 8+) with your favourite channels and what is on now; toggle in Settings → Appearance.
- Baseline Profile: faster start-up on sideloaded installs. A precise profile can be recorded on an emulator with the "Baseline Profile" workflow (optional secret `PROFILE_M3U_URL` to cover the lists and player too).

## Remote
Live: OK = show channel info + controls (never pauses) | Up/Down or CH+/CH- = zap (also with the controls on screen) | Left = channel list | Right or Menu = player options | ⭐ button in the controls = favourite | digits = channel number.
Movies / series: OK = pause | Left/Right = seek | Up/Down = controls.
Long-press OK on a channel/category = actions menu.

## Legal
jolo is a player only and ships with no content. See `PRIVACY.md`.
This product uses the TMDB API but is not endorsed or certified by TMDB.
