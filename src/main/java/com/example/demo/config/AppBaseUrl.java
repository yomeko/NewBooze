package com.example.demo.config;

import java.net.URI;

/** メール内リンクにはリクエストのHostを使わず、検証済みの固定URLを使う。 */
public final class AppBaseUrl {
    private AppBaseUrl() {
    }

    public static String normalize(String baseUrl) {
        URI uri = URI.create(baseUrl);
        String host = uri.getHost();
        boolean local = "localhost".equals(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
        boolean allowedScheme = "https".equals(uri.getScheme()) || (local && "http".equals(uri.getScheme()));
        if (host == null || uri.getUserInfo() != null || uri.getQuery() != null
                || uri.getFragment() != null || !allowedScheme) {
            throw new IllegalArgumentException("app.base-urlにはHTTPSの公開URL、またはlocalhostの開発URLを指定してください");
        }
        return baseUrl.replaceAll("/+$", "");
    }
}
