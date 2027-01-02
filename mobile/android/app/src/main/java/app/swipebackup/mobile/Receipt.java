package app.swipebackup.mobile;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Accept only JSON boolean true, an integral byte count and the complete lowercase SHA-256. */
final class Receipt {
    private static final String HEX = "0123456789abcdef";

    // Re-read the original for cleanup, including saved jobs from before v1.0.
    static String originalHash(InputStream input, long expected) throws IOException {
        if (input == null || expected <= 0) throw new IOException("Original unavailable");
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        byte[] buffer = new byte[128 * 1024];
        long remaining = expected;
        int count;
        while ((count = input.read(buffer)) != -1) {
            remaining -= count;
            if (remaining < 0) throw new IOException("Original grew");
            digest.update(buffer, 0, count);
        }
        if (remaining != 0) throw new IOException("Incomplete original");
        StringBuilder hash = new StringBuilder(64);
        for (byte b : digest.digest()) {
            hash.append(HEX.charAt((b & 255) >>> 4)).append(HEX.charAt(b & 15));
        }
        return hash.toString();
    }

    // Older receivers always publish a new copy and omit this flag.
    static String duplicateHash(Object duplicate, String verifiedHash) {
        if (duplicate == null || Boolean.FALSE.equals(duplicate)) return null;
        if (!Boolean.TRUE.equals(duplicate)) throw new IllegalArgumentException("Invalid duplicate flag");
        return verifiedHash;
    }

    static boolean matches(Object saved, Object bytes, Object checksum, long size, byte[] digest) {
        if (!Boolean.TRUE.equals(saved) || !(bytes instanceof Long || bytes instanceof Integer)
                || ((Number) bytes).longValue() != size || size <= 0
                || !(checksum instanceof String hash) || hash.length() != 64 || digest.length != 32) {
            return false;
        }
        for (int i = 0; i < digest.length; i++) {
            int value = digest[i] & 0xff;
            if (hash.charAt(2 * i) != HEX.charAt(value >>> 4)
                    || hash.charAt(2 * i + 1) != HEX.charAt(value & 15)) return false;
        }
        return true;
    }
}
