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
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.*;

class SearchRecommendationServiceTests {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private final GuestService guests = mock(GuestService.class);
    private final MemberSearchInterestRepository memberSearch = mock(MemberSearchInterestRepository.class);
    private final TagRepository tags = mock(TagRepository.class);
    private final SearchRecommendationService recommendations;

    SearchRecommendationServiceTests() {
        ZoneId japan = ZoneId.of("Asia/Tokyo");
        var clock = Clock.fixed(TODAY.atStartOfDay(japan).toInstant(), japan);
        recommendations = new SearchRecommendationService(guests, memberSearch,
                mock(UserPreferenceRepository.class), mock(FavoriteRepository.class), tags,
                mock(SakeTagRepository.class), clock);
    }

    @Test void weightsAreBoundedAndReasonsIdentifyOnlySharedPositiveTags() {
        var profile = new SearchRecommendationService.Profile(Map.of("甘口", 7, "軽快", 0),
                Map.of("うまみ", 1.0), Map.of("フルーティー", 1.0));
        var all = profile.match(Map.of("甘口", 3, "うまみ", 2, "フルーティー", 1));
        assertThat(all.reason()).contains("診断で合いそうだった「甘口」", "保存した銘柄の特徴「うまみ」",
                "最近検索した「フルーティー」");
        var diagnosisOnly = profile.match(Map.of("甘口", 4, "フルーティー", -1));
        var favoriteAndSearch = profile.match(Map.of("うまみ", 4, "フルーティー", 4));
        assertThat(diagnosisOnly.score()).isCloseTo(0.70, within(0.00001)).isGreaterThan(favoriteAndSearch.score());
        assertThat(diagnosisOnly.reason()).isEqualTo("診断で合いそうだった「甘口」が重なります。");
        assertThat(profile.match(Map.of("軽快", 6, "辛口", 2)).reason()).isEmpty();
    }

    @Test void aSingleOldSearchLosesWeightThenExpires() {
        when(tags.findAllById(Set.of(1L))).thenReturn(List.of(new Tag(1L, "甘口", "味わい")));
        when(guests.searchSignals("recent")).thenReturn(signals(Map.of(1L, TODAY)));
        when(guests.searchSignals("old")).thenReturn(signals(Map.of(1L, TODAY.minusDays(13))));
        when(guests.searchSignals("expired")).thenReturn(signals(Map.of(1L, TODAY.minusDays(14))));
        assertThat(recommendations.profile(null, "recent").match(Map.of("甘口", 1)).score())
                .isCloseTo(0.08, within(0.00001));
        assertThat(recommendations.profile(null, "old").match(Map.of("甘口", 1)).score())
                .isCloseTo(0.08 / 14, within(0.00001));
        assertThat(recommendations.profile(null, "expired").hasSignals()).isFalse();
    }

    @Test void memberUsesOnlyFiveLatestDistinctTagsAndNeverUsesGuestState() {
        when(memberSearch.recent(7L, TODAY.minusDays(13))).thenReturn(Map.of(
                1L, TODAY, 2L, TODAY, 3L, TODAY, 4L, TODAY, 5L, TODAY,
                6L, TODAY.minusDays(1), 7L, TODAY.plusDays(1)));
        when(tags.findAllById(Set.of(1L, 2L, 3L, 4L, 5L))).thenReturn(List.of(
                new Tag(1L, "甘口", "味わい"), new Tag(2L, "辛口", "味わい"),
                new Tag(3L, "軽快", "味わい"), new Tag(4L, "濃醇", "味わい"),
                new Tag(5L, "フルーティー", "香り")));

        var profile = recommendations.profile(7L, "other-browser");
        assertThat(profile.match(Map.of("フルーティー", 4)).reason()).contains("フルーティー");
        assertThat(profile.match(Map.of("うまみ", 3)).score()).isZero();
        verifyNoInteractions(guests);
    }

    private GuestService.SearchSignals signals(Map<Long, LocalDate> recent) {
        return new GuestService.SearchSignals(Map.of(), recent, Set.of());
    }
}
