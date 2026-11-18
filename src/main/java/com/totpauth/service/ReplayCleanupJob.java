package com.totpauth.service;

import com.totpauth.repository.UsedTimeStepRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;

/** Keeps the replay table bounded; accepted steps older than an hour can no longer match. */
@Component
public class ReplayCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(ReplayCleanupJob.class);

    private final UsedTimeStepRepository repository;
    private final Clock clock;

    public ReplayCleanupJob(UsedTimeStepRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    @Transactional
    public void deleteExpiredSteps() {
        int deleted = repository.deleteOlderThan(clock.instant().minus(Duration.ofHours(1)));
        if (deleted > 0) {
            log.info("Deleted {} expired replay-protection records", deleted);
        }
    }
}
