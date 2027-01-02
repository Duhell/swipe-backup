package app.swipebackup.mobile;

import android.net.Uri;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;
import org.json.JSONException;
import org.json.JSONObject;

/** The only network destinations accepted are literal LAN IPv4 addresses. */
final class Receiver {
    private final String base;
    private final String pin;
    private String identity = "";
    long free = -1;

    static long phoneFree() {
        return android.os.Environment.getExternalStorageDirectory().getUsableSpace();
    }

    Receiver(String address, String pin) throws IOException {
        if (!address.matches("([0-9]{1,3}\\.){3}[0-9]{1,3}:[0-9]{1,5}")) {
            throw new IOException("Enter the PC address with its port, e.g. 192.168.1.10:47821.");
        }
        String[] parts = address.split(":");
        InetAddress ip = InetAddress.getByAddress(parseIp(parts[0]));
        int port = Integer.parseInt(parts[1]);
        if ((!ip.isSiteLocalAddress() && !ip.isLinkLocalAddress()) || port < 1 || port > 65535) {
            throw new IOException("Use the local Wi-Fi address shown on your PC.");
        }
        if (!pin.matches("[0-9]{6}")) throw new IOException("Enter the six-digit PIN.");
        this.base = "http://" + ip.getHostAddress() + ":" + port + "/v1/";
        this.pin = pin;
    }

    private static byte[] parseIp(String host) throws IOException {
        byte[] bytes = new byte[4];
        String[] octets = host.split("\\.");
        for (int i = 0; i < 4; i++) {
            int value = Integer.parseInt(octets[i]);
            if (value > 255) throw new IOException("Check the PC address.");
            bytes[i] = (byte) value;
        }
        return bytes;
    }

    private HttpURLConnection connect(String path) throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL(base + path).openConnection(Proxy.NO_PROXY);
        http.setInstanceFollowRedirects(false);
        http.setUseCaches(false);
        http.setRequestProperty("Authorization", "Bearer " + pin);
        if (!identity.isEmpty()) http.setRequestProperty("X-Swipe-Receiver", identity);
        http.setConnectTimeout(6000);
        http.setReadTimeout(30000);
        return http;
    }

    private static void requireStatus(HttpURLConnection http, int expected) throws IOException {
        int status = http.getResponseCode();
        if (status == expected) return;
        String message = switch (status) {
            case 400 -> "The PC rejected this file. Check its name, format and size.";
            case 401 -> "Pair again with the current PC PIN.";
            case 403 -> "Use the same trusted Wi-Fi as your PC.";
            case 404 -> "Check the address and run the latest Swipe Backup desktop app.";
            case 409 -> "This is a different PC. Pair with the original receiver.";
            case 429 -> "Too many PIN attempts. Wait a minute and try again.";
            case 507 -> "Check the backup folder and free space on the PC.";
            default -> "Unexpected PC response (" + status + ").";
        };
        throw new Rejected(message, status);
    }

    static class Rejected extends IOException {
        final int status;
        Rejected(String message) { this(message, 0); }
        Rejected(String message, int status) { super(message); this.status = status; }
    }

    String pair(String expected) throws IOException {
        // Learn the ID from the authenticated response before binding subsequent requests.
        identity = "";
        HttpURLConnection http = connect("pair");
        try {
            http.setRequestProperty("X-Swipe-Phone-Free", Long.toString(phoneFree()));
            requireStatus(http, 204);
            String id = http.getHeaderField("X-Swipe-Receiver");
            if (id == null) id = "";
            if ((!id.isEmpty() && !id.matches("[0-9a-f]{32}")) || (!expected.isEmpty() && !expected.equals(id))) {
                throw new Rejected("Different receiver. Pair with the original PC to resume.", 409);
            }
            identity = id;
            free = http.getHeaderFieldLong("X-Swipe-Free", -1);
            if (!"sha256".equals(http.getHeaderField("X-Swipe-Checksum"))) {
                throw new Rejected("Update Swipe Backup on the PC to verify file contents, then pair again.");
            }
            return identity;
        } finally {
            http.disconnect();
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    boolean stillSaved(long size, String hash) throws IOException {
        HttpURLConnection http = connect("duplicates/" + size);
        try {
            http.setRequestMethod("POST");
            http.setRequestProperty("X-Swipe-SHA256", hash);
            return http.getResponseCode() == 204;
        } finally {
            http.disconnect();
        }
    }

    String send(Library.Item item, InputStream source, LongConsumer progress)
            throws IOException, JSONException {
        long size = item.bytes, modified = item.modified;
        HttpURLConnection http = connect("files/" + Uri.encode(item.name));
        // HttpURLConnection has a read timeout but no write timeout. Bound stalls
        // without imposing a maximum duration on large, healthy video uploads.
        AtomicLong lastWrite = new AtomicLong(SystemClock.elapsedRealtime());
        Timer watchdog = new Timer("upload-stall", true);
        watchdog.schedule(new TimerTask() {
            @Override public void run() {
                if (SystemClock.elapsedRealtime() - lastWrite.get() > 60000) http.disconnect();
            }
        }, 60000, 5000);
        try {
            http.setRequestMethod("POST");
            http.setRequestProperty("Content-Type", "application/octet-stream");
            http.setRequestProperty("X-Modified-Ms", Long.toString(modified));
            String path = item.album.substring(item.album.indexOf(':') + 1);
            String album = new java.io.File(path).getName();
            http.setRequestProperty("X-Swipe-Album", Uri.encode(album));
            http.setRequestProperty("X-Swipe-Offset", Integer.toString(java.util.TimeZone.getDefault().getOffset(modified) / 60000));
            http.setFixedLengthStreamingMode(size);
            http.setDoOutput(true);
            MessageDigest digest = sha256();
            long sent = 0;
            long last = 0;
            byte[] buffer = new byte[128 * 1024];
            try (OutputStream out = http.getOutputStream()) {
                int count;
                while ((count = source.read(buffer)) != -1) {
                    if (sent + count > size) throw new Rejected("The file changed. Refresh your library.");
                    out.write(buffer, 0, count);
                    digest.update(buffer, 0, count);
                    sent += count;
                    long now = SystemClock.elapsedRealtime();
                    lastWrite.set(now);
                    if (now - last > 120 || sent == size) {
                        progress.accept(sent);
                        last = now;
                    }
                }
            }
            if (sent != size) throw new Rejected("The file size changed. Refresh your library.");
            requireStatus(http, 201);
            try (InputStream input = http.getInputStream()) {
                ByteArrayOutputStream receipt = new ByteArrayOutputStream();
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (receipt.size() + count > 4096) throw new JSONException("Oversized receipt");
                    receipt.write(buffer, 0, count);
                }
                JSONObject result = new JSONObject(receipt.toString(StandardCharsets.UTF_8.name()));
                if (!Receipt.matches(result.get("saved"), result.get("bytes"), result.get("sha256"),
                        size, digest.digest())) {
                    throw new JSONException("Invalid receipt");
                }
                return Receipt.duplicateHash(result.opt("duplicate"), result.getString("sha256"));
            }
        } finally {
            watchdog.cancel();
            http.disconnect();
        }
    }
}
