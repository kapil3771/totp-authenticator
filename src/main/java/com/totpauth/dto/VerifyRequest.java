package com.totpauth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerifyRequest(
        @NotBlank(message = "code is required")
        @Pattern(regexp = "^\\d{6,8}$", message = "code must contain 6 to 8 digits")
        String code
) {
}
