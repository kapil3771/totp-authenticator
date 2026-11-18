package com.totpauth.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "totp_accounts", indexes = {
        @Index(name = "idx_totp_accounts_created_at", columnList = "created_at")
})
public class TotpAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, length = 100)
    private String issuer;

    @Column(name = "encrypted_secret", nullable = false, length = 1024)
    private String encryptedSecret;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TotpAlgorithm algorithm = TotpAlgorithm.SHA1;

    @Column(nullable = false)
    private int digits = 6;

    @Column(name = "period_seconds", nullable = false)
    private int periodSeconds = 30;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AccountStatus status = AccountStatus.PENDING;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_verified_at")
    private Instant lastVerifiedAt;

    @Version
    private long version;

    protected TotpAccount() {
    }

    public TotpAccount(String name, String issuer, String encryptedSecret,
                       TotpAlgorithm algorithm, int digits, int periodSeconds, Instant createdAt) {
        this.name = name;
        this.issuer = issuer;
        this.encryptedSecret = encryptedSecret;
        this.algorithm = algorithm;
        this.digits = digits;
        this.periodSeconds = periodSeconds;
        this.createdAt = createdAt;
    }

    public void markVerified(Instant at) {
        this.lastVerifiedAt = at;
        this.status = AccountStatus.ACTIVE;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getIssuer() {
        return issuer;
    }

    public String getEncryptedSecret() {
        return encryptedSecret;
    }

    public TotpAlgorithm getAlgorithm() {
        return algorithm;
    }

    public int getDigits() {
        return digits;
    }

    public int getPeriodSeconds() {
        return periodSeconds;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getLastVerifiedAt() {
        return lastVerifiedAt;
    }

    public long getVersion() {
        return version;
    }
}
