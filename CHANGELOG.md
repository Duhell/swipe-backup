# Changelog

Each tagged version has a dated entry. The release workflow publishes the matching section as the GitHub release notes.

## 1.0.0 - 2027-01-02

### First stable release

Swipe Backup 1.0 lets you review photos and videos on Android and back up original files to your Linux or Windows PC over trusted Wi-Fi. No cloud account is required.

### Safer cleanup

- The phone keeps originals by default. Before any manual or automatic removal, the Android app now reads the phone original again and asks the paired PC to verify a matching file by size and SHA-256. This covers new uploads, duplicates and saved entries from earlier versions.
- Keep the paired PC available during cleanup. Manual cleanup checks up to 100 entries for that PC. If any check fails, the whole batch stays on your phone. Retry a missing backup from Queue.
- Automatic deletion remains optional on Android 12 and newer. A failed removal check keeps the original for manual review. Large videos can take longer to verify.

### Privacy and upgrading

- Open **Settings → Permissions and privacy** on Android or read the [privacy guide](https://github.com/Duhell/swipe-backup/blob/v1.0.0/PRIVACY.md) for media access, embedded GPS data, storage and permanent deletion.
- Quit the previous receiver from the tray and install the desktop update. Install the signed Android APK over v0.8.0 or v0.9.0 to keep pairing, queue and review history. For older versions, update both devices and pair once.
- Downloads include the signed Android APK, Linux AMD64 DEB, Windows x64 installer and SHA256SUMS. The desktop installers include the same APK for QR downloads.

## 0.9.0 - 2027-01-02

### Check for updates

- Android and desktop now show the installed version in **Settings → App updates**. Choose **Check for updates** to check the latest stable release on GitHub. Open the release page to choose your download.
- Update checks are manual. You can keep backing up over local Wi-Fi without internet access.

### Review and accessibility

- Turn on **Settings → Review buttons** on Android to tap Keep and Back up in place of the swipe hints. Gestures still work. Both input methods follow your automatic deletion setting.
- Android announces the current file and remaining count to screen readers. Holding an arrow key no longer advances through multiple files. Desktop improves keyboard focus and labels for file lists, transfers and phone access controls.

### Performance and upgrading

- Both apps check transfer status less often while idle and refresh when you return. Active transfers keep frequent progress updates.
- Install over v0.8.0 to keep your pairing and queue. Quit the old receiver from the tray first. If upgrading from an earlier version, update both apps and pair once.

## 0.8.0 - 2027-01-02

### Update both apps

Install the desktop update first, then update Android using the signed APK. **v0.8.0 requires both devices to update and pair once.** The old HTTP backup API is disabled. Existing files stay in place. On upgrade, Android clears the old PIN and disarms automatic removal for existing jobs.

### Secure pairing and backups

- Compare the four fingerprint groups in Android with the desktop display before entering the one-time PIN. The QR now carries only the PC address. Never enter a PIN in the browser.
- Media, enrollment credentials, storage reports and duplicate checks travel over HTTPS with the PC certificate pinned. The receiver remembers trusted phones across restarts. Android protects its credential with Android Keystore.
- Revoke individual phones in desktop **Settings → Trusted phones**. Match the ID shown in Android Settings. **Forget PC** clears the phone’s local pairing and disables automatic deletion.
- If the PC address changes, scan again. A matching trusted PC can reconnect without another PIN.

### Network setup

Allow TCP 47821 and 47822 on trusted Wi-Fi only. The QR landing page, bundled APK and public certificate discovery still use HTTP. For first installs, prefer the signed APK from GitHub Releases. Saved PC files retain their original format.

## 0.7.0 - 2027-01-02

### Organize backups

- Choose one folder, year, month or album in the desktop app. The default keeps the existing layout. New settings leave older files in place.
- SHA-256 duplicate checks and removal checks cover the backup folder and matching organization folders.

### Transfers and storage

- See transfer speed, estimated time remaining and free space on Android and desktop. Both apps warn below 1 GiB free. The receiver checks available space before saving.
- Interrupted transfers pause and restart automatically when the original receiver reconnects. Android checks briefly in the background and continues when you reopen the app. After three interrupted retries, retry manually in Queue.
- Paused jobs remember the receiver ID. Pair again with the current PIN after a desktop restart or address change. Uploads restart from the beginning and still require verification before deletion.

### Updating

Update the desktop first and scan its QR code to install the signed APK. Use v0.7.0 on both devices for automatic reconnects and storage reporting. Older queue entries without a receiver ID need manual retry on failure. Use trusted Wi-Fi because transfers are unencrypted.

## 0.6.0 - 2027-01-02

### Review on Android

- Choose one or more albums, see how many files remain, and resume with the same filters after restarting.
- Open **Skipped** to browse kept photos and videos by modification date. Select multiple files and queue them together. The gallery imports available v0.5.0 skips and keeps new skips beyond the 50-card rewind limit.

### Verified duplicates

- The desktop receiver reuses identical files in the backup folder, even under a different name. Same-name files with different contents still get separate copies. Detection happens after upload, so it saves disk space but still uses Wi-Fi and temporary storage.
- **Already on PC** marks a SHA-256 match. Before removing a duplicate, Android rechecks the PC copy and the unchanged phone original. If the PC copy cannot be verified, the original stays on the phone and the job can be retried.

### Updating

- Update both apps for duplicate protection. Install the desktop receiver first, then use its QR code to download the signed Android update. Keep using trusted Wi-Fi for unencrypted transfers.
- Swipe Backup is now licensed under MIT. Manrope retains its SIL Open Font License.

## 0.5.0 - 2027-01-01

### Review on Android

- Swipe down to rewind through up to 50 recent skips, newest first. Swipe right to back up a recovered item or left to keep it. Either choice returns you to the original place in the deck. Rewind also works after the last card.
- Tap a photo to view it fullscreen. Pinch or double-tap to zoom, drag to pan and use Back or Close to return to the same card. Tap a video to play it as before.
- Swipe thresholds now give color and haptic feedback where supported. Recovered cards slide back into view. The app preloads upcoming previews and the previous skip.

### Updating

- Rewind starts tracking new skips after installation. Earlier review records do not identify which items were skipped. Queued and completed backups stay out of rewind.
- Update the desktop receiver for the v0.5.0 QR download, or install the signed APK directly. The v0.4.0 desktop receiver remains compatible. Use trusted Wi-Fi for unencrypted transfers.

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
