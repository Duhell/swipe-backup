# Swipe Backup

Review photos and videos on Android and back up selected originals to your own PC over trusted Wi-Fi. Swipe left to keep a file on the phone. Swipe right to queue a backup. Swipe down to revisit a skipped file. No cloud account is needed.

[Download the latest release](https://github.com/Duhell/swipe-backup/releases/latest) · [What's new](CHANGELOG.md) · [Build from source](#build-android)

## Quick start

1. Install the desktop receiver for your PC. Choose a backup folder and leave Swipe Backup running.
2. Connect both devices to the same trusted Wi-Fi. Scan the QR code with the Android camera to install or pair.
3. Grant access to the photos and videos you want to review. Confirm that the address matches the PC.
4. Try one right swipe with a spare photo. Open **Queue** and check the PC copy before considering automatic deletion.

**Privacy** — Transfers use unencrypted HTTP. Keep the receiver on a trusted network. Never forward its port to the internet or share a pairing QR or PIN.

## Install the desktop receiver

Open the [release downloads](https://github.com/Duhell/swipe-backup/releases/latest) and expand **Assets**. Choose the installer for your operating system.

| Platform | Download | Installation |
| --- | --- | --- |
| Windows x64 | File ending in `windows-x64-setup.exe` | Run setup as your own user. Setup is unsigned and may download Microsoft Edge WebView2. |
| Linux Mint 22 / Ubuntu 24.04 AMD64 | File ending in `linux-amd64.deb` | Open in the package installer or run `sudo apt install ./Swipe-Backup-v*-linux-amd64.deb` in a folder containing just the desired version. |
| Android 11 or newer | File ending in `android.apk` | Install directly or use the desktop QR. The same signed APK is included in both desktop releases. |

Each release includes `SHA256SUMS`. On Linux, use `sha256sum --ignore-missing -c SHA256SUMS` in the download directory. On Windows, compare the output of `Get-FileHash .\Swipe-Backup-*.exe` with the matching entry.

**Updating** — Upgrade the desktop first. Quit older receivers from the tray before launching the new version. Closing the window leaves the receiver running. Existing folder settings are retained. Android 0.4.0 and later require SHA-256 support on the receiver. Earlier backups marked **Size only** are excluded from automatic deletion. Inspect those PC copies before manual removal.

**Previously installed a development build?** Android requires the same signing key for in-place updates. The public APK uses a separate release key. Finish pending backups and verify your copies before switching. Uninstalling a debug build clears pairing, queue and review history. Keep using builds signed by the same development key if you need to retain those records.

## Scan to install or pair

Start the updated desktop app and connect your Android phone to the same trusted Wi-Fi. Scan the QR code with your camera. Click the code on the PC to enlarge it.

- **Already installed** — Tap **Open Swipe Backup**, check that the displayed PC address matches your desktop, then tap **Pair with PC**.
- **First install or older version** — Tap **Download Android app**. The PC serves its bundled APK directly. Install it, then return to the page and tap **Open Swipe Backup**. If the browser cannot open the app, start it manually and enter the address and PIN.
- **Privacy** — Treat the QR as a PIN. It carries the session PIN in the URL fragment. Settings can hide the QR and pairing details. The installer and landing page are accessible to local clients without a PIN. Pairing and uploads still require the PIN. Use only trusted Wi-Fi because HTTP is unencrypted.

For a local build without a bundled APK, install the Android app separately. Pairing still works.

## Use the Android app

1. Start the current desktop build. Quit older versions from the tray first so the pairing endpoint is available. Choose a backup folder.
2. Install the Android APK. Allow access to the photos and videos you want to review. The app requests original media access to preserve embedded metadata, which can include location. Android 14 and newer can limit access to selected files.
3. Pair by QR or tap **Pair PC** and enter the displayed IPv4 address including its port and six-digit PIN. To update the PIN after a receiver restart, use **Settings → Backup PC**.
4. On **Review**, tap a photo to open it fullscreen. Pinch or double-tap to zoom and drag to pan. Tap once to hide or show the close control. Use Close or Android Back to return to the same photo. Tap a video to play it locally. Tap again for pause and seek controls. Close the player to return to the same card. Swipe left to keep a file or right to queue it. The next preview appears immediately. There is no undo window. If a right swipe opens pairing, swipe again once paired.
5. **Queue** shows progress, verified copies and failures. Transfers run one at a time in an Android data-sync foreground service, including while the app is minimized. Pending entries persist in SQLite and resume when the app reopens. Retry failures with the original PC paired. With the v0.6.0 or newer receiver, retries reuse matching files. **Already on PC** means the receiver verified an existing copy.

### Organize new backups on the PC

In **Backup folder → New backups**, choose **One folder** (default), **By year** (`2027`), **By month** (`2027-01`), or **By album** (`Album - Camera`). The receiver remembers this setting. It only applies to future uploads. Existing files stay where they are, including duplicates found under an earlier layout.

Dates use the file modification time and the phone’s time zone offset at that date. Older clients use UTC. Album folders use the last folder name, with unsafe characters replaced. Same-named albums share a destination and missing names use **Album - Other**.

### Monitor and resume transfers

- **Queue** shows phone and PC free space, current file speed, percentage and estimated time remaining. The desktop shows active transfers together and the last phone’s recent free space. Speed is an average since the transfer began. Verification time is separate. A dash means the measurement is unavailable.
- Both apps warn below 1 GiB free. Android reports primary shared storage. The PC checks the destination before starting a file. Free space and retry manually after an insufficient-space error.
- With v0.7.0 on both devices, interrupted jobs pause in SQLite. Android briefly checks for the receiver in the background and keeps checking while the app is open. Reopen the app after longer outages. Uploads restart from the beginning. After three interrupted retransmissions of a file, check Wi-Fi and use **Retry failed on paired PC**.
- Use **Pair PC** again after a receiver restart or address change. The current PIN and the original receiver ID must match before paused work resumes. The ID helps distinguish computers sharing an address. Transfers remain unencrypted and require trusted Wi-Fi. Older jobs without an ID require manual retry after a failure.
- Choose **Keep on phone** on a paused item to dismiss it. Failed checksums, changed media and storage errors never qualify for automatic deletion.

### Choose albums and browse skips

Tap **All albums** above the photo to select one or more accessible Android folders. Each folder shows its remaining review count. Tap **Review** to apply your choices. The app remembers your selection across restarts. Choose **All albums** again to include new folders automatically. The count above the photo includes all unreviewed files in the selection, even beyond the first 50 cards.

Tap **Skipped** to see kept photos and videos in the selected albums grouped by local modification date. Tap thumbnails to select several, including across pages, then tap **Back up selected**. With automatic deletion enabled, confirm the batch first. Returning to Review leaves unselected files skipped. The gallery retains new skips beyond the 50-item rewind limit and imports the skips still recorded by v0.5.0. Older records cannot reliably identify skipped files.

### Recover a skipped file

Swipe **down** once per skipped item or tap **Rewind**. The app remembers up to 50 left swipes across restarts, including after you reach the end. Swipe right on the recovered item to queue it. Swipe left or tap **Resume** to leave it on the phone. Either way you return to your place in Review.

For example, after skipping A, B, C and D, pull down three times to see D, C and B. Swipe right on B to back it up and resume at E. The other three stay skipped. Rewind never cancels a transfer or brings back a completed backup.

Only skips made from v0.5.0 onward are recorded in order. Files that have changed, disappeared or lost access may no longer be available. A color cue and a short vibration on supported devices indicate a full swipe. Release before crossing the threshold to cancel.

### Removing originals

By default the app keeps verified originals on the phone. Open **Queue** to remove up to 100 verified originals at once, or choose **Keep copies** to clear verified entries without deleting files. Failed transfers never qualify for deletion.

On Android 12 or newer, turn on **Settings → Delete automatically**, confirm and grant Android media management access. Only new right swipes and confirmed gallery backups qualify. The app requires HTTP 201, `saved: true`, the original byte count and a matching SHA-256 checksum. It then rechecks the original MediaStore identity and modification generation before asking Android to permanently delete it. Removals are grouped between swipes on the Review screen. If you minimize the app, return to Review to finish removals. Turning the switch off disarms pending automatic removals. System access can also be revoked in Android settings.

### Duplicate detection

The receiver checks same-size regular media files in the chosen folder and, from v0.7.0, one level inside folders matching the year, month or album naming patterns. It skips symbolic links and unrelated directories. A matching SHA-256 reuses the existing file and preserves its name and date. Different contents with the same name get a numbered filename. This saves storage. The original still travels over Wi-Fi and needs temporary disk space during upload.

Before removing a duplicate, Android v0.6.0 or newer also asks the paired receiver to read and hash its copy again. If that fails, the phone keeps the original. Check the folder and connection, then retry from Queue. Use at least v0.6.0 on both devices for this protection. Older phones lack this additional check and older receivers store separate copies.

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

Use expendable copies. With automatic deletion off, swipe left on one file and right on several others. Check the queue and compare the files on the PC. Minimize during a transfer and return to Review. Test manual cleanup from Queue. Enable automatic deletion on a supported phone and repeat with new test copies. Stop the receiver to check that failed transfers preserve originals. Restart, pair with the new PIN and retry.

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

Only use this on trusted Wi-Fi. HTTP carries the PIN and media without encryption. The receiver listens on IPv4 TCP port 47821 and accepts private, link-local and loopback IPv4 clients. Set the SWIPE_BACKUP_PORT environment variable before launch to override port 47821. The displayed address follows the default route, which a VPN can change. Keep this port off the public internet.

## Test from a second device

Connect to the same network. Use the address from the window and a test photo named sample.jpg. This example uses GNU stat for the original modification time in seconds.

```bash
read -rp 'PC address including port: ' address
read -rsp 'Pairing PIN: ' pin
echo
curl --fail-with-body -H "Authorization: Bearer $pin" \
  -H "X-Modified-Ms: $(stat -c %Y sample.jpg)000" \
  --data-binary @sample.jpg "http://$address/v1/files/sample.jpg"
unset pin
```

Expect HTTP 201, a new entry in Recently received and a byte-for-byte copy in the chosen folder. Repeat to check that the receipt reports a duplicate and the folder still holds just one copy. If unreachable, check that local clients can communicate over Wi-Fi and that the PC firewall permits the connection from the device.

## Upload contract

Check the address and PIN with `GET /v1/pair` using the same Authorization header. HTTP 204 confirms authentication. The mobile client also requires the response header `X-Swipe-Checksum: sha256` before sending media. Repeat the check before each upload.

v0.7.0 clients send optional `X-Swipe-Phone-Free` (bytes) on pairing. The receiver returns its persistent `X-Swipe-Receiver` ID and `X-Swipe-Free` (available bytes when known). Android compares the ID with the queued target and sends it on upload and duplicate verification. A mismatching ID returns HTTP 409. The ID is a routing safeguard, not a cryptographic identity.

Send one request per file to `POST /v1/files/{name}`. Percent-encode the original UTF-8 filename as one path segment. Send raw bytes without multipart framing or compression.

| Header | Required value |
| --- | --- |
| Authorization | Bearer followed by a space and the six PIN digits, including leading zeros |
| Content-Length | Exact original byte count, greater than zero |
| X-Modified-Ms | Original modification time as Unix milliseconds |

Optional upload headers include `X-Swipe-Album` (percent-encoded UTF-8 folder label) and `X-Swipe-Offset` (minutes east of UTC at modification time).

The server validates the filename and media extension, streams to a temporary file, sets the modification time, syncs and verifies the byte count, then saves without overwriting. Collisions become sample (1).jpg, sample (2).jpg and so on. Both endpoints calculate SHA-256 while streaming. The receiver returns its digest after publishing the complete file or verifying an identical existing copy. This checks the transferred bytes. It does not authenticate the peer, encrypt the network, or detect subsequent disk damage. For a three-byte test body containing `abc`, the receipt looks like

```json
{"saved":true,"duplicate":false,"name":"sample.jpg","bytes":3,"sha256":"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad","received":1700000000}
```

The returned name is the saved path relative to the backup folder. The received timestamp uses Unix seconds. Only consider removal from the phone after HTTP 201 with saved set to true and both a matching integer byte count and a matching lowercase SHA-256 digest. Keep the original on every error, missing response or mismatch. For a receipt with `duplicate: true`, Android stores the verified digest and sends an authenticated `POST /v1/duplicates/{bytes}` with `X-Swipe-SHA256` before removal. Only HTTP 204 confirms the existing copy. A missing match returns HTTP 404.

Common errors include 400 for invalid metadata, filename or body, 401 for a wrong PIN, 403 for a non-local client, 408 after 60 seconds without a chunk, 429 after ten failed PIN attempts in a rolling minute across all clients and 507 for storage errors.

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

Start from a clean checkout on `main` with the latest release tag available. Replace `0.7.1` with the next version.

```sh
git fetch --tags
node scripts/release.mjs prepare 0.7.1
git diff
```

The script updates both package manifests and lockfiles, Rust and Tauri versions, Android version name and code, and drafts a dated [changelog](CHANGELOG.md) entry from commits since the current tag. Edit the draft into user-facing changes, review it and run the checks above. Then publish the version.

```sh
node scripts/release.mjs notes v0.7.1
git add CHANGELOG.md desktop mobile
git commit -m "Release 0.7.1"
git tag v0.7.1
git push origin main
git push origin v0.7.1
```

The [release workflow](.github/workflows/release.yml) rejects mismatched tags, version files and missing changelog entries. It signs one APK, embeds it in both installers on native runners and publishes the three files and checksums with the matching changelog notes. The [checks workflow](.github/workflows/checks.yml) runs on pull requests and pushes to main without signing credentials.

For maintainers of a fork, configure two Actions secrets before tagging. `ANDROID_KEYSTORE_BASE64` holds a base64-encoded PKCS12 keystore with alias `swipe-backup`. `ANDROID_KEYSTORE_PASSWORD` is the shared store and key password. Keep an offline backup of the original signing key and password. The release job stops when either secret is missing.

## Contributing

- Keep credentials, local SDK paths, personal media and generated installers out of Git. Redact QR codes, session PINs, addresses and personal filenames in issue reports.
- Test on a spare folder with expendable media. Include a portrait photo, a panorama and a video. Confirm playback never advances the deck and a wrong checksum leaves the original intact.

## License

Swipe Backup is licensed under the [MIT License](LICENSE).

Manrope is bundled locally under the [SIL Open Font License](mobile/public/Manrope-LICENSE.txt).
