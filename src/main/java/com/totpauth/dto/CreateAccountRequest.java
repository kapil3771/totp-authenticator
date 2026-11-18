package com.totpauth.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateAccountRequest(
        @NotBlank(message = "name is required")
        @Size(max = 100, message = "name must be at most 100 characters")
        String name,

        @Size(max = 100, message = "issuer must be at most 100 characters")
        String issuer,

        @Pattern(regexp = "(?i)^(sha-?1|sha-?256|sha-?512)$",
                message = "algorithm must be one of SHA1, SHA256, SHA512")
        String algorithm,

        @Min(value = 6, message = "digits must be between 6 and 8")
        @Max(value = 8, message = "digits must be between 6 and 8")
        Integer digits,

        @Min(value = 15, message = "periodSeconds must be between 15 and 120")
        @Max(value = 120, message = "periodSeconds must be between 15 and 120")
        Integer periodSeconds
) {
}
