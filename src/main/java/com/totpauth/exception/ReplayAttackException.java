package com.totpauth.exception;

public class ReplayAttackException extends RuntimeException {
    public ReplayAttackException() {
        super("This OTP has already been used. Replay attempts are rejected.");
    }
}
