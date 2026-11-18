package com.totpauth.repository;

import com.totpauth.domain.TotpAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TotpAccountRepository extends JpaRepository<TotpAccount, UUID> {
    List<TotpAccount> findAllByOrderByCreatedAtAsc();
}
