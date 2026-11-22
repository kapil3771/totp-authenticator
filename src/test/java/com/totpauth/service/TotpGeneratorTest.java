package com.totpauth.service;

import com.totpauth.domain.TotpAlgorithm;
import com.totpauth.util.Base32;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class TotpGeneratorTest {

    private final TotpGenerator generator = new TotpGenerator();
    private final byte[] rfcSecret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    @ParameterizedTest
    @CsvSource({
            "0, 755224", "1, 287082", "2, 359152", "3, 969429", "4, 338314",
            "5, 254676", "6, 287922", "7, 162583", "8, 399871", "9, 520489"
    })
    void matchesRfc4226HotpVectors(long counter, String expected) {
        assertThat(generator.hotp(rfcSecret, counter, TotpAlgorithm.SHA1, 6)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "59, 94287082",
            "1111111109, 07081804",
            "1111111111, 14050471",
            "1234567890, 89005924",
            "2000000000, 69279037",
            "20000000000, 65353130"
    })
    void matchesRfc6238Sha1Vectors(long epochSecond, String expected) {
        assertThat(generator.generate(rfcSecret, Instant.ofEpochSecond(epochSecond),
                TotpAlgorithm.SHA1, 8, 30)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "59, 46119246",
            "1111111109, 68084774",
            "1111111111, 67062674",
            "1234567890, 91819424",
            "2000000000, 90698825",
            "20000000000, 77737706"
    })
    void matchesRfc6238Sha256Vectors(long epochSecond, String expected) {
        byte[] secret = "12345678901234567890123456789012".getBytes(StandardCharsets.US_ASCII);
        assertThat(generator.generate(secret, Instant.ofEpochSecond(epochSecond),
                TotpAlgorithm.SHA256, 8, 30)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "59, 90693936",
            "1111111109, 25091201",
            "1111111111, 99943326",
            "1234567890, 93441116",
            "2000000000, 38618901",
            "20000000000, 47863826"
    })
    void matchesRfc6238Sha512Vectors(long epochSecond, String expected) {
        byte[] secret = ("1234567890123456789012345678901234567890"
                + "123456789012345678901234").getBytes(StandardCharsets.US_ASCII);
        assertThat(generator.generate(secret, Instant.ofEpochSecond(epochSecond),
                TotpAlgorithm.SHA512, 8, 30)).isEqualTo(expected);
    }

    @Test
    void generatesSixDigitsWithLeadingZeros() {
        Instant at59 = Instant.ofEpochSecond(59);
        String eight = generator.generate(rfcSecret, at59, TotpAlgorithm.SHA1, 8, 30);
        String six = generator.generate(rfcSecret, at59, TotpAlgorithm.SHA1, 6, 30);
        assertThat(six).isEqualTo(eight.substring(2)).hasSize(6);
        assertThat(six).isEqualTo("287082");
    }

    @Test
    void verifiesCurrentPreviousAndNextStepWithinWindow() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        String previous = generator.generate(rfcSecret, now.minusSeconds(30), TotpAlgorithm.SHA1, 6, 30);
        String current = generator.generate(rfcSecret, now, TotpAlgorithm.SHA1, 6, 30);
        String next = generator.generate(rfcSecret, now.plusSeconds(30), TotpAlgorithm.SHA1, 6, 30);

        assertThat(generator.verify(rfcSecret, previous, now, TotpAlgorithm.SHA1, 6, 30, 1))
                .hasValueSatisfying(m -> assertThat(m.drift()).isEqualTo(-1));
        assertThat(generator.verify(rfcSecret, current, now, TotpAlgorithm.SHA1, 6, 30, 1))
                .hasValueSatisfying(m -> assertThat(m.drift()).isZero());
        assertThat(generator.verify(rfcSecret, next, now, TotpAlgorithm.SHA1, 6, 30, 1))
                .hasValueSatisfying(m -> assertThat(m.drift()).isEqualTo(1));
    }

    @Test
    void rejectsCodesOutsideWindowAndMalformedInput() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        String tooOld = generator.generate(rfcSecret, now.minusSeconds(90), TotpAlgorithm.SHA1, 6, 30);

        Optional<TotpGenerator.Match> outside =
                generator.verify(rfcSecret, tooOld, now, TotpAlgorithm.SHA1, 6, 30, 1);
        assertThat(outside).isEmpty();
        assertThat(generator.verify(rfcSecret, "12345", now, TotpAlgorithm.SHA1, 6, 30, 1)).isEmpty();
        assertThat(generator.verify(rfcSecret, "abcdef", now, TotpAlgorithm.SHA1, 6, 30, 1)).isEmpty();
        assertThat(generator.verify(rfcSecret, null, now, TotpAlgorithm.SHA1, 6, 30, 1)).isEmpty();
    }

    @Test
    void acceptsGroupedOtpAndTracksSecondsRemaining() {
        Instant now = Instant.ofEpochSecond(1_700_000_020L);
        String current = generator.generate(rfcSecret, now, TotpAlgorithm.SHA1, 6, 30);
        assertThat(generator.verify(rfcSecret, current.substring(0, 3) + " " + current.substring(3),
                now, TotpAlgorithm.SHA1, 6, 30, 1)).isPresent();
        assertThat(generator.secondsRemaining(now, 30)).isEqualTo(20);
        assertThat(generator.secondsRemaining(Instant.ofEpochSecond(1_700_000_010L), 30)).isEqualTo(30);
    }

    @Test
    void base32EncodedRfcSeedProducesSameCode() {
        assertThat(Base32.encode(rfcSecret)).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        String code = generator.generate(Base32.decode(Base32.encode(rfcSecret)),
                Instant.ofEpochSecond(59), TotpAlgorithm.SHA1, 8, 30);
        assertThat(code).isEqualTo("94287082");
    }
}
