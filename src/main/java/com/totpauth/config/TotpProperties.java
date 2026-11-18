package com.totpauth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "totp")
public record TotpProperties(
        String issuer,
        Verification verification,
        Qr qr
) {
    public record Verification(int windowSteps) {
    }

    public record Qr(int sizePixels) {
    }
}
