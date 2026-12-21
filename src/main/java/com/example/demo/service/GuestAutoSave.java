package com.example.demo.service;

import com.example.demo.security.AuthenticationRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 入力とCSRFを確認したゲストの操作で、最初の記録とCookieを一緒に作る。 */
@Service
public class GuestAutoSave {
    private final GuestService guests;
    private final GuestAccess access;
    private final AuthenticationRateLimiter limiter;
    private final TransactionTemplate transactions;

    public GuestAutoSave(GuestService guests, GuestAccess access, AuthenticationRateLimiter limiter,
                         TransactionTemplate transactions) {
        this.guests = guests;
        this.access = access;
        this.limiter = limiter;
        this.transactions = transactions;
    }

    /** 保存できた場合だけ照合用トークンを返す。既存のCookieの期限は延長しない。 */
    public String save(HttpServletRequest request, HttpServletResponse response, Predicate<String> record) {
        if (!"POST".equals(request.getMethod()) || request.getUserPrincipal() != null
                || !AnalyticsRequestPolicy.isHumanAction(request)) return null;

        String existing = GuestAccess.token(request);
        if (existing != null && guests.isActive(existing)) {
            return record.test(existing) ? existing : null;
        }
        // 従来の保存開始と同じ上限を使う。上限後も診断結果と検索結果は表示する。
        if (!limiter.check("/guest/start", request.getRemoteAddr(), null).allowed()) return null;
        String token = transactions.execute(status -> {
            String created = guests.start(null, true);
            if (record.test(created)) return created;
            status.setRollbackOnly();
            return null;
        });
        if (token != null) access.writeCookie(request, response, token);
        return token;
    }
}
