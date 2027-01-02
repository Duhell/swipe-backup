# Swipe Backup privacy and file removal

Swipe Backup copies the photos and videos you choose to a paired PC. It keeps the phone originals by default. You can review the same information on your phone under **Settings → Permissions and privacy**.

## Android access

| Access | What Swipe Backup uses it for | Your choices |
| --- | --- | --- |
| Photos and videos | Show previews and read files for backup. Android 11 and 12 use shared storage read access. Android 13 and newer have separate photo and video permissions. | Android 14 and newer can share selected items. Change access under **Settings → Photo access** or in Android app permissions. |
| Media location | Read original media with its embedded metadata, including any GPS tags. Swipe Backup does not track live location. | If Android cannot supply the original, the transfer or removal check fails and the phone copy stays in place. |
| Network | Connect to your PC and check GitHub Releases on request. | Review works offline. Backups and removal checks need the PC on the local network. Only the optional release check needs internet. |
| Foreground data sync | Run the transfer queue while the app is minimized. | Reopen Swipe Backup if Android stops a long transfer. Pending jobs are stored on the phone. |
| Media management | On Android 12 and newer, allow permanent removal without an individual system prompt after you enable **Delete automatically**. | Optional. Leave it off for manual cleanup. You can turn the switch off and revoke special access in Android settings. Android 11 uses manual cleanup. |

## What moves between devices

- **Pairing** sends a phone model label and a one-time PIN to the PC. Compare all four fingerprint groups on both screens first. A trusted phone sends a device credential on later requests.
- **Backup** sends the original bytes, file name, size, last modification time, time zone offset and album folder label. Embedded data such as GPS coordinates, dates and camera details stays in the file. A preview is only for display. A backup uses the full original.
- **Status and verification** exchange available storage, receiver ID, sizes and SHA-256 checksums. Before removal Android sends a fresh checksum for comparison. This does not upload the file a second time.
- **Updates** contact GitHub’s public release API only when you choose **Check for updates**. GitHub receives normal connection information such as your IP address. The check sends no media, filenames, pairing credentials or cookies. Opening GitHub in the browser uses that browser’s settings.

Pairing credentials, backups and copy checks travel over HTTPS pinned to the PC certificate. The QR code contains a local address. The landing page, APK download and public certificate use HTTP. Use trusted Wi-Fi, keep ports 47821 and 47822 off the public internet and never enter a PIN in a browser. For a first install, prefer the [signed release APK](https://github.com/Duhell/swipe-backup/releases/latest).

## What stays on each device

**Phone.** The app stores review history, album choices, settings, the selected PC, its certificate and a credential protected by Android Keystore. The local transfer queue includes media identifiers, file names, destination, status and duplicate checksums. Clearing app data or uninstalling removes these records and pending jobs. Finish transfers first.

**PC.** Saved files stay in the chosen folder in their original format. Anyone with access to that folder may read them. A cloud-synced folder can upload them through its sync provider. Use a private local folder and disk encryption if appropriate. The desktop stores folder preferences, receiver identity, a private TLS key, trusted phone labels and credential hashes in its app configuration. Protect that directory. The recent list shows up to 20 transfers in memory and resets when the receiver quits.

**Disconnecting.** Android **Forget PC** clears the current pairing and disables automatic deletion. On desktop use **Settings → Trusted phones → Revoke** to remove the phone’s access. Neither action erases saved PC files. A paused job for another receiver requires the original PC.

## What happens before deletion

1. A new upload needs a complete receipt with the same byte count and SHA-256 checksum. An interrupted or failed upload cannot authorize deletion.
2. Starting with Android app v1.0.0, the app reads the phone original again. The paired receiver searches the current backup folder and supported year, month and album subfolders for a file with matching size and SHA-256. A renamed matching copy can qualify. A file moved outside those folders will not.
3. Android checks the MediaStore identity, name, modification generation, time and size again before requesting removal. If any check fails, the app submits no deletion request for that batch. Large videos and batches can take time to read on both devices.
4. Android performs permanent removal. There is no in-app undo. Keep the PC connected and avoid moving or editing files during cleanup. These checks cannot protect against later disk failure or changes made after verification. Keep another independent copy of irreplaceable media.

### Choose how to handle originals

- **Keep copies** clears the saved queue entries and leaves the files on both devices. It does not reset review history.
- **Remove originals** checks up to 100 saved entries for the currently paired PC. Read the count and confirm in the app. If Android asks for permission, declining keeps the originals. Older **Size only** entries require fresh matching checksums and are never removed automatically.
- **Delete automatically** is off by default. Enabling it applies to newly queued swipes, button taps and confirmed gallery selections. Return to Review to process eligible files individually. Turning it off cancels pending automatic removals. It cannot reverse a request already handed to Android.
- **If a check fails**, keep both devices connected, confirm photo access and check which backup folder is selected. Use **Retry failed on paired PC** to restore a missing copy. A failed removal check leaves that item for manual cleanup. If you edited the original, refresh the library and back up the edited version separately.
