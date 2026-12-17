package com.example.demo.config;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class PublicServiceWindowTests {
    @ParameterizedTest
    @CsvSource({
        "2026-12-18T00:59:59.999Z, GET, 503",
        "2026-12-18T00:59:59.999Z, POST, 503",
        "2026-12-18T00:59:59.999Z, HEAD, 503",
        "2026-12-18T01:00:00Z, GET, 200",
        "2027-01-17T14:59:59.999Z, POST, 200",
        "2027-01-17T15:00:00Z, POST, 410",
        "2027-01-17T15:00:00Z, GET, 410",
        "2027-01-18T00:00:00Z, HEAD, 410"
    })
    void checksWindowBeforePassingRequestsToTheApplication(String time, String method, int status) throws Exception {
        var window = new PublicServiceWindow(Clock.fixed(Instant.parse(time), ZoneOffset.ofHours(-8)));
        var request = new MockHttpServletRequest(method, "/signup");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        window.doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(chain.getRequest() != null).isEqualTo(status == 200);
        assertThat(response.containsHeader("Retry-After")).isEqualTo(status == 503);
        if (status != 200) {
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
            if (method.equals("HEAD")) assertThat(response.getContentAsString()).isEmpty();
            else assertThat(response.getContentAsString()).contains(status == 503 ? "午前10時" : "終了しました");
        }
    }
}
