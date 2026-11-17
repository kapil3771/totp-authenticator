package com.totpauth.domain;

import javax.crypto.Mac;
import java.security.GeneralSecurityException;
import java.util.Locale;

/** Supported RFC 6238 HMAC algorithms. */
public enum TotpAlgorithm {
    SHA1("HmacSHA1"),
    SHA256("HmacSHA256"),
    SHA512("HmacSHA512");

    private final String macName;

    TotpAlgorithm(String macName) {
        this.macName = macName;
    }

    public Mac newMac() {
        try {
            return Mac.getInstance(macName);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("JVM does not support " + macName, e);
        }
    }

    public static TotpAlgorithm from(String value) {
        if (value == null || value.isBlank()) {
            return SHA1;
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "SHA1", "SHA-1" -> SHA1;
            case "SHA256", "SHA-256" -> SHA256;
            case "SHA512", "SHA-512" -> SHA512;
            default -> throw new IllegalArgumentException("Unsupported algorithm: " + value);
        };
    }
}
