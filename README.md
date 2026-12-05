# TOE3K (Truckers of Europe 3 Kang)

Android Split-DNS Ad Blocker + TOE3K PRO License System & Real-time GitHub Auto-Updater.

## Features
- Local VPN Split-DNS Ad Blocker (`AdBlockVpnService`) with Private DNS warning & Upstream DNS selector
- TOE3K PRO offline ECDSA P-256 License verification (`LicenseManager`) with real-time countdown
- Real-time GitHub Releases Auto-Updater (`GitHubUpdater` + `ApkFileProvider`)

## Push to GitHub
```bash
git remote add origin https://github.com/hmongcodequest/toe3k.git
git remote add update https://github.com/hmongcodequest/toe3k-update.git
git push -u origin main
```

## Release a New Version (for Real-time In-App Updates)
1. Bump `versionCode` and `versionName` in `app.properties`.
2. Push tag `vX.Y` to `hmongcodequest/toe3k-update` (e.g., `git push update main && git tag v3.5 && git push update v3.5`), or create a Release on `github.com/hmongcodequest/toe3k-update` and attach `app.apk`.
3. TOE3K checks `hmongcodequest/toe3k-update` automatically on launch and in Settings -> **ອັບເດດ Real-time (GitHub)**.

> Note: Never commit private signing keys or `toe3k-keygen/keys/private.b64` to a public repository.
