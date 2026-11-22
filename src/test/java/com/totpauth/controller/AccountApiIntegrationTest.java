package com.totpauth.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.totpauth.domain.AccountStatus;
import com.totpauth.domain.TotpAccount;
import com.totpauth.repository.TotpAccountRepository;
import com.totpauth.repository.UsedTimeStepRepository;
import com.totpauth.service.TotpGenerator;
import com.totpauth.support.MutableClock;
import com.totpauth.util.Base32;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccountApiIntegrationTest {

    private static final MutableClock CLOCK = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TotpAccountRepository accountRepository;
    @Autowired
    private UsedTimeStepRepository usedTimeStepRepository;
    @Autowired
    private TotpGenerator totpGenerator;

    @BeforeEach
    void reset() {
        usedTimeStepRepository.deleteAll();
        accountRepository.deleteAll();
        CLOCK.set(Instant.parse("2026-01-01T00:00:00Z"));
    }

    @Test
    void createsAccountWithSecretQrAndOtpAuthUri() throws Exception {
        JsonNode created = createAccount("alice", "GitHub");

        assertThat(created.get("id").asText()).isNotBlank();
        assertThat(created.get("secretBase32").asText()).hasSize(32);
        assertThat(Base32.decode(created.get("secretBase32").asText())).hasSize(20);
        assertThat(created.get("otpauthUri").asText())
                .startsWith("otpauth://totp/GitHub:alice?secret=")
                .contains("&issuer=GitHub")
                .contains("&algorithm=SHA1")
                .contains("&digits=6")
                .contains("&period=30");
        assertThat(created.get("qrCodeDataUri").asText()).startsWith("data:image/png;base64,");
        assertThat(created.get("status").asText()).isEqualTo("PENDING");
        assertThat(created.get("digits").asInt()).isEqualTo(6);
    }

    @Test
    void storesOnlyCiphertextAtRest() throws Exception {
        JsonNode created = createAccount("alice", "GitHub");
        String plaintextSecret = created.get("secretBase32").asText();
        TotpAccount stored = accountRepository.findById(UUID.fromString(created.get("id").asText())).orElseThrow();

        assertThat(stored.getEncryptedSecret()).isNotEqualTo(plaintextSecret);
        assertThat(stored.getEncryptedSecret()).doesNotContain(plaintextSecret);
        assertThat(Base64.getDecoder().decode(stored.getEncryptedSecret())).hasSizeGreaterThan(12);
    }

    @Test
    void listsAccountsWithoutSecretsAndReturnsLiveCode() throws Exception {
        JsonNode created = createAccount("alice", "GitHub");
        String id = created.get("id").asText();
        String secret = created.get("secretBase32").asText();

        String listBody = mockMvc.perform(get("/api/v1/accounts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("alice"))
                .andExpect(jsonPath("$[0].encryptedSecret").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(listBody).doesNotContain(secret);

        String expected = totpGenerator.generate(Base32.decode(secret), CLOCK.instant(),
                com.totpauth.domain.TotpAlgorithm.SHA1, 6, 30);
        mockMvc.perform(get("/api/v1/accounts/{id}/code", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(expected))
                .andExpect(jsonPath("$.secondsRemaining").value(30))
                .andExpect(jsonPath("$.periodEndsAt").value("2026-01-01T00:00:30Z"));
    }

    @Test
    void verifiesActivationAndRejectsReplay() throws Exception {
        JsonNode created = createAccount("alice", "GitHub");
        String id = created.get("id").asText();
        String code = currentCode(created.get("secretBase32").asText());

        mockMvc.perform(post("/api/v1/accounts/{id}/verify", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.drift").value(0))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(post("/api/v1/accounts/{id}/verify", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OTP_REPLAY"));

        mockMvc.perform(get("/api/v1/accounts/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.lastVerifiedAt").exists());
    }

    @Test
    void acceptsClockDriftWithinOneStep() throws Exception {
        JsonNode created = createAccount("bob", "Bank");
        String id = created.get("id").asText();
        String nextWindowCode = totpGenerator.generate(Base32.decode(created.get("secretBase32").asText()),
                CLOCK.instant().plusSeconds(30), com.totpauth.domain.TotpAlgorithm.SHA1, 6, 30);

        mockMvc.perform(post("/api/v1/accounts/{id}/verify", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + nextWindowCode + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.drift").value(1));
    }

    @Test
    void rejectsExpiredAndInvalidCodesWithoutActivating() throws Exception {
        JsonNode created = createAccount("carol", "Mail");
        String id = created.get("id").asText();
        String expired = totpGenerator.generate(Base32.decode(created.get("secretBase32").asText()),
                CLOCK.instant().minusSeconds(90), com.totpauth.domain.TotpAlgorithm.SHA1, 6, 30);

        mockMvc.perform(post("/api/v1/accounts/{id}/verify", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + expired + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.status").value("PENDING"));

        mockMvc.perform(post("/api/v1/accounts/{id}/verify", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"000000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false));
    }

    @Test
    void validatesCreateAndVerifyRequests() throws Exception {
        mockMvc.perform(post("/api/v1/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors.name").exists());

        JsonNode created = createAccount("dave", "App");
        mockMvc.perform(post("/api/v1/accounts/{id}/verify", created.get("id").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"abc\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.code").exists());

        mockMvc.perform(post("/api/v1/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"x\",\"digits\":9}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.digits").exists());
    }

    @Test
    void returnsNotFoundForUnknownAndInvalidIds() throws Exception {
        mockMvc.perform(get("/api/v1/accounts/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));

        mockMvc.perform(get("/api/v1/accounts/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void rateLimitsVerificationAttempts() throws Exception {
        JsonNode created = createAccount("eve", "Rate");
        String id = created.get("id").asText();
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/accounts/{id}/verify", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"000000\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.valid").value(false));
        }
        mockMvc.perform(post("/api/v1/accounts/{id}/verify", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"000000\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void deletesAccount() throws Exception {
        JsonNode created = createAccount("frank", "Old");
        String id = created.get("id").asText();

        mockMvc.perform(delete("/api/v1/accounts/{id}", id))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/accounts/{id}", id))
                .andExpect(status().isNotFound());
    }

    @Test
    void servesWebUiAndReturns404ForUnknownResources() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("TOTP Authenticator")));
        mockMvc.perform(get("/app.js"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/styles.css"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/missing-page"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    private JsonNode createAccount(String name, String issuer) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"issuer\":\"" + issuer + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String currentCode(String secret) {
        return totpGenerator.generate(Base32.decode(secret), CLOCK.instant(),
                com.totpauth.domain.TotpAlgorithm.SHA1, 6, 30);
    }
}
