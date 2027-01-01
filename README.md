# Swipe Backup

Review local photos and videos on Android and move selected originals to a desktop receiver over trusted Wi-Fi. The desktop app uses Rust, Tauri, Vue and Axum. The Android app uses Quasar, Vue and Capacitor with a Java bridge for MediaStore and streaming transfers.

## Install the desktop receiver

Use the installer for your 64-bit PC in `installers/`. Quit any earlier Swipe Backup instance from the system tray before launching the new version. Closing the window leaves the receiver running.

- **Linux Mint / Ubuntu** — Open the AMD64 .deb in the package installer, or run `sudo apt install ./installers/swipe-backup_0.3.0_amd64.deb` from the project root.
- **Windows x64** — Run `Swipe-Backup-0.3.0-windows-x64-setup.exe` under your own account. The installer is unsigned. Setup may need internet access for Microsoft Edge WebView2.
- Launch **Swipe Backup** from the application menu. Verify the backup folder and pair the phone using the current PIN. Existing folder settings are kept for the same desktop user.

## Scan to install or pair

Start the updated desktop app and connect your Android phone to the same trusted Wi-Fi. Scan the QR code with your camera. Click the code on the PC to enlarge it.

- **Already installed** — Tap **Open Swipe Backup**, check that the displayed PC address matches your desktop, then tap **Pair with PC**.
- **First install or older version** — Tap **Download Android app**. The PC serves its bundled debug APK directly. Install it, then return to the page and tap **Open Swipe Backup**. If the browser cannot open the app, start it manually and enter the address and PIN.
- **Privacy** — Treat the QR as a PIN. It carries the session PIN in the URL fragment. Settings can hide the QR and pairing details. The installer and landing page are accessible to local clients without a PIN. Pairing and uploads still require the PIN. Use only trusted Wi-Fi because HTTP is unencrypted.

Build the mobile APK before the desktop app to bundle the current Android client. The Rust build copies `mobile/android/app/build/outputs/apk/debug/app-debug.apk` into the executable. Without this file the desktop still supports pairing and the page hides the download. Rebuild the desktop after updating the APK.

## Use the Android app

1. Start the current desktop build. Quit older versions from the tray first so the pairing endpoint is available. Choose a backup folder.
2. Install the debug APK on Android 11 or newer. Allow access to the photos and videos you want to review. The app requests original media access to preserve embedded metadata, which can include location. Android 14 and newer can limit access to selected files.
3. Pair by QR or tap **Pair PC** and enter the displayed IPv4 address including its port and six-digit PIN. To update the PIN after a receiver restart, use **Settings → Backup PC**.
4. On **Review**, swipe left to keep a file or right to queue it. The next preview appears immediately. There is no undo window. If a right swipe opens pairing, swipe again once paired.
5. **Queue** shows progress, verified copies and failures. Transfers run one at a time in an Android data-sync foreground service, including while the app is minimized. Pending entries persist in SQLite and resume when the app reopens. Retry failures with the original PC paired. A lost receipt can leave a duplicate, so check the backup folder first.

### Removing originals

By default the app keeps verified originals on the phone. Open **Queue** to remove up to 100 verified originals at once, or choose **Keep copies** to clear verified entries without deleting files. Failed transfers never qualify for deletion.

On Android 12 or newer, turn on **Settings → Delete automatically**, confirm and grant Android media management access. Only new right swipes qualify. The app requires HTTP 201, saved true and the original byte count, then rechecks the original MediaStore identity and modification generation before asking Android to permanently delete it. Removals are grouped between swipes on the Review screen. If you minimize the app, return to Review to finish removals. Turning the switch off disarms pending automatic removals. System access can also be revoked in Android settings.

The deck preloads thumbnails for the current and next two files. It loads up to 50 unreviewed items and refills when exhausted. Clearing app data removes pairing, review history and the queue.

## Build Android

Use Node.js 22 or newer, JDK 21, Android SDK platform 36, build tools 35.0.0 and platform tools. Set JAVA_HOME and ANDROID_HOME to your installations. On the Linux Mint machine used for development:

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

To package a release on the target OS, build the Android APK first, then run `npm ci` in `desktop/` and use `npm run tauri build -- --bundles deb` on Linux or `npm run tauri build -- --bundles nsis` on Windows with the MSVC Rust toolchain. The installers are under `src-tauri/target/release/bundle/`.

For a standalone executable, run `npm run tauri build -- --no-bundle` from desktop. On Linux the result is `src-tauri/target/release/swipe-backup`. Add `--debug` for a faster build under `target/debug`. Keep both lockfiles. Tauri 2.11.6 uses tauri-macros 2.6.3 here because 2.8.1 produced an UnexpectedMenuKind compile error.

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

Expect HTTP 201, a new entry in Recently received and a byte-for-byte copy in the chosen folder. Repeat to check that both copies remain. If unreachable, check that local clients can communicate over Wi-Fi and that the PC firewall permits the connection from the device.

## Upload contract

Check the address and PIN with `GET /v1/pair` using the same Authorization header. HTTP 204 confirms authentication. Repeat the check before each upload.

Send one request per file to `POST /v1/files/{name}`. Percent-encode the original UTF-8 filename as one path segment. Send raw bytes without multipart framing or compression.

| Header | Required value |
| --- | --- |
| Authorization | Bearer followed by a space and the six PIN digits, including leading zeros |
| Content-Length | Exact original byte count, greater than zero |
| X-Modified-Ms | Original modification time as Unix milliseconds |

The server validates the filename and media extension, streams to a temporary file, sets the modification time, syncs and verifies the byte count, then saves without overwriting. Collisions become sample (1).jpg, sample (2).jpg and so on. Verification is by size, not checksum. A successful response looks like:

```json
{"saved":true,"name":"sample.jpg","bytes":12345,"received":1700000000}
```

The returned name is the actual saved filename. The received timestamp uses Unix seconds. Only consider removal from the phone after HTTP 201 with saved set to true and bytes equal to the original size. Keep the original on every error, missing response or mismatch. A lost acknowledgement followed by a retry can produce a duplicate.

Common errors include 400 for invalid metadata, filename or body, 401 for a wrong PIN, 403 for a non-local client, 408 after 60 seconds without a chunk, 429 after ten failed PIN attempts in a rolling minute across all clients and 507 for storage errors.

## Development checks

Run in desktop:

```sh
npm run build
cd src-tauri
cargo fmt --check
cargo test --locked
cargo clippy --locked --all-targets -- -D warnings
```
