package com.totpauth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "totp.security")
public record SecurityProperties(
        String encryptionKey,
        String apiKey,
        RateLimit rateLimit
) {
    public record RateLimit(int maxAttempts, int windowSeconds) {
    }
}
