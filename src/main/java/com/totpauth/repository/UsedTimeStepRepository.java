package com.totpauth.repository;

import com.totpauth.domain.UsedTimeStep;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface UsedTimeStepRepository extends JpaRepository<UsedTimeStep, Long> {

    boolean existsByAccountIdAndTimeStep(UUID accountId, long timeStep);

    int deleteByAccountId(UUID accountId);

    @Modifying
    @Query("delete from UsedTimeStep u where u.usedAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
