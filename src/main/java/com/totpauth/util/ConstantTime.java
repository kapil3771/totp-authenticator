package com.totpauth.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class ConstantTime {

    private ConstantTime() {
    }

    public static boolean equals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.US_ASCII), b.getBytes(StandardCharsets.US_ASCII));
    }
}
