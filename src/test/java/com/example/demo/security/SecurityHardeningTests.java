package com.example.demo.security;

import java.nio.file.*;
import java.time.*;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class SecurityHardeningTests {
    @TempDir Path dir;
    private final Clock clock = Clock.fixed(Instant.ofEpochSecond(59), ZoneOffset.UTC);

    @Test void rfc6238TruncationSingleUseAndPersistence() throws Exception {
        var verifier = new AdminTotp(dir, clock);
        assertThat(verifier.verify(7L, "287082")).isFalse();
        Files.write(dir.resolve("7.key"), Base64.getEncoder().encode("12345678901234567890".getBytes()));
        assertThat(verifier.verify(8L, "287082")).isFalse();
        assertThat(verifier.verify(7L, null)).isFalse();
        assertThat(verifier.verify(7L, "123456")).isFalse();
        assertThat(verifier.verify(7L, "287082")).isTrue();
        assertThat(new AdminTotp(dir, clock).verify(7L, "287082")).isFalse();
        assertThat(new AdminTotp(dir, Clock.offset(clock, Duration.ofMinutes(5))).verify(7L, "287082")).isFalse();
    }

    @Test void parallelUseAllowsOneSuccess() throws Exception {
        var verifier = new AdminTotp(dir, clock);
        Files.write(dir.resolve("7.key"), Base64.getEncoder().encode("12345678901234567890".getBytes()));
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> verifier.verify(7L, "287082"));
            var second = workers.submit(() -> verifier.verify(7L, "287082"));
            assertThat(first.get() ^ second.get()).isTrue();
        }
    }

    @Test void alertsAtFiveAcrossAddressesWithoutLeakingIdentifiers() {
        var mail = mock(JavaMailSender.class);
        try (var events = new SecurityEvents(clock, mail, "app@example.invalid", "ops@example.invalid")) {
            for (int i = 0; i < 4; i++) events.failed("ip" + i, "Member@example.invalid");
            verifyNoInteractions(mail);
            events.failed("another", " member@example.invalid ");
            events.alert("RATE_LIMIT");
            var sent = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
            verify(mail, timeout(2000).times(1)).send(sent.capture());
            assertThat(sent.getValue().getText()).contains("LOGIN_FAILURES").doesNotContain("member@", "another");
            assertThat(sent.getValue().getTo()).containsExactly("ops@example.invalid");
        }
    }

    @Test void onlySecureRequestsReachHandlersWhenHttpsIsRequired() throws Exception {
        var request = new MockHttpServletRequest("POST", "/login");
        request.addHeader("X-Forwarded-Proto", "https");
        var response = new MockHttpServletResponse();
        var filter = new HttpsOnlyFilter();
        filter.doFilter(request, response, (req, res) -> fail("平文リクエストを拒否する"));
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(request.getSession(false)).isNull();
        request.setSecure(true);
        var chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isSameAs(request);
    }

    @Test void auditIncludesRouteActorAndResultButNeverSubmittedData() {
        var logger = (ch.qos.logback.classic.Logger) SecurityEvents.LOG;
        var capture = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        capture.start();
        logger.addAppender(capture);
        try {
            var user = new com.example.demo.entity.User();
            user.setId(17L);
            user.setAdmin(true);
            var actor = new CustomUserDetails(user);
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(actor, null, actor.getAuthorities()));
            var req = new MockHttpServletRequest("POST", "/admin/post-reports/3/dismiss");
            req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/admin/post-reports/{id}/dismiss");
            req.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("id", "3"));
            req.setParameter("password", "sensitive-value");
            var res = new MockHttpServletResponse();
            var audit = new AdminAudit();
            audit.afterCompletion(req, res, this, null);
            audit.postHandle(req, res, this, new ModelAndView("redirect:/admin/post-reports"));
            audit.afterCompletion(req, res, this, null);
            audit.afterCompletion(req, res, this, new Exception("sensitive-value"));
            assertThat(capture.list).extracting(e -> e.getFormattedMessage()).allSatisfy(line ->
                    assertThat(line).contains("actor=17", "target=3").doesNotContain("sensitive-value"));
            assertThat(capture.list).extracting(e -> e.getFormattedMessage().split("outcome=")[1])
                    .containsExactly("REJECTED", "SAVED", "ERROR");
        } finally {
            SecurityContextHolder.clearContext();
            logger.detachAppender(capture);
            capture.stop();
        }
    }
}
