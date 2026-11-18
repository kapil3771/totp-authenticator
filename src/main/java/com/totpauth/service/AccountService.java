package com.totpauth.service;

import com.totpauth.config.TotpProperties;
import com.totpauth.domain.AccountStatus;
import com.totpauth.domain.TotpAccount;
import com.totpauth.domain.TotpAlgorithm;
import com.totpauth.dto.AccountResponse;
import com.totpauth.dto.CreateAccountRequest;
import com.totpauth.dto.CreateAccountResponse;
import com.totpauth.dto.CurrentCodeResponse;
import com.totpauth.dto.VerifyResponse;
import com.totpauth.exception.AccountNotFoundException;
import com.totpauth.exception.InvalidRequestException;
import com.totpauth.repository.TotpAccountRepository;
import com.totpauth.repository.UsedTimeStepRepository;
import com.totpauth.security.SecretCipher;
import com.totpauth.util.Base32;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);
    private static final int SECRET_BYTES = 20; // 160 bits, RFC 4226 section 4 recommendation

    private final TotpAccountRepository accountRepository;
    private final UsedTimeStepRepository usedTimeStepRepository;
    private final SecretCipher secretCipher;
    private final TotpGenerator totpGenerator;
    private final OtpAuthUriFactory uriFactory;
    private final QrCodeService qrCodeService;
    private final ReplayProtectionService replayProtection;
    private final RateLimitService rateLimitService;
    private final TotpProperties properties;
    private final SecureRandom secureRandom;
    private final Clock clock;

    public AccountService(TotpAccountRepository accountRepository,
                          UsedTimeStepRepository usedTimeStepRepository, SecretCipher secretCipher,
                          TotpGenerator totpGenerator, OtpAuthUriFactory uriFactory,
                          QrCodeService qrCodeService, ReplayProtectionService replayProtection,
                          RateLimitService rateLimitService, TotpProperties properties,
                          SecureRandom secureRandom, Clock clock) {
        this.accountRepository = accountRepository;
        this.usedTimeStepRepository = usedTimeStepRepository;
        this.secretCipher = secretCipher;
        this.totpGenerator = totpGenerator;
        this.uriFactory = uriFactory;
        this.qrCodeService = qrCodeService;
        this.replayProtection = replayProtection;
        this.rateLimitService = rateLimitService;
        this.properties = properties;
        this.secureRandom = secureRandom;
        this.clock = clock;
    }

    @Transactional
    public CreateAccountResponse create(CreateAccountRequest request) {
        String name = request.name().trim();
        String issuer = StringUtils.hasText(request.issuer())
                ? request.issuer().trim()
                : properties.issuer();
        TotpAlgorithm algorithm = parseAlgorithm(request.algorithm());
        int digits = request.digits() == null ? TotpGenerator.DEFAULT_DIGITS : request.digits();
        int period = request.periodSeconds() == null
                ? TotpGenerator.DEFAULT_PERIOD_SECONDS : request.periodSeconds();

        byte[] secret = new byte[SECRET_BYTES];
        secureRandom.nextBytes(secret);
        String base32Secret = Base32.encode(secret);
        Instant now = clock.instant();

        TotpAccount account = new TotpAccount(name, issuer, secretCipher.encrypt(secret),
                algorithm, digits, period, now);
        account = accountRepository.save(account);

        String otpauthUri = uriFactory.create(account, base32Secret);
        log.info("Created TOTP enrollment account id={} issuer={} name={} algorithm={}",
                account.getId(), issuer, name, algorithm);
        return new CreateAccountResponse(account.getId(), name, issuer, base32Secret, otpauthUri,
                qrCodeService.pngDataUri(otpauthUri), algorithm, digits, period,
                account.getStatus(), account.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> findAll() {
        return accountRepository.findAllByOrderByCreatedAtAsc().stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse find(UUID id) {
        return toResponse(requireAccount(id));
    }

    @Transactional(readOnly = true)
    public CurrentCodeResponse currentCode(UUID id) {
        TotpAccount account = requireAccount(id);
        Instant now = clock.instant();
        byte[] secret = secretCipher.decrypt(account.getEncryptedSecret());
        String code = totpGenerator.generate(secret, now, account.getAlgorithm(),
                account.getDigits(), account.getPeriodSeconds());
        int remaining = totpGenerator.secondsRemaining(now, account.getPeriodSeconds());
        long nextStep = totpGenerator.timeStep(now, account.getPeriodSeconds()) + 1;
        return new CurrentCodeResponse(account.getId(), code, account.getDigits(),
                account.getPeriodSeconds(), remaining,
                Instant.ofEpochSecond(nextStep * account.getPeriodSeconds()));
    }

    @Transactional
    public VerifyResponse verify(UUID id, String code, String clientKey) {
        TotpAccount account = requireAccount(id);
        rateLimitService.check(id + "|" + clientKey);
        byte[] secret = secretCipher.decrypt(account.getEncryptedSecret());
        Instant now = clock.instant();

        Optional<TotpGenerator.Match> match = totpGenerator.verify(secret, code, now,
                account.getAlgorithm(), account.getDigits(), account.getPeriodSeconds(),
                properties.verification().windowSteps());

        if (match.isEmpty()) {
            log.warn("Rejected invalid OTP accountId={} client={}", id, clientKey);
            return new VerifyResponse(false, null, null, account.getStatus(),
                    "Invalid or expired OTP");
        }

        TotpGenerator.Match matched = match.get();
        replayProtection.recordOrThrow(account.getId(), matched.timeStep());
        account.markVerified(now);
        accountRepository.save(account);
        log.info("Accepted OTP accountId={} timeStep={} drift={}", id, matched.timeStep(), matched.drift());
        return new VerifyResponse(true, matched.drift(), matched.timeStep(), AccountStatus.ACTIVE,
                "OTP verified successfully");
    }

    @Transactional
    public void delete(UUID id) {
        TotpAccount account = requireAccount(id);
        usedTimeStepRepository.deleteByAccountId(id);
        accountRepository.delete(account);
        log.info("Deleted TOTP account id={}", id);
    }

    private TotpAccount requireAccount(UUID id) {
        return accountRepository.findById(id).orElseThrow(() -> new AccountNotFoundException(id));
    }

    private AccountResponse toResponse(TotpAccount account) {
        return new AccountResponse(account.getId(), account.getName(), account.getIssuer(),
                account.getAlgorithm(), account.getDigits(), account.getPeriodSeconds(),
                account.getStatus(), account.getCreatedAt(), account.getLastVerifiedAt());
    }

    private static TotpAlgorithm parseAlgorithm(String value) {
        try {
            return TotpAlgorithm.from(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException(e.getMessage());
        }
    }
}
