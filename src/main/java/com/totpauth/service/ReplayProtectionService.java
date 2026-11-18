package com.totpauth.service;

import com.totpauth.domain.UsedTimeStep;
import com.totpauth.exception.ReplayAttackException;
import com.totpauth.repository.UsedTimeStepRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Records accepted time steps. The DB unique constraint is the source of truth, so two concurrent
 * requests with the same OTP cannot both succeed.
 */
@Service
public class ReplayProtectionService {

    private final UsedTimeStepRepository repository;
    private final Clock clock;

    public ReplayProtectionService(UsedTimeStepRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordOrThrow(UUID accountId, long timeStep) {
        try {
            repository.saveAndFlush(new UsedTimeStep(accountId, timeStep, clock.instant()));
        } catch (DataIntegrityViolationException e) {
            throw new ReplayAttackException();
        }
    }
}
