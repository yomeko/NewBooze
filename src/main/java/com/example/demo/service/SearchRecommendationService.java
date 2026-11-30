package com.example.demo.service;

import com.example.demo.entity.Tag;
import com.example.demo.repository.FavoriteRepository;
import com.example.demo.repository.MemberSearchInterestRepository;
import com.example.demo.repository.SakeTagRepository;
import com.example.demo.repository.TagRepository;
import com.example.demo.repository.UserPreferenceRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 好みの診断、気になる銘柄、最近検索した特徴を別々の手がかりとして扱う。 */
@Service
public class SearchRecommendationService {
    private static final int SEARCH_DAYS = GuestService.SEARCH_RELEVANCE_DAYS;
    private static final int MAX_SEARCH_TAGS = 5;
    private static final double DIAGNOSIS_WEIGHT = 0.70;
    private static final double FAVORITE_WEIGHT = 0.22;
    private static final double SEARCH_WEIGHT = 0.08;

    private final GuestService guests;
    private final MemberSearchInterestRepository memberSearch;
    private final UserPreferenceRepository preferences;
    private final FavoriteRepository favorites;
    private final TagRepository tags;
    private final SakeTagRepository sakeTags;
    private final Clock clock;

    @Autowired
    public SearchRecommendationService(GuestService guests, MemberSearchInterestRepository memberSearch,
            UserPreferenceRepository preferences, FavoriteRepository favorites,
            TagRepository tags, SakeTagRepository sakeTags) {
        this(guests, memberSearch, preferences, favorites, tags, sakeTags, Clock.system(ZoneId.of("Asia/Tokyo")));
    }

    SearchRecommendationService(GuestService guests, MemberSearchInterestRepository memberSearch,
            UserPreferenceRepository preferences, FavoriteRepository favorites,
            TagRepository tags, SakeTagRepository sakeTags, Clock clock) {
        this.guests = guests;
        this.memberSearch = memberSearch;
        this.preferences = preferences;
        this.favorites = favorites;
        this.tags = tags;
        this.sakeTags = sakeTags;
        this.clock = clock;
    }

    // 検索フォームで選ばれ、現行銘柄に付いていると確認できたタグだけを受け取る。
    @Transactional
    public void recordSearch(Long userId, String guestToken, String taste) {
        if (userId == null && guestToken == null) return;
        tags.findByName(taste).ifPresent(tag -> {
            if (userId != null) {
                memberSearch.record(userId, tag.getId(), LocalDate.now(clock));
            } else {
                guests.recordSearch(guestToken, List.of(tag.getId()));
            }
        });
    }

    @Transactional(readOnly = true)
    public Profile profile(Long userId, String guestToken) {
        LocalDate today = LocalDate.now(clock);
        if (userId != null) {
            var diagnosis = preferences.findByIdUserId(userId).stream()
                    .collect(Collectors.toMap(preference -> preference.getId().getTagId(), preference -> preference.getScore()));
            var favoriteIds = favorites.findTop8ByIdUserIdOrderByCreatedAtDescIdSakeIdDesc(userId).stream()
                    .map(favorite -> favorite.getId().getSakeId()).collect(Collectors.toSet());
            return build(diagnosis, memberSearch.recent(userId, earliestDate(today)), favoriteIds, today);
        }
        if (guestToken == null) return Profile.EMPTY;
        var signals = guests.searchSignals(guestToken);
        return build(signals.diagnosisScores(), signals.recentTags(), signals.favoriteIds(), today);
    }

    @Scheduled(cron = "0 23 3 * * *", zone = "Asia/Tokyo")
    public void purgeOldMemberSearches() {
        memberSearch.deleteBefore(earliestDate(LocalDate.now(clock)));
    }

    private LocalDate earliestDate(LocalDate today) {
        return today.minusDays(SEARCH_DAYS - 1L);
    }

