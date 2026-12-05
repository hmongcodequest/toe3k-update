# TOE3K (Truckers of Europe 3 Kang)

Android Split-DNS Ad Blocker + TOE3K PRO License System & Real-time GitHub Auto-Updater.

## Features
- Local VPN Split-DNS Ad Blocker (`AdBlockVpnService`) with Private DNS warning & Upstream DNS selector
- TOE3K PRO offline ECDSA P-256 License verification (`LicenseManager`) with real-time countdown
- Real-time GitHub Releases Auto-Updater (`GitHubUpdater` + `ApkFileProvider`)

## Push to GitHub
```bash
git remote add origin https://github.com/<USERNAME>/<REPO>.git
git push -u origin main
```

## Release a New Version (for Real-time In-App Updates)
1. Bump `versionCode` and `versionName` in `app.properties`.
2. Commit and push a tag `vX.Y` (e.g., `git tag v3.5 && git push origin v3.5`), or create a Release on GitHub and attach `build/app.apk`.
3. In TOE3K Settings -> **ອັບເດດ Real-time (GitHub)**, enter `<USERNAME>/<REPO>` and save.

> Note: Never commit private signing keys or `toe3k-keygen/keys/private.b64` to a public repository.
