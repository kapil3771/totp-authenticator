package com.totpauth.exception;

import java.util.UUID;

public class AccountNotFoundException extends RuntimeException {
    public AccountNotFoundException(UUID id) {
        super("TOTP account not found: " + id);
    }
}
