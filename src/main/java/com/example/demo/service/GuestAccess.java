package com.example.demo.service;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/** ゲスト用Cookieはこのブラウザの保存内容にアクセスするための鍵。 */
@Component
public class GuestAccess {
    public static final int RETENTION_DAYS = 30;
    public static final String COOKIE_NAME = "issho_guest";
    private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");

    private final boolean secureSite;

    public GuestAccess(@Value("${app.base-url}") String baseUrl) {
        secureSite = "https".equalsIgnoreCase(URI.create(baseUrl).getScheme());
    }

    public static String token(HttpServletRequest request) {
        String value = null;
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie cookie : cookies) {
            if (!COOKIE_NAME.equals(cookie.getName())) continue;
            if (value != null || !valid(cookie.getValue())) return null;
            value = cookie.getValue();
        }
        return value;
    }

    public static String fingerprint(String token) {
        if (!valid(token)) return null;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public void writeCookie(HttpServletRequest request, HttpServletResponse response, String token) {
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, token == null ? "" : token)
                .path(request.getContextPath().isEmpty() ? "/" : request.getContextPath())
                .httpOnly(true)
                .sameSite("Lax")
                .secure(secureSite || request.isSecure())
                .maxAge(token == null ? Duration.ZERO : Duration.ofDays(RETENTION_DAYS))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private static boolean valid(String token) {
        return token != null && TOKEN_FORMAT.matcher(token).matches();
    }
}
