# Changelog

Each tagged version has a dated entry. The release workflow publishes the matching section as the GitHub release notes.

## 0.4.0 - 2027-01-01

### Upgrade

- Update the desktop app first. Android now checks that the PC supports SHA-256 before uploading.
- Earlier size-only backups remain visible for manual review and cannot trigger automatic deletion. Check those copies on the PC before removing originals.
- If changing from a local debug APK to a different signing key, finish queued transfers first. Uninstalling clears pairing, review history and the queue.

### Added

- Tap a video to play, pause and seek on the phone. Closing the player returns to the same item.
- Full-frame, orientation-aware image previews with file details below the image.
- Compact swipe hints, a new loading screen, local Manrope type and a mint and violet palette.
- Windows x64 and Linux AMD64 installers with a bundled Android APK, checksums and automated release builds.

### Fixed

- Backups require matching file sizes and SHA-256 receipts. Failed verification preserves the phone original.
- Queue status queries avoid transferring the full list during review. Retry is available when the matching PC is paired.
- A refresh failure no longer reports success.

### Limitations

- Transfers use unencrypted HTTP. Use only a trusted network.
- Windows setup is unsigned. Microsoft WebView2 may require an internet connection.

## 0.3.0 - 2027-01-01

- Added immediate swipe review, a persistent Android transfer queue, retries and opt-in automatic removal after verification.
- Added batch cleanup of verified backups and background uploads.

## 0.2.0 - 2027-01-01

- Added QR pairing, the PC-hosted Android installer, folder controls and recent transfer filters.
