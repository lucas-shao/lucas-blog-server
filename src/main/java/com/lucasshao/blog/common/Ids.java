package com.lucasshao.blog.common;

import java.security.SecureRandom;
import java.time.Instant;

public final class Ids {

    private static final char[] CROCKFORD = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private Ids() {
    }

    public static String ulid() {
        long time = Instant.now().toEpochMilli();
        char[] chars = new char[26];
        for (int i = 9; i >= 0; i--) {
            chars[i] = CROCKFORD[(int) (time & 31)];
            time >>>= 5;
        }
        byte[] entropy = new byte[10];
        RANDOM.nextBytes(entropy);
        int bitBuffer = 0;
        int bitCount = 0;
        int index = 10;
        for (byte value : entropy) {
            bitBuffer = (bitBuffer << 8) | (value & 0xff);
            bitCount += 8;
            while (bitCount >= 5 && index < 26) {
                bitCount -= 5;
                chars[index++] = CROCKFORD[(bitBuffer >>> bitCount) & 31];
            }
        }
        return new String(chars);
    }
}
