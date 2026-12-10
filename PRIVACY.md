# jolo – Privacy

_Last updated: 10 December 2026_

jolo is an IPTV / media player that runs on your device. **You do not need an account, and nothing about your viewing is sent to the developer.** Signing in with Google is optional and only used to sync your providers between your own devices, end-to-end encrypted (see below).

## What is stored, and where
Everything is stored on your device only: your provider login (encrypted with a key held in the Android Keystore), M3U / Xtream / guide links, favourites, watch history, profiles, parental PIN (stored as a salted hash), settings and recordings.
Android backup is switched off for the app, so this data is not copied to Google Drive. Removing the app removes the data from the device.

## Optional Google sign-in and provider sync
If you choose **Sign in with Google**, the app uses Google Credential Manager and Firebase Authentication (run by Google) to sign you in. Firebase receives your Google account id, name, e-mail address and profile picture, as for any "Sign in with Google".

Your saved providers are then synced through Google Cloud Firestore, **end-to-end encrypted**:
- You choose a sync passphrase. It never leaves your device and is not stored by the developer or by Google.
- On the device, a key is derived from it (PBKDF2-HMAC-SHA256, 150,000 rounds, salted with your account id), and each provider (address, user name, password, name, icon) is encrypted with AES-256-GCM before upload. Document names are keyed hashes, too.
- Firestore therefore only stores unreadable data plus the time of the last change. Neither the developer nor Google can read your providers.
- If you forget the passphrase, the synced copy cannot be recovered (your devices keep their own copy).
- Signing out removes the passphrase from the device. Deleting a provider in the app deletes it from the account too.
- Watch history, favourites, profiles, PINs and settings are **not** synced.

Builds from before 10 December 2026 uploaded providers without this encryption. When you open the app again with a sync passphrase set, those old entries are re-uploaded encrypted and the unencrypted copies are deleted from the account.

## What the app sends over the network, and to whom
| Service | When | What is sent |
|---|---|---|
| Your IPTV provider (Xtream / M3U / guide URLs you add) | Always, to load and play content | Your login, as your provider requires |
| TMDB, TVmaze, AniList, TheIntroDB, AniSkip, Wikidata / Wikimedia | To show posters, logos, ratings, episode dates and skip-intro markers | Titles / ids being looked up (TMDB also receives the app's API key) |
| Google (Firebase Authentication, Cloud Firestore) | Only if you sign in with Google | Sign-in: your Google account details. Sync: your providers, end-to-end encrypted (see above) |
| Trakt | Only if you connect it | Your Trakt account activity, through Trakt's own sign-in |
| OpenSubtitles | Only if you enter your key and account | Your key, account and the title being searched |
| The developer's update service (nabdtv-update-server.onrender.com, hosted on Render), which forwards to GitHub Releases | Update checks and downloads (automatic checks can be turned off in Settings) | A normal HTTPS request; your IP address is visible to the service and its host. No identifier or device data is sent |
| Developer's device counter (Cloudflare Worker) | **Disabled in this build**: the counter URL is blank, so the app sends no counter requests. If a counter endpoint is configured in a future build, the setting controls whether the app sends the install/weekly hit. | No counter data is sent by this build. |
| Sentry | Only if **you** enter a Sentry address in Settings | A crash log with credentials removed |

The app contains no advertising and no analytics SDK (the Firebase SDK is used only for the optional sign-in and sync; Firebase Analytics is not included). In this build, the developer's device counter is disabled and receives no requests.

## Local pairing
When you choose "pair with phone", the TV opens a small HTTP web server on your local network. Its QR link contains a cryptographically random, single-use token that expires after five minutes; the server also checks the Host and same-origin request and closes after a successful submission. **HTTP does not encrypt the form contents on the local network**: only pair devices on a trusted private Wi-Fi/LAN, never on public or shared networks. Stop pairing on the TV if you do not intend to use it.

## Content
jolo does not provide, host or sell any channels, movies or series. All content comes from the provider you add. You are responsible for having the right to watch it.

## Contact
Open an issue on the project's GitHub page.

This product uses the TMDB API but is not endorsed or certified by TMDB.
