package app.swipebackup.mobile;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

public class ReceiptTest {
    public static void main(String[] args) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest("abc".getBytes(StandardCharsets.UTF_8));
        String hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        if (!Receipt.matches(true, 3, hash, 3, digest)
                || !Receipt.matches(true, 5000000000L, hash, 5000000000L, digest)
                || Receipt.matches(false, 3, hash, 3, digest)
                || Receipt.matches("true", 3, hash, 3, digest)
                || Receipt.matches(true, 3.0, hash, 3, digest)
                || Receipt.matches(true, 4, hash, 3, digest)
                || Receipt.matches(true, 3, null, 3, digest)
                || Receipt.matches(true, 3, hash.substring(1), 3, digest)
                || Receipt.matches(true, 3, hash.replace('a', 'b'), 3, digest)) {
            throw new AssertionError("Unexpected receipt verification result");
        }
        if (Receipt.duplicateHash(null, hash) != null || Receipt.duplicateHash(false, hash) != null
                || !hash.equals(Receipt.duplicateHash(true, hash))) {
            throw new AssertionError("Duplicate receipt not recognized");
        }
        try {
            Receipt.duplicateHash("true", hash);
            throw new AssertionError("Accepted a non-boolean duplicate flag");
        } catch (IllegalArgumentException expected) {
            // A malformed flag must not bypass the duplicate recheck.
        }
        System.out.println("Receipt checks passed");
    }
}
