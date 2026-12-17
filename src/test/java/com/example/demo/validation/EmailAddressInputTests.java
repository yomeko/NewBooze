package com.example.demo.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class EmailAddressInputTests {
    @Test void checksLengthAfterTrimmingAndPreservesCase() {
        String address = "A".repeat(251) + "@a.b";
        var allowed = EmailAddressInput.parse(" \t" + address + " ");
        assertThat(allowed.valid()).isTrue();
        assertThat(allowed.normalized()).isEqualTo(address);
        assertThat(allowed.forRedisplay()).isEqualTo(address);

        var oversized = EmailAddressInput.parse("x" + address);
        assertThat(oversized.valid()).isFalse();
        assertThat(oversized.forRedisplay()).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "a@b", "@a.b", "a@@b.c", "a b@c.d", "a@b\tc.d", "a@b.c\nd", "a@b."})
    void rejectsMissingAndMalformedAddresses(String input) {
        var parsed = EmailAddressInput.parse(input);
        assertThat(parsed.valid()).isFalse();
        assertThat(parsed.forRedisplay()).isEqualTo(input == null ? "" : input.trim());
    }
}
