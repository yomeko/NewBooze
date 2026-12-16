package com.example.demo.security;

import java.util.Base64;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OneTimeTokenSupportTests {
    @Test void generatesFreshUrlSafeTokensWithoutPadding() {
        String token = OneTimeTokenSupport.newUrlToken();
        assertThat(token).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(OneTimeTokenSupport.newUrlToken());
        assertThat(Base64.getUrlDecoder().decode(token)).hasSize(32);
    }

    @Test void returnsTheFullLowercaseSha256Digest() {
        assertThat(OneTimeTokenSupport.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
