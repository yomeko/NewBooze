package com.example.demo.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;

/** 調査済みURLを銘柄名・産地で引き、蔵元が登録されていれば蔵元も照合する。 */
final class CatalogMedia {
    private record Key(String name, String region) {}
    record Entry(String brewery, String imageUrl, String purchaseUrl, String purchaseLabel) {}
    private static final Map<Key, List<Entry>> ENTRIES = load();

    private CatalogMedia() {}

    static Entry find(String name, String region, String brewery) {
        var candidates = ENTRIES.getOrDefault(new Key(name, region), List.of());
        if (brewery == null || brewery.isBlank()) return candidates.size() == 1 ? candidates.getFirst() : null;
        return candidates.stream().filter(entry -> brewery.equals(entry.brewery())).findFirst().orElse(null);
    }

    private static Map<Key, List<Entry>> load() {
        var entries = new HashMap<Key, List<Entry>>();
        var resource = new ClassPathResource("data/catalog-media.tsv");
        try (var reader = new BufferedReader(new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            reader.readLine();
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.split("\\t", -1);
                if (fields.length != 8) throw new IllegalStateException("銘柄URL台帳の列数が不正です");
                entries.computeIfAbsent(new Key(fields[0], fields[2]), key -> new ArrayList<>())
                        .add(new Entry(fields[1], fields[3], fields[4], fields[5]));
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return Map.copyOf(entries);
    }
}
