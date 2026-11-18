package com.totpauth.dto;

import java.time.Instant;
import java.util.UUID;

public record CurrentCodeResponse(
        UUID accountId,
        String code,
        int digits,
        int periodSeconds,
        int secondsRemaining,
        Instant periodEndsAt
) {
}
