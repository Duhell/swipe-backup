package app.swipebackup.mobile;

import android.net.Uri;
import android.util.Base64;
import java.util.Map;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;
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
    private final byte[] certificate;
    private final SSLSocketFactory sockets;
    private String token;
    String device;
    final String address;
    private String identity = "";
    long free = -1;

    static long phoneFree() {
        return android.os.Environment.getExternalStorageDirectory().getUsableSpace();
    }

    static String host(String address) throws IOException {
        if (!address.matches("([0-9]{1,3}\\.){3}[0-9]{1,3}:[0-9]{1,5}")) {
            throw new IOException("Enter the PC address with its port, e.g. 192.168.1.10:47821.");
        }
        String[] parts = address.split(":");
        InetAddress ip = InetAddress.getByAddress(parseIp(parts[0]));
        int port = Integer.parseInt(parts[1]);
        if ((!ip.isSiteLocalAddress() && !ip.isLinkLocalAddress()) || port < 1 || port > 65534) {
            throw new IOException("Use the local Wi-Fi address shown on your PC.");
        }
        return ip.getHostAddress() + ":" + port;
    }

    // No credential is sent at discovery. The user must compare the fingerprint
    // on the PC before the phone uses this exact certificate for enrollment.
    static Receiver discover(String address) throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL("http://" + host(address) + "/certificate")
                .openConnection(Proxy.NO_PROXY);
        http.setInstanceFollowRedirects(false);
        http.setUseCaches(false);
        http.setConnectTimeout(6000);
        http.setReadTimeout(6000);
        try {
            requireStatus(http, 200);
            try (InputStream input = http.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[2048];
                int n;
                while ((n = input.read(buffer)) != -1) {
                    if (out.size() + n > 8192) throw new Rejected("Unexpected PC certificate.");
                    out.write(buffer, 0, n);
                }
                return new Receiver(address, out.toByteArray());
            }
        } finally {
            http.disconnect();
        }
    }

    private Receiver(String address, byte[] certificate) throws IOException {
        this.address = address;
        this.certificate = certificate;
        String[] parts = host(address).split(":");
        base = "https://" + parts[0] + ":" + (Integer.parseInt(parts[1]) + 1) + "/v1/";
        try {
            X509Certificate leaf = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new java.io.ByteArrayInputStream(certificate));
            leaf.checkValidity();
            if (!MessageDigest.isEqual(leaf.getEncoded(), certificate)) throw new GeneralSecurityException();
            KeyStore pins = KeyStore.getInstance(KeyStore.getDefaultType());
            pins.load(null);
            pins.setCertificateEntry("pc", leaf);
            TrustManagerFactory tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tm.init(pins);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, tm.getTrustManagers(), null);
            sockets = context.getSocketFactory();
        } catch (GeneralSecurityException e) {
            throw new Rejected("Invalid PC certificate. Check the PC and pair again.", 409);
        }
    }

    String fingerprint() {
        byte[] digest = sha256().digest(certificate);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if (i > 0 && i % 2 == 0) text.append(' ');
            text.append(String.format(java.util.Locale.ROOT, "%02X", digest[i] & 255));
        }
        return text.toString();
    }

    static Receiver trusted(Map<String, ?> pc) throws IOException {
        if (!(pc.get("certificate") instanceof String encoded) || !(pc.get("credential") instanceof String sealed)
                || !(pc.get("address") instanceof String address)) {
            throw new Rejected("Pair with the updated PC first.", 401);
        }
        byte[] cert = Base64.decode(encoded, Base64.NO_WRAP);
        Receiver receiver = new Receiver(address, cert);
        receiver.token = Credentials.open(sealed, cert);
        return receiver;
    }

    // An address change alone does not require issuing a new device credential.
    // Compare the full certificate and confirm trust over TLS before changing the address.
    boolean reconnect(android.content.SharedPreferences prefs) throws IOException {
        if (!Base64.encodeToString(certificate, Base64.NO_WRAP).equals(prefs.getString("certificate", ""))) return false;
        try {
            token = Credentials.open(prefs.getString("credential", ""), certificate);
            pair(prefs.getString("receiver", ""));
            return true;
        } catch (Rejected e) {
            token = null;
            if (e.status == 401) return false;
            throw e;
        }
    }

    void enroll(String pin) throws IOException {
        if (!pin.matches("[0-9]{6}")) throw new Rejected("Enter the six-digit PIN.");
        HttpURLConnection http = connect("enroll");
        try {
            http.setRequestMethod("POST");
            http.setRequestProperty("X-Swipe-PIN", pin);
            String label = android.os.Build.MODEL.replaceAll("[^a-zA-Z0-9 _-]", "");
            http.setRequestProperty("X-Swipe-Phone", label);
            requireStatus(http, 204);
            token = http.getHeaderField("X-Swipe-Token");
            device = http.getHeaderField("X-Swipe-Device");
            if (token == null || !token.matches("[0-9a-f]{64}") || device == null || !device.matches("[0-9a-f]{12}"))
                throw new Rejected("Invalid enrollment response.");
        } finally {
            http.disconnect();
        }
    }

    void remember(android.content.SharedPreferences prefs, String id) throws IOException {
        String sealed = Credentials.seal(token, certificate);
        if (!prefs.edit().remove("pin").putString("address", address).putString("receiver", id)
                .putString("device", device).putString("credential", sealed)
                .putString("certificate", Base64.encodeToString(certificate, Base64.NO_WRAP)).commit()) {
            throw new Rejected("Could not save pairing on this phone.");
        }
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
        HttpsURLConnection http = (HttpsURLConnection) new URL(base + path).openConnection(Proxy.NO_PROXY);
        http.setSSLSocketFactory(sockets);
        // The IP may change. Authenticate the precise enrolled leaf, never an arbitrary hostname.
        http.setHostnameVerifier((host, session) -> {
            try {
                return MessageDigest.isEqual(certificate, session.getPeerCertificates()[0].getEncoded());
            } catch (GeneralSecurityException | javax.net.ssl.SSLPeerUnverifiedException e) {
                return false;
            }
        });
        http.setInstanceFollowRedirects(false);
        http.setUseCaches(false);
        if (token != null) http.setRequestProperty("Authorization", "Bearer " + token);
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
            if (id == null || id.isEmpty()) throw new Rejected("Update the PC receiver first.");
            if ((!id.isEmpty() && !id.matches("[0-9a-f]{32}")) || (!expected.isEmpty() && !expected.equals(id))) {
                throw new Rejected("Different receiver. Pair with the original PC to resume.", 409);
            }
            identity = id;
            free = http.getHeaderFieldLong("X-Swipe-Free", -1);
            if (!"sha256".equals(http.getHeaderField("X-Swipe-Checksum"))) {
                throw new Rejected("Update Swipe Backup on the PC to verify file contents, then pair again.");
            }
            return identity;
        } catch (javax.net.ssl.SSLException e) {
            throw new Rejected("Cannot verify this PC. Check the fingerprint before pairing again.", 409);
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
            // Re-reading large videos on a slow disk can take longer than an upload receipt.
            http.setReadTimeout(120000);
            if (http.getResponseCode() == 404) return false;
            requireStatus(http, 204);
            return true;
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
