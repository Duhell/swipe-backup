# Swipe Backup

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

Android users reviewing large batches of personal photos and videos with one hand and a nearby Linux or Windows PC.

## Product Purpose

Review quickly while a local backup queue transfers originals. Give the photo as much room as possible. Keep transfer status and swipe directions compact.

## Operating Context

The mobile app runs in a Capacitor WebView with Android MediaStore. Pair with a local desktop receiver using a QR code or address, a fingerprint check and a one-time PIN on trusted Wi-Fi. The receiver can serve the Android installer.

## Capabilities and Constraints

Keep Review, Queue and Settings. A left swipe keeps the original and a right swipe queues a backup immediately. The queue survives restarts. Preserve originals on any transfer or verification failure. Automatic deletion requires explicit opt-in and Android permission. Disclose permanent removal. Require pinned HTTPS for backups and explain that the installer page uses HTTP.
