package com.example.demo.config;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AppBaseUrlTests {
    @ParameterizedTest
    @ValueSource(strings = {"https://example.test", "https://example.test:8443/app/v1",
            "http://localhost:8080", "http://127.0.0.1", "http://[::1]:8080/app"})
    void preservesTheHostPortAndPathAndRemovesTrailingSlashes(String url) {
        assertThat(AppBaseUrl.normalize(url)).isEqualTo(url);
        assertThat(AppBaseUrl.normalize(url + "///")).isEqualTo(url);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://example.test", "http://localhost.example.test", "ftp://localhost",
            "https://user@example.test", "https://example.test?x=1", "https://example.test/#part",
            "https:///path", "/relative", "https://invalid host", ""})
    void rejectsInvalidLinkBases(String url) {
        assertThatThrownBy(() -> AppBaseUrl.normalize(url)).isInstanceOf(IllegalArgumentException.class);
    }
}
