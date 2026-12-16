package com.example.demo.service;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class GuestAccessTests {
    private static final String TOKEN = "A".repeat(43);

    @Test
    void countsOnlyEligibleStartsWhenMeasurementIsEnabled() {
        for (boolean enabled : new boolean[]{true, false}) {
            for (boolean eligible : new boolean[]{true, false}) {
                var store = org.mockito.Mockito.mock(com.example.demo.repository.GuestRepository.class);
                var service = new GuestService(store, new tools.jackson.databind.ObjectMapper(), enabled);
                String token = service.start(null, eligible);
                org.mockito.Mockito.verify(store).create(org.mockito.Mockito.eq(GuestAccess.fingerprint(token)),
                        org.mockito.Mockito.any(), org.mockito.Mockito.eq(enabled && eligible));
            }
        }
    }

    @Test
    void acceptsOneWellFormedCookieAndRejectsMalformedOrConflictingCookies() {
        var request = new MockHttpServletRequest();
        assertThat(GuestAccess.token(request)).isNull();
        request.setCookies(new Cookie(GuestAccess.COOKIE_NAME, TOKEN));
        assertThat(GuestAccess.token(request)).isEqualTo(TOKEN);
        assertThat(GuestAccess.fingerprint(TOKEN)).matches("[0-9a-f]{64}");

        request.setCookies(new Cookie(GuestAccess.COOKIE_NAME, "invalid"));
        assertThat(GuestAccess.token(request)).isNull();
        assertThat(GuestAccess.fingerprint("invalid")).isNull();
        request.setCookies(new Cookie(GuestAccess.COOKIE_NAME, TOKEN), new Cookie(GuestAccess.COOKIE_NAME, TOKEN));
        assertThat(GuestAccess.token(request)).isNull();
    }

    @Test
    void secureSiteSendsAHostOnlyCookieWithFixedExpiryEvenBehindAProxy() {
        var access = new GuestAccess("https://example.test");
        var request = new MockHttpServletRequest();
        request.setContextPath("/issho");
        var stored = new MockHttpServletResponse();
        access.writeCookie(request, stored, TOKEN);
        assertThat(stored.getHeader("Set-Cookie")).contains(GuestAccess.COOKIE_NAME + "=" + TOKEN,
                "Path=/issho", "Max-Age=2592000", "Secure", "HttpOnly", "SameSite=Lax").doesNotContain("Domain=");

        var cleared = new MockHttpServletResponse();
        access.writeCookie(request, cleared, null);
        assertThat(cleared.getHeader("Set-Cookie")).contains(GuestAccess.COOKIE_NAME + "=;",
                "Path=/issho", "Max-Age=0", "Secure", "HttpOnly", "SameSite=Lax");
    }
}
