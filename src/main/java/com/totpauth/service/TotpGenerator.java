package com.totpauth.service;

import com.totpauth.domain.TotpAlgorithm;
import com.totpauth.util.ConstantTime;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Optional;

/**
 * Pure RFC 4226 HOTP / RFC 6238 TOTP implementation.
 * No database, clock or HTTP concerns live here, which keeps it easy to test against RFC vectors.
 */
@Component
public class TotpGenerator {

    public static final int DEFAULT_PERIOD_SECONDS = 30;
    public static final int DEFAULT_DIGITS = 6;

    public long timeStep(Instant instant, int periodSeconds) {
        if (periodSeconds <= 0) {
            throw new IllegalArgumentException("periodSeconds must be positive");
        }
        return Math.floorDiv(instant.getEpochSecond(), periodSeconds);
    }

    public int secondsRemaining(Instant instant, int periodSeconds) {
        long remainder = Math.floorMod(instant.getEpochSecond(), periodSeconds);
        return (int) (periodSeconds - remainder);
    }

    /** RFC 4226 HOTP over an arbitrary counter. */
    public String hotp(byte[] secret, long counter, TotpAlgorithm algorithm, int digits) {
        validate(secret, digits);
        byte[] counterBytes = new byte[8];
        for (int i = 7; i >= 0; i--) {
            counterBytes[i] = (byte) (counter & 0xff);
            counter >>>= 8;
        }

        byte[] hash;
        try {
            Mac mac = algorithm.newMac();
            mac.init(new SecretKeySpec(secret, "RAW"));
            hash = mac.doFinal(counterBytes);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to compute HMAC", e);
        }

        int offset = hash[hash.length - 1] & 0x0f;
        int binary = ((hash[offset] & 0x7f) << 24)
                | ((hash[offset + 1] & 0xff) << 16)
                | ((hash[offset + 2] & 0xff) << 8)
                | (hash[offset + 3] & 0xff);

        long modulus = pow10(digits);
        long otp = binary % modulus;
        return String.format("%0" + digits + "d", otp);
    }

    /** RFC 6238 TOTP: HOTP with the counter derived from the Unix time. */
    public String generate(byte[] secret, Instant instant, TotpAlgorithm algorithm,
                           int digits, int periodSeconds) {
        return hotp(secret, timeStep(instant, periodSeconds), algorithm, digits);
    }

    /**
     * Checks the current step and the configured number of steps before/after it.
     * Codes are compared in constant time. The returned step is the one that matched.
     */
    public Optional<Match> verify(byte[] secret, String code, Instant instant, TotpAlgorithm algorithm,
                                  int digits, int periodSeconds, int windowSteps) {
        if (code == null) {
            return Optional.empty();
        }
        String normalized = code.replaceAll("[\\s-]", "");
        if (normalized.length() != digits || !normalized.chars().allMatch(Character::isDigit)) {
            return Optional.empty();
        }
        if (windowSteps < 0) {
            throw new IllegalArgumentException("windowSteps must not be negative");
        }

        long current = timeStep(instant, periodSeconds);
        for (int drift = -windowSteps; drift <= windowSteps; drift++) {
            long candidateStep = current + drift;
            if (candidateStep < 0) {
                continue;
            }
            String expected = hotp(secret, candidateStep, algorithm, digits);
            if (ConstantTime.equals(expected, normalized)) {
                return Optional.of(new Match(candidateStep, drift));
            }
        }
        return Optional.empty();
    }

    private static void validate(byte[] secret, int digits) {
        if (secret == null || secret.length == 0) {
            throw new IllegalArgumentException("secret must not be empty");
        }
        if (digits < 6 || digits > 8) {
            throw new IllegalArgumentException("digits must be between 6 and 8");
        }
    }

    private static long pow10(int digits) {
        long value = 1;
        for (int i = 0; i < digits; i++) {
            value *= 10;
        }
        return value;
    }

    public record Match(long timeStep, int drift) {
    }
}
