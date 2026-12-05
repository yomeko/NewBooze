package com.example.demo.controller;

import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class SakeSearchQueryTests {
    @Test void diagnosisContextSurvivesActionsWithoutAcceptingAnArbitraryReturnUrl() {
        String resultId = "12345678-1234-1234-1234-123456789abc";
        var context = SakeSearchQuery.parameters(Map.of("from", "diagnosis", "resultId", resultId,
                "next", "https://example.invalid", "returnTo", "//example.invalid"));
        assertThat(context).containsOnlyKeys("from", "resultId");
        assertThat(SakeSearchQuery.backUrl(context, 7))
                .isEqualTo("/diagnosis/result?resultId=" + resultId + "#diagnosis-sake-7");
        assertThat(SakeSearchQuery.parameters(Map.of("from", "diagnosis", "resultId", "//example.invalid"))).isEmpty();
        assertThat(SakeSearchQuery.backUrl(Map.of("from", "https://example.invalid"), 7)).isEqualTo("/search");
    }

    @Test void latestGuestResultAndEncodedSearchBothHaveFixedLocalReturnPaths() {
        assertThat(SakeSearchQuery.backUrl(Map.of("from", "diagnosis"), 7))
                .isEqualTo("/diagnosis/result#diagnosis-sake-7");
        String path = SakeSearchQuery.backUrl(Map.of("keyword", "純米+A&B", "page", "1"), 7);
        assertThat(path).isEqualTo("/search?keyword=%E7%B4%94%E7%B1%B3%2BA%26B&page=1#search-results");
    }
}
