package com.example.demo.validation;

import java.util.regex.Pattern;

/** 認証メールの再送とパスワード再設定の受付で使う簡易形式チェック。 */
public final class EmailAddressInput {
    private static final int MAX_LENGTH = 255;
    private static final Pattern BASIC_EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private EmailAddressInput() {
    }

    public record Parsed(String normalized, boolean valid) {
        public String forRedisplay() {
            return normalized.length() <= MAX_LENGTH ? normalized : "";
        }
    }

    public static Parsed parse(String raw) {
        String normalized = raw == null ? "" : raw.trim();
        boolean valid = normalized.length() <= MAX_LENGTH && BASIC_EMAIL.matcher(normalized).matches();
        return new Parsed(normalized, valid);
    }
}