    private Profile build(Map<Long, Integer> diagnosis, Map<Long, LocalDate> recentSearch,
            Set<Long> favoriteIds, LocalDate today) {
        LocalDate earliest = earliestDate(today);
        var recent = recentSearch.entrySet().stream()
                .filter(entry -> !entry.getValue().isBefore(earliest) && !entry.getValue().isAfter(today))
                .sorted(Map.Entry.<Long, LocalDate>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(MAX_SEARCH_TAGS).toList();
        var tagIds = new HashSet<>(diagnosis.keySet());
        recent.forEach(entry -> tagIds.add(entry.getKey()));
        var namedDiagnosis = new TreeMap<String, Integer>();
        var namedSearch = new TreeMap<String, Double>();
        if (!tagIds.isEmpty()) {
            var names = tags.findAllById(tagIds).stream().collect(Collectors.toMap(Tag::getId, Tag::getName));
            diagnosis.forEach((id, score) -> {
                if (names.containsKey(id) && score > 0) namedDiagnosis.put(names.get(id), score);
            });
            recent.forEach(entry -> {
                if (names.containsKey(entry.getKey())) {
                    long age = ChronoUnit.DAYS.between(entry.getValue(), today);
                    namedSearch.put(names.get(entry.getKey()), (SEARCH_DAYS - age) / (double) SEARCH_DAYS);
                }
            });
        }
        return new Profile(namedDiagnosis, favoriteVector(favoriteIds), namedSearch);
    }

    private Map<String, Double> favoriteVector(Set<Long> favoriteIds) {
        if (favoriteIds.isEmpty()) return Map.of();
        var bySake = new TreeMap<Long, Map<String, Integer>>();
        for (var entry : sakeTags.findByIdSakeIdIn(new ArrayList<>(favoriteIds))) {
            bySake.computeIfAbsent(entry.getId().getSakeId(), id -> new TreeMap<>())
                    .put(entry.getTag().getName(), entry.getScore().intValue());
        }
        var combined = new TreeMap<String, Double>();
        for (var vector : bySake.values()) {
            // 銘柄ごとに正規化して足し、登録されたタグ数や点数の大きさだけで寄与が増えないようにする。
            unitVector(vector).forEach((tag, weight) -> combined.merge(tag, weight, Double::sum));
        }
        return combined;
    }

    private static Map<String, Double> unitVector(Map<String, ? extends Number> scores) {
        var positive = new TreeMap<String, Double>();
        scores.forEach((tag, score) -> {
            double value = score.doubleValue();
            if (value > 0) positive.put(tag, value);
        });
        double length = Math.sqrt(positive.values().stream().mapToDouble(value -> value * value).sum());
        positive.replaceAll((tag, value) -> value / length);
        return positive;
    }

    public static final class Profile {
        private static final Profile EMPTY = new Profile(Map.of(), Map.of(), Map.of());
        private final Map<String, Double> diagnosis;
        private final Map<String, Double> favorite;
        private final Map<String, Double> search;
        private final double searchRecency;

        Profile(Map<String, Integer> diagnosis, Map<String, Double> favorite, Map<String, Double> search) {
            this.diagnosis = unitVector(diagnosis);
            this.favorite = unitVector(favorite);
            this.search = unitVector(search);
            // 検索だけが残ったときも、時間がたてばその寄与自体が小さくなる。
            searchRecency = search.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
        }

        public boolean hasSignals() {
            return !diagnosis.isEmpty() || !favorite.isEmpty() || !search.isEmpty();
        }

        public Match match(Map<String, Integer> sakeScores) {
            var sake = unitVector(sakeScores);
            var reasons = new ArrayList<String>();
            double score = contribution(diagnosis, sake, "診断で合いそうだった「%s」", reasons) * DIAGNOSIS_WEIGHT
                    + contribution(favorite, sake, "保存した銘柄の特徴「%s」", reasons) * FAVORITE_WEIGHT
                    + contribution(search, sake, "最近検索した「%s」", reasons) * SEARCH_WEIGHT * searchRecency;
            String reason = reasons.isEmpty() ? "" : String.join("と、", reasons) + "が重なります。";
            return new Match(score, reason);
        }

        private static double contribution(Map<String, Double> source, Map<String, Double> sake,
                String description, List<String> reasons) {
            double sum = 0;
            double highest = 0;
            String bestTag = null;
            for (var entry : source.entrySet()) {
                double overlap = entry.getValue() * sake.getOrDefault(entry.getKey(), 0.0);
                sum += overlap;
                if (overlap > highest) {
                    highest = overlap;
                    bestTag = entry.getKey();
                }
            }
            if (bestTag != null) reasons.add(description.formatted(bestTag));
            return sum;
        }
    }

    public record Match(double score, String reason) {}
}
