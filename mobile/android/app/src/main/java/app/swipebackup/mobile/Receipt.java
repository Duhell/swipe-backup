package app.swipebackup.mobile;

/** Accept only JSON boolean true, an integral byte count and the complete lowercase SHA-256. */
final class Receipt {
    private static final String HEX = "0123456789abcdef";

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
