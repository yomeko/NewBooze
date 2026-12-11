package com.example.demo.dto;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Splits the catalog's labeled description without interpreting stored HTML. */
public final class DiscoveryDescription {
    private static final Pattern LABEL = Pattern.compile("【(?:購入先[：:][^】]*|商品詳細|価格対象[：:][^】]*)】");
    private static final Pattern URL = Pattern.compile("^(https?://[^\\s【】<>]+)(.*)$", Pattern.DOTALL | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);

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
        return displayLines(result);
    }

    private static List<Line> displayLines(List<Line> parsed) {
        var lines = new ArrayList<Line>();
        String purchaseUrl = null;
        for (int i = 0; i < parsed.size(); i++) {
            Line line = parsed.get(i);
            if (line.label().startsWith("【購入先")) {
                purchaseUrl = line.url();
                // 購入時の注意書きは容量・価格の行に混ぜず、その下に残す。
                if (purchaseUrl != null && !line.text().isEmpty() && i + 1 < parsed.size()
                        && parsed.get(i + 1).label().startsWith("【価格対象")) {
                    lines.add(new Line(line.label(), "", purchaseUrl));
                    lines.add(parsed.get(++i));
                    lines.add(new Line("", line.text(), null));
                    continue;
                }
            }
            if (purchaseUrl != null && line.label().equals("【商品詳細】") && purchaseUrl.equals(line.url())) {
                if (!line.text().isEmpty()) lines.add(new Line("", line.text(), null));
                continue;
            }
            lines.add(line);
        }
        return List.copyOf(lines);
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
