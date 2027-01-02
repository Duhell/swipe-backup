# Swipe Backup

Review photos and videos on Android and back up selected originals to your own PC over trusted Wi-Fi. Swipe left to keep a file on the phone. Swipe right to queue a backup. Swipe down to revisit a skipped file. No cloud account is needed.

[Download the latest release](https://github.com/Duhell/swipe-backup/releases/latest) · [What's new](CHANGELOG.md) · [Permissions and privacy](PRIVACY.md) · [Build from source](#build-android)

## Quick start

1. Install the desktop receiver for your PC. Choose a backup folder and leave Swipe Backup running.
2. Connect both devices to the same trusted Wi-Fi. Scan the QR code with the Android camera to install or pair.
3. Grant access to the photos and videos you want to review. Compare the fingerprint with the PC, then enter the one-time PIN in the Android app.
4. Try one right swipe with a spare photo. Open **Queue** and check the PC copy before considering automatic deletion.

**Privacy** — Pairing credentials, transfers and verification use HTTPS with a pinned PC certificate. The QR landing page, Android download and public certificate discovery still use HTTP. Use trusted Wi-Fi, never forward the ports to the internet and never enter your PIN in a browser. For a first install, prefer the signed APK from GitHub Releases.

## Install the desktop receiver

Open the [release downloads](https://github.com/Duhell/swipe-backup/releases/latest) and expand **Assets**. Choose the installer for your operating system.

| Platform | Download | Installation |
| --- | --- | --- |
| Windows x64 | File ending in `windows-x64-setup.exe` | Run setup as your own user. Setup is unsigned and may download Microsoft Edge WebView2. |
| Linux Mint 22 / Ubuntu 24.04 AMD64 | File ending in `linux-amd64.deb` | Open in the package installer or run `sudo apt install ./Swipe-Backup-v*-linux-amd64.deb` in a folder containing just the desired version. |
| Android 11 or newer | File ending in `android.apk` | Install directly or use the desktop QR. The same signed APK is included in both desktop releases. |

Each release includes `SHA256SUMS`. On Linux, use `sha256sum --ignore-missing -c SHA256SUMS` in the download directory. On Windows, compare the output of `Get-FileHash .\Swipe-Backup-*.exe` with the matching entry.

### Check for updates

On Android or desktop, go to **Settings → App updates** to see the installed version. Choose **Check for updates** to compare it with the latest stable release. If an update is available, choose **View release on GitHub** and download the installer for your device. Installing updates is manual.

Checking contacts GitHub’s public API only when you ask. GitHub receives standard network information such as your IP address. The request omits cookies, pairing details, file names and photos. Local backups work without internet access.

Let active transfers finish, then quit the old desktop receiver from the tray before installing the update. Closing its window keeps it running. Upgrade Android in place with the signed APK from GitHub or the updated receiver’s QR page. Upgrading from v0.8.0 or v0.9.0 keeps your pairing, queue, review history and folder settings.

**Coming from before v0.8.0?** Update both apps and pair once to switch to encrypted transfers. Android discards the old PIN and disarms automatic removal for existing jobs. Earlier backups marked **Size only** are excluded from automatic deletion. Manual removal now checks both copies again, including older entries.

**Previously installed a development build?** Android requires the same signing key for in-place updates. The public APK uses a separate release key. Finish pending backups and verify your copies before switching. Uninstalling a debug build clears pairing, queue and review history. Keep using builds signed by the same development key if you need to retain those records.

## Scan to install or pair

Start the updated desktop app and connect your Android phone to the same trusted Wi-Fi. Scan the QR code with your camera. Click the code on the PC to enlarge it.

- **Already installed** — Tap **Open Swipe Backup**, check the PC address, then follow the fingerprint check below.
- **First install or older version** — Tap **Download Android app**. The PC serves its bundled APK directly. Install it, then return to the page and tap **Open Swipe Backup**. If the browser cannot open the app, start it manually and enter the PC address.
- **Verify the PC** — Tap **Check fingerprint**. Compare all four groups with **PC fingerprint** in the desktop window. If any differ, cancel. Otherwise check **The fingerprints match**, enter the PC’s one-time PIN and tap **Trust this PC**. Pairing rotates the PIN. The QR contains the address only.
- **Reconnect** — A trusted phone reconnects after either app restarts. If the address changes, scan again or enter the new address and check the fingerprint. The app reuses its credential only after the same PC certificate and receiver ID are verified.
- **Revoke a phone** — In desktop **Settings → Trusted phones**, match the phone ID shown in Android Settings, then choose **Revoke → Confirm**. Access requires a new pairing. Existing PC copies stay in place. Android **Forget PC** removes local pairing and disables automatic deletion. Revoke the entry on the PC separately.

The desktop remembers multiple phones. Android keeps one current PC. Switching to a different PC replaces the local pairing. Android protects its device token with Android Keystore. The desktop stores token hashes in `phones.json` and its certificate and private key in `tls.json` under its application configuration directory. Keep that directory private. Changing the PC certificate requires a new fingerprint check. Transport encryption leaves saved media in its original file format.

For a local build without a bundled APK, install the Android app separately. Pairing still works.

## Use the Android app

1. Start the current desktop build. Quit older versions from the tray first so the pairing endpoint is available. Choose a backup folder.
2. Install the Android APK. Allow access to the photos and videos you want to review. The app requests original media access to preserve embedded metadata, which can include location. Android 14 and newer can limit access to selected files.
3. Pair by QR or tap **Pair PC** and enter the displayed IPv4 address including its port. Follow the [fingerprint check](#scan-to-install-or-pair).
4. On **Review**, tap a photo to open it fullscreen. Pinch or double-tap to zoom and drag to pan. Tap once to hide or show the close control. Use Close or Android Back to return to the same photo. Tap a video to play it locally. Tap again for pause and seek controls. Close the player to return to the same card. Swipe left to keep a file or right to queue it. The next preview appears immediately. There is no undo window. If a right swipe opens pairing, swipe again once paired.
5. **Queue** shows progress, verified copies and failures. Transfers run one at a time in an Android data-sync foreground service, including while the app is minimized. Pending entries persist in SQLite and resume when the app reopens. Retry failures with the original PC paired. With the v0.6.0 or newer receiver, retries reuse matching files. **Already on PC** means the receiver verified an existing copy.

### Review without swiping

Turn on **Settings → Review buttons** to tap **Keep**, **Rewind** and **Back up** below the preview. The buttons use the same queue and deletion settings as swipes. Turn the setting off to return to compact swipe hints. Rewind is always tappable when a skip is available.

With a keyboard, focus the preview and use Left to keep, Right to back up, Down to rewind and Enter to open the photo or video. Release the key before the next action.

### Organize new backups on the PC

In **Backup folder → New backups**, choose **One folder** (default), **By year** (`2027`), **By month** (`2027-01`), or **By album** (`Album - Camera`). The receiver remembers this setting. It only applies to future uploads. Existing files stay where they are, including duplicates found under an earlier layout.

Dates use the file modification time and the phone’s time zone offset at that date. Older clients use UTC. Album folders use the last folder name, with unsafe characters replaced. Same-named albums share a destination and missing names use **Album - Other**.

### Monitor and resume transfers

- **Queue** shows phone and PC free space, current file speed, percentage and estimated time remaining. The desktop shows active transfers together and the last phone’s recent free space. Speed is an average since the transfer began. Verification time is separate. A dash means the measurement is unavailable.
- Both apps warn below 1 GiB free. Android reports primary shared storage. The PC checks the destination before starting a file. Free space and retry manually after an insufficient-space error.
- Interrupted jobs pause in SQLite. Android briefly checks for the receiver in the background and keeps checking while the app is open. Reopen the app after longer outages. Uploads restart from the beginning. After three interrupted retransmissions of a file, check Wi-Fi and use **Retry failed on paired PC**.
- Paused jobs resume only for the original receiver. If the PC reports that your phone is no longer trusted, verify the fingerprint and pair again. Older jobs without an ID require manual retry after a failure.
- Choose **Keep on phone** on a paused item to dismiss it. Failed checksums, changed media and storage errors never qualify for automatic deletion.

### Choose albums and browse skips

Tap **All albums** above the photo to select one or more accessible Android folders. Each folder shows its remaining review count. Tap **Review** to apply your choices. The app remembers your selection across restarts. Choose **All albums** again to include new folders automatically. The count above the photo includes all unreviewed files in the selection, even beyond the first 50 cards.

Tap **Skipped** to see kept photos and videos in the selected albums grouped by local modification date. Tap thumbnails to select several, including across pages, then tap **Back up selected**. With automatic deletion enabled, confirm the batch first. Returning to Review leaves unselected files skipped. The gallery retains new skips beyond the 50-item rewind limit and imports the skips still recorded by v0.5.0. Older records cannot reliably identify skipped files.

### Recover a skipped file

Swipe **down** once per skipped item or tap **Rewind**. The app remembers up to 50 left swipes across restarts, including after you reach the end. Swipe right on the recovered item to queue it. Swipe left or tap **Resume** to leave it on the phone. Either way you return to your place in Review.

For example, after skipping A, B, C and D, pull down three times to see D, C and B. Swipe right on B to back it up and resume at E. The other three stay skipped. Rewind never cancels a transfer or brings back a completed backup.

Only skips made from v0.5.0 onward are recorded in order. Files that have changed, disappeared or lost access may no longer be available. A color cue and a short vibration on supported devices indicate a full swipe. Release before crossing the threshold to cancel.

### Removing originals

**Phone originals stay in place by default.** In **Queue**, choose **Keep copies** to clear saved entries without deleting files. Choose **Remove originals** to check up to 100 saved items for the paired PC. Removal is permanent.

Starting with the v1.0.0 Android app, every removal requires a fresh comparison of the phone original and a PC copy. Keep the PC online with the correct backup folder selected. Android reads the original and the PC checks for the same byte count and SHA-256 checksum. The app rechecks the phone file’s identity before asking Android to delete it. A failed check stops the entire removal request. If a copy is missing, use **Retry failed on paired PC** and review the result.

On Android 12 or newer, **Settings → Delete automatically** requires confirmation and Android media management access. It applies to newly queued right swipes, **Back up** taps and confirmed gallery backups. Return to Review to process pending removals one at a time. Turning the switch off cancels pending automatic removals. Keep another independent backup of important files.

Read [Permissions, metadata and deletion](PRIVACY.md) for what each device stores, how to revoke access and what to do if verification fails.

### Duplicate detection

The receiver checks same-size regular media files in the chosen folder and, from v0.7.0, one level inside folders matching the year, month or album naming patterns. It skips symbolic links and unrelated directories. A matching SHA-256 reuses the existing file and preserves its name and date. Different contents with the same name get a numbered filename. This saves storage. The original still travels over Wi-Fi and needs temporary disk space during upload.

A matching PC file can have a different name. Moving it outside the current backup folder or its supported subfolders prevents verification. Both new files and duplicates receive the same pre-removal check in the v1.0.0 Android app.

The deck generates bounded, aspect-preserving previews from the original media for the current and next two files and the previous skip. It loads up to 50 unreviewed items and refills when exhausted. Clearing app data removes pairing, review history and the queue.

## Build Android

The mobile client uses Quasar, Vue, Capacitor and Android MediaStore. The desktop uses Rust, Tauri, Vue and Axum. Installer binaries and signing keys are excluded from Git.

Use Node.js 22 or newer, JDK 21, Android SDK platform 36, build tools 35.0.0 and platform tools. Set JAVA_HOME and ANDROID_HOME to your installations. For example, on Linux with a JDK at the path below, run

```sh
export JAVA_HOME="$HOME/.local/share/swipe-jdk"
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
cd mobile
npm ci
npm test
npm run apk
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

The APK is debug-signed for testing. The Vite browser preview cannot access Android media or perform transfers. The native app is required.

## Verify with a phone

Use expendable copies. With automatic deletion off, swipe left on one file and right on several others. Check the queue and compare the files on the PC. Minimize during a transfer and return to Review. Move one test copy outside the backup folder. Confirm that manual cleanup in Queue keeps the entire batch. Retry the failed backup, verify the PC copy and test manual cleanup again. Enable automatic deletion on a supported phone and repeat with new test copies. Stop the receiver to check that failed transfers preserve originals. Restart and verify that the original phone reconnects without a new PIN.

## Run the desktop app

Use Rust stable, Node.js with npm and the Tauri 2 desktop prerequisites. On Linux Mint 22, the native build packages include:

```sh
sudo apt install build-essential pkg-config libwebkit2gtk-4.1-dev libayatana-appindicator3-dev
```

From the project root:

```sh
cd desktop
npm ci
npm run tauri dev
```

Local desktop builds embed `mobile/android/app/build/outputs/apk/debug/app-debug.apk` if present. Set `SWIPE_BACKUP_APK` to the absolute path of a signed APK to override it. Rebuild the desktop whenever the APK changes.

To package a release on the target OS, build the Android APK first, then run `npm ci` in `desktop/` and use `npm run tauri build -- --bundles deb` on Linux or `npm run tauri build -- --bundles nsis` on Windows with the MSVC Rust toolchain. The installers are under `src-tauri/target/release/bundle/`.

For a standalone executable, run `npm run tauri build -- --no-bundle` from desktop. On Linux the result is `src-tauri/target/release/swipe-backup`. Add `--debug` for a faster build under `target/debug`. Keep both lockfiles. Keep tauri-macros and tauri-codegen at 2.6.3 with Tauri 2.11.6. Later 2.8.1 builds caused incompatible menu and Windows icon APIs.

The first launch uses **Pictures/Swipe Backup** by default. **Change** selects and remembers a writable folder. In-progress transfers finish in their original folder. The last 20 successful uploads are shown for this session. Close the window to leave the receiver running. Use the tray menu to reopen or quit. Restarting generates a new six-digit PIN.

The public HTTP listener uses IPv4 TCP 47821. HTTPS uses the next port, 47822. Set `SWIPE_BACKUP_PORT` to change the base port (1–65534). Allow both ports on the trusted LAN only. The displayed address follows the default route, which a VPN can change.

## Test from a second device

Use expendable media and leave automatic deletion off. Pair through the Android app, send a test photo and compare the PC bytes against the original. Restart the PC app, then send a renamed copy to check both persistent pairing and duplicate detection. Revoke that phone and verify that a new backup cannot complete until you pair again.

## Upload contract

Only `GET /android`, `GET /SwipeBackup.apk` and `GET /certificate` are public on the HTTP port. Discovery returns the DER certificate. Compare the first eight bytes of its SHA-256 digest as four groups of four hexadecimal digits with the PC display. Pin the full certificate before sending credentials. All `/v1` requests use HTTPS on the next port.

Enroll with `POST /v1/enroll` using `X-Swipe-PIN` and an optional `X-Swipe-Phone` model label. HTTP 204 returns `X-Swipe-Token` and `X-Swipe-Device`. Treat the token as a secret. Send it as a bearer credential on subsequent requests.

Check `GET /v1/pair` before each upload. Require HTTP 204 and `X-Swipe-Checksum: sha256`. Clients may send `X-Swipe-Phone-Free` (bytes). The receiver returns its persistent `X-Swipe-Receiver` ID and `X-Swipe-Free` when available. Android compares the ID with the queued target and sends it on upload and duplicate verification. A mismatch returns HTTP 409.

Send one request per file to `POST /v1/files/{name}`. Percent-encode the original UTF-8 filename as one path segment. Send raw bytes without multipart framing or compression.

| Header | Required value |
| --- | --- |
| Authorization | Bearer followed by a space and the device token |
| Content-Length | Exact original byte count, greater than zero |
| X-Modified-Ms | Original modification time as Unix milliseconds |

Optional upload headers include `X-Swipe-Album` (percent-encoded UTF-8 folder label) and `X-Swipe-Offset` (minutes east of UTC at modification time).

The server validates the filename and media extension, streams to a temporary file, sets the modification time, syncs and verifies the byte count, then saves without overwriting. Collisions become sample (1).jpg, sample (2).jpg and so on. Both endpoints calculate SHA-256 while streaming. The receiver returns its digest after publishing the complete file or verifying an identical existing copy. This checks the transferred bytes. HTTPS protects the transfer. The receipt cannot detect subsequent disk damage. For a three-byte test body containing `abc`, the receipt looks like

```json
{"saved":true,"duplicate":false,"name":"sample.jpg","bytes":3,"sha256":"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad","received":1700000000}
```

The returned name is the saved path relative to the backup folder. The received timestamp uses Unix seconds. Only consider removal from the phone after HTTP 201 with saved set to true and both a matching integer byte count and a matching lowercase SHA-256 digest. Keep the original on every error, missing response or mismatch. Before every removal, Android v1.0.0 hashes the current phone original and sends an authenticated `POST /v1/duplicates/{bytes}` with `X-Swipe-SHA256` for the fresh digest. Only HTTP 204 confirms the existing copy. A missing match returns HTTP 404.

Common errors include 400 for invalid metadata, filename or body, 401 for a wrong PIN or invalid device token, 403 for a non-local client, 408 after 60 seconds without a chunk, 429 after ten failed PIN attempts in a rolling minute across all clients and 507 for storage errors.

## Development checks

Run the gesture, queue and receipt tests from `mobile/` with Node.js and JDK 21.

```sh
npm test
javac -d android/app/build/receipt-test android/app/src/main/java/app/swipebackup/mobile/Receipt.java test/ReceiptTest.java
java -cp android/app/build/receipt-test app.swipebackup.mobile.ReceiptTest
```

Run the desktop checks in `desktop/` after `npm ci` and installing the native build dependencies.

```sh
npm run build
cd src-tauri
cargo fmt --check
cargo test --locked
cargo clippy --locked --all-targets -- -D warnings
```

## Release a new version

Start from a clean checkout on `main` with the latest release tag available. Replace `1.0.1` with the next version.

```sh
git fetch --tags
node scripts/release.mjs prepare 1.0.1
git diff
```

The script updates both package manifests and lockfiles, Rust and Tauri versions, Android version name and code, and drafts a dated [changelog](CHANGELOG.md) entry from commits since the current tag. Edit the draft into user-facing changes, review it and run the checks above. Then publish the version.

```sh
node scripts/release.mjs notes v1.0.1
git add CHANGELOG.md desktop mobile
git commit -m "Release 1.0.1"
git tag v1.0.1
git push origin main
git push origin v1.0.1
```

The [release workflow](.github/workflows/release.yml) rejects mismatched tags, version files and missing changelog entries. It signs one APK, embeds it in both installers on native runners and publishes the three files and checksums with the matching changelog notes. The [checks workflow](.github/workflows/checks.yml) runs on pull requests and pushes to main without signing credentials.

For maintainers of a fork, configure two Actions secrets before tagging. `ANDROID_KEYSTORE_BASE64` holds a base64-encoded PKCS12 keystore with alias `swipe-backup`. `ANDROID_KEYSTORE_PASSWORD` is the shared store and key password. Keep an offline backup of the original signing key and password. The release job stops when either secret is missing.

## Contributing

- Keep credentials, local SDK paths, personal media and generated installers out of Git. Redact QR codes, session PINs, addresses and personal filenames in issue reports.
- Test on a spare folder with expendable media. Include a portrait photo, a panorama and a video. Confirm playback never advances the deck and a wrong checksum leaves the original intact.

## License

Swipe Backup is licensed under the [MIT License](LICENSE).

Manrope is bundled locally under the [SIL Open Font License](mobile/public/Manrope-LICENSE.txt).
