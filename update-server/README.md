# NabdTV Update Server

A Render-hosted proxy for reading the latest release and downloading APK assets from the private NabdTV GitHub repository.

## Environment

- `GITHUB_TOKEN`: fine-grained GitHub token with read-only Contents access to `tomasramsis43-afk/NabdTV`. Store only in Render environment settings; never put it in the Android app or source control.
- `GITHUB_OWNER` (optional): defaults to `tomasramsis43-afk`.
- `GITHUB_REPO` (optional): defaults to `NabdTV`.
- `PORT`: supplied by Render.

## Endpoints

- `GET /healthz` health check.
- `GET /v1/update?versionName=<installed-version>` release metadata and APK assets.
- `GET /v1/download/<asset-id>` server-side proxy for an APK asset in the latest release.

The metadata API is public so installed clients can check releases. APK downloads are proxied by the service; GitHub credentials are never returned. The Android client must still verify the APK signing certificate before installation.
