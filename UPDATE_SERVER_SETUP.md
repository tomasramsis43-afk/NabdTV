# NabdTV update service

This Node.js service exposes release metadata and streams the signed APK from the private GitHub repository. It does not contain a GitHub credential.

## Render configuration

- Runtime: Node
- Build command: `npm install`
- Start command: `npm start`
- Region: Frankfurt
- Plan: Free
- Health check path: `/health`
- Environment variable: `GITHUB_TOKEN` (secret; never commit it)
- Optional: `GITHUB_REPOSITORY=tomasramsis43-afk/NabdTV`

Use a GitHub Fine-grained personal access token restricted to this repository, with **Contents: Read-only** permission. Add it directly in Render's Environment settings. Never place it in the Android app, source code, URL, or chat.

## Endpoints

- `GET /health` — service health only.
- `GET /api/v1/releases/latest` — latest non-draft, non-prerelease release metadata and APK SHA-256.
- `GET /api/v1/releases/download` — streams the APK from the private GitHub release.

The APK download is streamed; the service does not persist the APK. The client must verify the SHA-256 response header against the downloaded bytes and Android must still enforce package-signature compatibility before installation.

## Important Android integration note

Deploying this service alone does not make the Android app update itself. The app must be updated separately to call the metadata endpoint, compare its installed version, download the APK, verify SHA-256, and invoke Android's package installer flow. Android installation still requires the appropriate user confirmation and install-permission flow.
