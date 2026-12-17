package com.example.demo.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** 公開環境だけで認証・集計・保存より前に受付期間を判定する。サーバーの設定時刻帯には依存しない。 */
@Component
@Profile("public")
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public final class PublicServiceWindow extends OncePerRequestFilter {
    private static final Instant START = OffsetDateTime.parse("2026-12-18T10:00:00+09:00").toInstant();
    private static final Instant END = OffsetDateTime.parse("2027-01-18T00:00:00+09:00").toInstant();
    private final Clock clock;

    public PublicServiceWindow() {
        this(Clock.systemUTC());
    }

    PublicServiceWindow(Clock clock) {
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        Instant now = clock.instant();
        boolean waiting = now.isBefore(START);
        if (!waiting && now.isBefore(END)) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(waiting ? HttpServletResponse.SC_SERVICE_UNAVAILABLE : HttpServletResponse.SC_GONE);
        if (waiting) response.setDateHeader("Retry-After", START.toEpochMilli());
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'; base-uri 'none'");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setContentType("text/html;charset=UTF-8");
        if (!"HEAD".equals(request.getMethod())) {
            String message = waiting
                    ? "2026年12月18日 午前10時（日本時間）に公開します。開始時刻になったら、このページを再読み込みしてください。"
                    : "2027年1月18日 午前0時（日本時間）にサービスを終了しました。ご利用ありがとうございました。";
            response.getWriter().write("""
                    <!doctype html><html lang="ja"><head><meta charset="UTF-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1">
                    <title>一升の出会い</title></head>
                    <body><main><h1>一升の出会い</h1><p>%s</p></main></body></html>
                    """.formatted(message));
        }
    }
}
