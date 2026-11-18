package com.totpauth.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

/**
 * One row per (account, TOTP time step) that has already been accepted.
 * The unique constraint makes replay detection atomic even under concurrency.
 */
@Entity
@Table(name = "used_time_steps", uniqueConstraints = {
        @UniqueConstraint(name = "uk_used_time_step_account_step", columnNames = {"account_id", "time_step"})
})
public class UsedTimeStep {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(name = "time_step", nullable = false)
    private long timeStep;

    @Column(name = "used_at", nullable = false)
    private Instant usedAt;

    protected UsedTimeStep() {
    }

    public UsedTimeStep(UUID accountId, long timeStep, Instant usedAt) {
        this.accountId = accountId;
        this.timeStep = timeStep;
        this.usedAt = usedAt;
    }

    public Long getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public long getTimeStep() {
        return timeStep;
    }

    public Instant getUsedAt() {
        return usedAt;
    }
}
