package com.example.demo.service;

import com.example.demo.dto.TastePresentation;
import com.example.demo.model.Sake;
import com.example.demo.repository.UserPreferenceRepository;
import java.io.IOException;
import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/** ホームの1銘柄を抽選し、編集者が指定したメジャー銘柄とタグの近さを比較する。 */
@Service
public class SakeDiscoveryService {
    private final SakeCatalogService catalog;
    private final UserPreferenceRepository preferences;
    private final GuestService guests;
    private final Map<String, MajorReference> references;

    public SakeDiscoveryService(SakeCatalogService catalog, UserPreferenceRepository preferences,
            GuestService guests, ObjectMapper mapper,
            @Value("${app.major-sake:classpath:data/major-sake.json}") Resource source) throws IOException {
        this.catalog = catalog;
        this.preferences = preferences;
        this.guests = guests;
        try (var input = source.getInputStream()) {
            references = java.util.Arrays.stream(mapper.readValue(input, MajorReference[].class))
                    .collect(java.util.stream.Collectors.toUnmodifiableMap(MajorReference::name, ref -> ref));
        }
    }

    public Optional<Discovery> discoverForGuest(String token) {
        return draw(guestScores(token));
    }

    // 検索タグ・お気に入りは使わず、有効なゲストの最新診断だけを反映する。
    Map<String, Integer> guestScores(String token) {
        if (token == null) return Map.of();
        return guests.latestDiagnosis(token).map(GuestService.Diagnosis::preferences)
                .orElseGet(Map::of).entrySet().stream()
                .filter(entry -> entry.getValue() > 0)
                .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public Optional<Discovery> discoverForMember(long userId) {
        Map<String, Integer> scores = new java.util.HashMap<>();
        for (var preference : preferences.findByIdUserIdOrderByScoreDesc(userId)) {
            if (preference.getScore() > 0) scores.put(preference.getTag().getName(), preference.getScore());
        }
        return draw(scores);
    }

    private Optional<Discovery> draw(Map<String, Integer> scores) {
        List<Sake> all = catalog.all();
        if (all.isEmpty()) return Optional.empty();
        Sake selected;
        if (scores.isEmpty()) {
            selected = all.get(ThreadLocalRandom.current().nextInt(all.size()));
        } else {
            double[] weights = new double[all.size()];
            double total = 0;
            for (int i = 0; i < all.size(); i++) {
                weights[i] = drawWeight(scores, all.get(i));
                total += weights[i];
            }
            double ticket = ThreadLocalRandom.current().nextDouble(total);
            int i = 0;
            while (i < weights.length - 1 && ticket >= weights[i]) ticket -= weights[i++];
            selected = all.get(i);
        }
        return Optional.of(new Discovery(selected, similarMajor(selected, all).orElse(null)));
    }

    static double drawWeight(Map<String, Integer> scores, Sake sake) {
        return 1 + similarity(scores, sake.tagScores());
    }

    /** 同一銘柄を除外し、正の共通タグがある候補のコサイン類似度を比較。同点はID順。 */
    Optional<MajorMatch> similarMajor(Sake selected, List<Sake> all) {
        return all.stream().filter(sake -> sake.id() != selected.id() && references.containsKey(sake.name()))
                .map(sake -> new MajorMatch(sake, similarity(selected.tagScores(), sake.tagScores()),
                        TastePresentation.matchingTags(selected.tagScores(), sake.tagScores()), references.get(sake.name())))
                .filter(match -> match.score() > 0 && !match.matchingTags().isEmpty())
                .sorted(Comparator.comparingDouble(MajorMatch::score).reversed()
                        .thenComparingLong(match -> match.sake().id()))
                .findFirst();
    }

    private static double similarity(Map<String, Integer> left, Map<String, Integer> right) {
        double dot = 0, leftNorm = 0, rightNorm = 0;
        for (var entry : left.entrySet()) {
            double value = Math.max(0, entry.getValue());
            leftNorm += value * value;
            dot += value * Math.max(0, right.getOrDefault(entry.getKey(), 0));
        }
        for (int raw : right.values()) {
            double value = Math.max(0, raw);
            rightNorm += value * value;
        }
        return leftNorm == 0 || rightNorm == 0 ? 0 : dot / Math.sqrt(leftNorm * rightNorm);
    }

    public boolean isMajor(String name) {
        return references.containsKey(name);
    }

    public List<MajorReference> majorReferences() {
        return references.values().stream().sorted(Comparator.comparing(MajorReference::name)).toList();
    }

    public record Discovery(Sake sake, MajorMatch similar) {}
    public record MajorMatch(Sake sake, double score, List<String> matchingTags, MajorReference reference) {}
    public record MajorReference(String name, String reason, String productUrl, String retailerUrl, String checkedOn) {
        public MajorReference {
            if (name == null || name.isBlank() || reason == null || reason.isBlank()
                    || checkedOn == null || checkedOn.isBlank())
                throw new IllegalArgumentException("メジャー銘柄の名称・根拠・確認日が必要です");
            for (String url : List.of(productUrl, retailerUrl)) {
                URI uri = URI.create(url);
                if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
                    throw new IllegalArgumentException("根拠リンクにはHTTPSのURLを指定してください");
            }
        }
    }
}
