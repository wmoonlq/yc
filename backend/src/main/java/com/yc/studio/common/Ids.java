package com.yc.studio.common;

import java.security.SecureRandom;

/** 轻量 ID 生成：26 位 Crockford Base32（时间前缀 + 随机后缀），可按时间排序。 */
public final class Ids {

    private static final char[] B32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private Ids() {
    }

    public static String ulid() {
        long ts = System.currentTimeMillis();
        char[] out = new char[26];
        for (int i = 9; i >= 0; i--) {
            out[i] = B32[(int) (ts & 31)];
            ts >>>= 5;
        }
        for (int i = 10; i < 26; i++) {
            out[i] = B32[RANDOM.nextInt(32)];
        }
        return new String(out);
    }

    public static String shortId(int len) {
        char[] out = new char[len];
        for (int i = 0; i < len; i++) {
            out[i] = B32[RANDOM.nextInt(32)];
        }
        return new String(out);
    }
}
