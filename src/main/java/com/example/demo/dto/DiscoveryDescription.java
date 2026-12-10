package com.example.demo.dto;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Splits the catalog's labeled description without interpreting stored HTML. */
public final class DiscoveryDescription {
    private static final Pattern LABEL = Pattern.compile("【(?:購入先[：:][^】]*|商品詳細|価格対象[：:][^】]*)】");
    private static final Pattern URL = Pattern.compile("^(https?://[^\\s【】<>]+)(.*)$", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    public record Line(String label, String text, String url) {}

    private DiscoveryDescription() {}

    public static List<Line> lines(String description) {
        if (description == null || description.isBlank()) return List.of();
        var result = new ArrayList<Line>();
        var matcher = LABEL.matcher(description);
        int start = 0;
        String label = "";
        while (matcher.find()) {
            add(result, label, description.substring(start, matcher.start()).strip());
            label = matcher.group();
            start = matcher.end();
        }
        add(result, label, description.substring(start).strip());
        return List.copyOf(result);
    }

    private static void add(List<Line> result, String label, String text) {
        if (label.isEmpty() && text.isEmpty()) return;
        if (label.startsWith("【購入先") || label.equals("【商品詳細】")) {
            var match = URL.matcher(text);
            if (match.matches() && safeUrl(match.group(1))) {
                result.add(new Line(label, match.group(2).strip(), match.group(1)));
                return;
            }
        }
        result.add(new Line(label, text, null));
    }

    private static boolean safeUrl(String value) {
        try {
            var uri = URI.create(value);
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
