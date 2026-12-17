package com.example.demo.security;

import jakarta.servlet.http.HttpServletResponse;

/** トークンを扱う画面の保存と、リンク先へのReferer送信を抑える。 */
public final class SensitiveResponseHeaders {
    private SensitiveResponseHeaders() {
    }

    public static void apply(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }
}
