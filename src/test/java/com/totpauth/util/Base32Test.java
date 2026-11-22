package com.totpauth.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Base32Test {

    @Test
    void roundTripsRfc4648Vectors() {
        assertThat(Base32.encode("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI======");
        assertThat(new String(Base32.decode("MZXW6YTBOI======"), StandardCharsets.US_ASCII)).isEqualTo("foobar");
    }

    @Test
    void acceptsSpacesHyphensLowercaseAndPadding() {
        assertThat(Base32.decode("mzxw 6ytb-oi======")).isEqualTo(Base32.decode("MZXW6YTBOI"));
    }

    @Test
    void rejectsInvalidCharactersAndBadLength() {
        assertThatThrownBy(() -> Base32.decode("MZXW6YTBO1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid Base32 character");
        assertThatThrownBy(() -> Base32.decode("A"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("length");
    }
}
