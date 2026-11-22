package com.totpauth.security;

import com.totpauth.config.SecurityProperties;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecretCipherTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

    private SecretCipher cipher(String key) {
        SecurityProperties properties = new SecurityProperties(key, "", new SecurityProperties.RateLimit(10, 60));
        return new SecretCipher(properties, new SecureRandom());
    }

    @Test
    void encryptsWithRandomIvAndDecrypts() {
        SecretCipher cipher = cipher(KEY);
        byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        String one = cipher.encrypt(secret);
        String two = cipher.encrypt(secret);

        assertThat(one).isNotEqualTo(two);
        assertThat(cipher.decrypt(one)).isEqualTo(secret);
        assertThat(cipher.decrypt(two)).isEqualTo(secret);
    }

    @Test
    void wrongKeyFailsAuthentication() {
        SecretCipher encryptor = cipher(KEY);
        String value = encryptor.encrypt("secret".getBytes(StandardCharsets.US_ASCII));
        String otherKey = Base64.getEncoder().encodeToString("abcdefghijklmnopqrstuvwxyz123456".getBytes(StandardCharsets.US_ASCII));
        SecretCipher other = cipher(otherKey);
        assertThatThrownBy(() -> other.decrypt(value)).hasMessageContaining("authentication failed");
    }

    @Test
    void rejectsInvalidKeyLength() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> cipher(shortKey)).hasMessageContaining("32 bytes");
    }
}
