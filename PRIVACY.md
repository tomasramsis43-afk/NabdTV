# jolo – Privacy

_Last updated: 24 November 2026_

jolo is an IPTV / media player that runs entirely on your device. **There is no jolo account, and nothing about you or your viewing is sent to the developer.**

## What is stored, and where
Everything is stored on your device only: your provider login (encrypted with a key held in the Android Keystore), M3U / Xtream / guide links, favourites, watch history, profiles, parental PIN (stored as a salted hash), settings and recordings.
Android backup is switched off for the app, so this data is not copied to Google Drive. Removing the app removes the data.

## What the app sends over the network, and to whom
| Service | When | What is sent |
|---|---|---|
| Your IPTV provider (Xtream / M3U / guide URLs you add) | Always, to load and play content | Your login, as your provider requires |
| TMDB, TVmaze, AniList, TheIntroDB, AniSkip, Wikidata / Wikimedia | To show posters, logos, ratings, episode dates and skip-intro markers | Titles / ids being looked up (TMDB also receives the API key you entered) |
| Trakt | Only if you connect it | Your Trakt account activity, through Trakt's own sign-in |
| OpenSubtitles | Only if you enter your key and account | Your key, account and the title being searched |
| GitHub (api.github.com / releases) | Update checks and downloads | A normal HTTPS request (your IP address is visible to GitHub) |
| Developer's device counter (Cloudflare Worker) | **Disabled in this build**: the counter URL is blank, so the app sends no counter requests. If a counter endpoint is configured in a future build, the setting controls whether the app sends the install/weekly hit. | No counter data is sent by this build. |
| Sentry | Only if **you** enter a Sentry address in Settings | A crash log with credentials removed |

The app contains no advertising and no analytics SDK. In this build, the developer's device counter is disabled and receives no requests.

## Optional Google account sync
This is **off unless you sign in** (Settings > Google account). When you do, your favourites, watch progress, language preferences and skip-intro memory are stored in your own private area of a Firebase (Google Cloud) database under your Google account, so they follow you between your phone and TV. The sync runs automatically while you are signed in. **Your provider login, parental PIN and API keys are never uploaded.** Signing out stops syncing; the data already in the cloud stays until you ask for it to be removed.

## Local pairing
When you choose "pair with phone", the TV opens a small HTTP web server on your local network. Its QR link contains a cryptographically random, single-use token that expires after five minutes; the server also checks the Host and same-origin request and closes after a successful submission. **HTTP does not encrypt the form contents on the local network**: only pair devices on a trusted private Wi-Fi/LAN, never on public or shared networks. Stop pairing on the TV if you do not intend to use it.

## Content
jolo does not provide, host or sell any channels, movies or series. All content comes from the provider you add. You are responsible for having the right to watch it.

## Contact
Open an issue on the project's GitHub page.

This product uses the TMDB API but is not endorsed or certified by TMDB.
