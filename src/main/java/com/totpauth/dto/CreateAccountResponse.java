package com.totpauth.dto;

import com.totpauth.domain.AccountStatus;
import com.totpauth.domain.TotpAlgorithm;

import java.time.Instant;
import java.util.UUID;

/**
 * Returned exactly once at enrollment time. The plaintext Base32 secret is never persisted or
 * returned by any other endpoint.
 */
public record CreateAccountResponse(
        UUID id,
        String name,
        String issuer,
        String secretBase32,
        String otpauthUri,
        String qrCodeDataUri,
        TotpAlgorithm algorithm,
        int digits,
        int periodSeconds,
        AccountStatus status,
        Instant createdAt
) {
}
