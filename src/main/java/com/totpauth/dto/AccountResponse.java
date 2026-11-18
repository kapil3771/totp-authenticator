package com.totpauth.dto;

import com.totpauth.domain.AccountStatus;
import com.totpauth.domain.TotpAlgorithm;

import java.time.Instant;
import java.util.UUID;

public record AccountResponse(
        UUID id,
        String name,
        String issuer,
        TotpAlgorithm algorithm,
        int digits,
        int periodSeconds,
        AccountStatus status,
        Instant createdAt,
        Instant lastVerifiedAt
) {
}
