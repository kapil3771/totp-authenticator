package com.totpauth.dto;

import com.totpauth.domain.AccountStatus;

public record VerifyResponse(
        boolean valid,
        Integer drift,
        Long matchedTimeStep,
        AccountStatus status,
        String message
) {
}
