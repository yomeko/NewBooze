package com.example.demo.controller;

import com.example.demo.dto.SakePageDto;
import com.example.demo.model.Sake;
import com.example.demo.model.SakePage;
import com.example.demo.security.AuthenticationRateLimiter;
import com.example.demo.service.GuestAccess;
import com.example.demo.service.GuestAutoSave;
import com.example.demo.service.GuestService;
import com.example.demo.service.SakeCatalogService;
import com.example.demo.service.SakeInteractionService;
import com.example.demo.service.SakePageService;
import com.example.demo.service.SearchRecommendationService;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** DBなしで実際の検索フォームを描画し、再送信とページ送りの条件保持を確認する。 */
class SakeSearchRenderingTests {
    private final SakeCatalogService catalog = mock(SakeCatalogService.class);
    private final SakePageService pages = mock(SakePageService.class);
    private final SakeInteractionService interactions = mock(SakeInteractionService.class);
    private final GuestService guests = mock(GuestService.class);
    private final SearchRecommendationService recommendations = mock(SearchRecommendationService.class);
    private final Cookie guestCookie = new Cookie(GuestAccess.COOKIE_NAME, "g".repeat(43));
    private MockMvc mvc;

    @BeforeEach void setup() {
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode("HTML");
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        var engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.addDialect(new SpringSecurityDialect());
        var views = new ThymeleafViewResolver();
        views.setTemplateEngine(engine);
        views.setCharacterEncoding(StandardCharsets.UTF_8.name());
        var autoSave = new GuestAutoSave(guests, new GuestAccess("https://example.test"),
                new AuthenticationRateLimiter(), mock(TransactionTemplate.class));
        mvc = MockMvcBuilders.standaloneSetup(new SakeSearchController(catalog, pages, interactions,
                        guests, recommendations, autoSave))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setViewResolvers(views).build();
        when(catalog.types()).thenReturn(List.of("純米"));
        when(catalog.tastes()).thenReturn(List.of("甘口", "辛口"));
    }

    @Test void formKeepsKeywordWhenChangingSortAndPrice() throws Exception {
        var oneResult = new SakePageDto(List.of(), 0, 1, 1);
        when(catalog.search("新潟", "", "", null, null, "", "recommended", 0)).thenReturn(oneResult);
        when(catalog.search("新潟", "", "", null, null, "", "priceAsc", 0)).thenReturn(oneResult);
        when(catalog.search("新潟", "", "", 1500, 2999, "", "priceAsc", 0)).thenReturn(oneResult);

        String initial = mvc.perform(get("/search").param("keyword", "新潟"))
                .andExpect(status().isOk()).andExpect(model().attribute("keyword", "新潟"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(initial).contains("<label for=\"search-keyword\">キーワード</label>",
                "value=\"新潟\"", "すべての条件を解除", "method=\"post\"", "自動保存");

        var sortRequest = formValues(initial);
        sortRequest.set("sort", "priceAsc");
        String sorted = mvc.perform(get("/search").params(sortRequest))
                .andExpect(status().isOk()).andExpect(model().attribute("keyword", "新潟"))
                .andExpect(model().attribute("selectedSort", "priceAsc"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        var priceRequest = formValues(sorted);
        priceRequest.set("priceRange", "1500-2999");
        mvc.perform(get("/search").params(priceRequest))
                .andExpect(status().isOk()).andExpect(model().attribute("keyword", "新潟"))
                .andExpect(model().attribute("selectedPriceRange", "1500-2999"));
        verify(catalog).search("新潟", "", "", null, null, "", "priceAsc", 0);
        verify(catalog).search("新潟", "", "", 1500, 2999, "", "priceAsc", 0);
    }

    @Test void recordsOnlyExplicitKnownTasteSubmissionsFromTheIdentifiedBrowser() throws Exception {
        when(guests.isActive(guestCookie.getValue())).thenReturn(true);
        when(recommendations.recordSearch(null, guestCookie.getValue(), "辛口")).thenReturn(true);
        mvc.perform(post("/search").cookie(guestCookie).param("taste", "辛口")
                        .param("priceRange", "1500-2999").param("sort", "priceAsc").param("page", "3")
                        .param("returnTo", "https://example.invalid/"))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("/search?taste=%E8%BE%9B%E5%8F%A3&priceRange=1500-2999&sort=priceAsc"));
        verify(recommendations).recordSearch(null, guestCookie.getValue(), "辛口");
        clearInvocations(recommendations);

        when(catalog.search("", "", "", null, null, "甘口", "recommended", 1))
                .thenReturn(new SakePageDto(List.of(), 1, 2, 8));
        mvc.perform(get("/search").cookie(guestCookie).param("taste", "甘口").param("page", "1"))
                .andExpect(status().isOk());
        mvc.perform(post("/search").cookie(guestCookie).param("taste", "未知")).andExpect(status().isSeeOther());
        mvc.perform(post("/search").cookie(guestCookie).param("keyword", "甘口の話")).andExpect(status().isSeeOther());
        mvc.perform(post("/search").cookie(guestCookie).param("taste", "甘口")
                .header("User-Agent", "ExampleBot")).andExpect(status().isSeeOther());
        verify(recommendations).profile(null, guestCookie.getValue());
        verifyNoMoreInteractions(recommendations);
    }

    @Test void rendersEachActualMatchingReasonOnlyOnThePersonalizedResults() throws Exception {
        var sake = new Sake(1, "検証用", "", "", "純米", "新潟県", 15, 1800,
                "", null, Map.of("辛口", 2), null, 0);
        var profile = mock(SearchRecommendationService.Profile.class);
        when(guests.isActive(guestCookie.getValue())).thenReturn(true);
        when(profile.hasSignals()).thenReturn(true);
        when(recommendations.profile(null, guestCookie.getValue())).thenReturn(profile);
        when(catalog.search("", "", "", null, null, "", "recommended", 0, profile))
                .thenReturn(new SakePageDto(List.of(sake), 0, 1, 1, Map.of(1L, "最近検索した「辛口」が重なります。")));
        when(catalog.search("", "", "", null, null, "", "priceAsc", 0))
                .thenReturn(new SakePageDto(List.of(sake), 0, 1, 1));

        String personalized = mvc.perform(get("/search").cookie(guestCookie))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(personalized).contains("最近検索した「辛口」が重なります。", "method=\"post\"")
                .doesNotContain("登録せずに試す");

        String sorted = mvc.perform(get("/search").cookie(guestCookie).param("sort", "priceAsc"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(sorted).doesNotContain("おすすめした理由");
        verify(recommendations, times(1)).profile(null, guestCookie.getValue());
    }

    @Test void standardNavigationKeepsItsOrderAfterBrowserSavingBegins() throws Exception {
        var sake = new Sake(10, "検証用", "", "", "純米", "新潟県", 15, 1800,
                "", null, Map.of("フルーティー", 2), null, 0);
        var page = new SakePageDto(List.of(sake), 1, 2, 7);
        when(catalog.search("", "", "", null, null, "フルーティー", "recommended", 1)).thenReturn(page);
        when(catalog.search("", "", "", null, null, "フルーティー", "standard", 1)).thenReturn(page);
        var initial = mvc.perform(get("/search").param("taste", "フルーティー").param("page", "1"))
                .andExpect(status().isOk()).andExpect(model().attribute("selectedSort", "standard"))
                .andReturn().getModelAndView().getModel();
        assertThat(initial.get("searchQuery").toString()).contains("sort=standard", "page=1");
        when(guests.isActive(guestCookie.getValue())).thenReturn(true);
        var restored = mvc.perform(get("/search").cookie(guestCookie).param("taste", "フルーティー")
                        .param("sort", "standard").param("page", "1"))
                .andExpect(status().isOk()).andExpect(model().attribute("selectedSort", "standard"))
                .andReturn().getModelAndView().getModel();
        assertThat(restored.get("result")).isEqualTo(initial.get("result"));
        verifyNoInteractions(recommendations);
    }

    @Test void paginationKeepsEveryConditionAndMarksCurrentPage() throws Exception {
        when(catalog.search("新潟", "山", "純米", 1500, 2999, "辛口", "priceAsc", 1))
                .thenReturn(new SakePageDto(List.of(), 1, 3, 15));

        String html = mvc.perform(get("/search").param("keyword", "新潟").param("name", "山")
                .param("type", "純米").param("taste", "辛口").param("priceRange", "1500-2999")
                .param("sort", "priceAsc").param("page", "1"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String pagination = paginationMarkup(html).orElseThrow();
        assertThat(pagination).contains("aria-label=\"検索結果のページ\"", "aria-current=\"page\"", "← 前へ", "次へ →");
        var links = Pattern.compile("href=\"([^\"]+)\"").matcher(pagination).results().toList();
        assertThat(links).hasSize(4);
        for (var link : links) {
            String url = java.net.URLDecoder.decode(link.group(1).replace("&amp;", "&"), StandardCharsets.UTF_8);
            var query = UriComponentsBuilder.fromUriString(url).build().getQueryParams();
            assertThat(UriComponentsBuilder.fromUriString(url).build().getFragment()).isEqualTo("search-results");
            assertThat(query).containsEntry("keyword", List.of("新潟"))
                    .containsEntry("name", List.of("山")).containsEntry("type", List.of("純米"))
                    .containsEntry("taste", List.of("辛口")).containsEntry("priceRange", List.of("1500-2999"))
                    .containsEntry("sort", List.of("priceAsc"));
        }
    }

    @ParameterizedTest
    @CsvSource({
            "0, 100, '1 2 3 4 5 6'",
            "48, 100, '49 50 51 52 53 54'",
            "9, 12, '10 11 12'",
            "11, 12, '12'",
            "0, 1, ''",
            "0, 0, ''"
    })
    void paginationShowsCurrentAndAtMostFiveFollowingPages(int page, int totalPages, String expectedNumbers)
            throws Exception {
        when(catalog.search("", "", "", null, null, "", "recommended", page))
                .thenReturn(new SakePageDto(List.of(), page, totalPages, totalPages * 6L));

        String html = mvc.perform(get("/search").param("page", Integer.toString(page)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var markup = paginationMarkup(html);
        if (totalPages <= 1) {
            assertThat(markup).isEmpty();
            return;
        }

        String pagination = markup.orElseThrow();
        var numberLinks = Pattern.compile("<a\\b[^>]*href=\"([^\"]+)\"[^>]*>\\s*(\\d+)\\s*</a>")
                .matcher(pagination).results().toList();
        assertThat(numberLinks).extracting(link -> link.group(2)).containsExactly(expectedNumbers.split(" "));
        for (var link : numberLinks) {
            var query = UriComponentsBuilder.fromUriString(link.group(1).replace("&amp;", "&"))
                    .build().getQueryParams();
            assertThat(query.getFirst("page")).isEqualTo(Integer.toString(Integer.parseInt(link.group(2)) - 1));
        }
        var current = Pattern.compile("<a\\b[^>]*aria-current=\"page\"[^>]*>\\s*(\\d+)\\s*</a>")
                .matcher(pagination).results().map(link -> link.group(1)).toList();
        assertThat(current).containsExactly(Integer.toString(page + 1));
        assertThat(pagination.contains("← 前へ")).isEqualTo(page > 0);
        assertThat(pagination.contains("次へ →")).isEqualTo(page + 1 < totalPages);
    }

    @Test void keywordIsEscapedAndRecognizedTasteUsesTasteSelection() throws Exception {
        String keyword = "\"><script>alert(1)</script>";
        when(catalog.search(keyword, "", "", null, null, "", "recommended", 0))
                .thenReturn(new SakePageDto(List.of(), 0, 1, 0));
        String html = mvc.perform(get("/search").param("keyword", keyword))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("&lt;script&gt;alert(1)&lt;/script&gt;").doesNotContain("<script>alert(1)</script>");

        when(catalog.search("", "", "", null, null, "辛口", "recommended", 0))
                .thenReturn(new SakePageDto(List.of(), 0, 1, 0));
        String tasteHtml = mvc.perform(get("/search").param("keyword", "#辛口"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(formValues(tasteHtml)).containsEntry("keyword", List.of(""))
                .containsEntry("taste", List.of("辛口"));
    }

    @Test void detailLinksAndBackLinksKeepFiltersSortAndActualPage() throws Exception {
        String keyword = "新潟+山&雪";
        var sake = new Sake(1, "検証用", "", "", "純米", "新潟県", 15, 1800,
                "", null, Map.of("辛口", 2), null, 0);
        when(catalog.search(keyword, "山", "純米", 1500, 2999, "辛口", "priceAsc", 8))
                .thenReturn(new SakePageDto(List.of(sake), 1, 2, 7));
        when(catalog.findById(1)).thenReturn(Optional.of(sake));
        when(pages.pageFor(sake)).thenReturn(new SakePage(1, sake.name(), "", "", null, null,
                null, null, null, null, "", null, null));
        when(interactions.publicReviews(1, "newest", 0)).thenReturn(
                new SakeInteractionService.ReviewPage(List.of(), 11, 4, 0, 2, "newest"));

        String search = mvc.perform(get("/search").param("keyword", keyword).param("name", "山")
                .param("type", "純米").param("taste", "辛口").param("priceRange", "1500-2999")
                .param("sort", "priceAsc").param("page", "8"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String expectedQuery = "keyword=" + URLEncoder.encode(keyword, StandardCharsets.UTF_8)
                + "&name=%E5%B1%B1&type=%E7%B4%94%E7%B1%B3&taste=%E8%BE%9B%E5%8F%A3"
                + "&priceRange=1500-2999&sort=priceAsc&page=1";
        String detailLink = Pattern.compile("<a class=\"sake-card-detail-link\"[^>]*href=\"([^\"]+)\"")
                .matcher(search).results().findFirst().orElseThrow().group(1).replace("&amp;", "&");
        assertThat(detailLink).isEqualTo("/sake/1?" + expectedQuery);

        String detail = mvc.perform(get(URI.create(detailLink)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String htmlQuery = expectedQuery.replace("&", "&amp;");
        assertThat(detail).contains("href=\"/search?" + htmlQuery + "#search-results\"", "検索結果に戻る",
                "href=\"/sake/1?reviewSort=newest&amp;reviewPage=1&amp;" + htmlQuery + "#public-reviews\"",
                "name=\"page\" value=\"1\"", "name=\"keyword\" value=\"新潟+山&amp;雪\"");

        mvc.perform(get("/sake/1").param("page", "invalid").param("returnTo", "https://example.invalid/"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("class=\"back\" href=\"/search\"")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("https://example.invalid/"))));
    }

    private Optional<String> paginationMarkup(String html) {
        return Pattern.compile("<nav\\b[^>]*aria-label=\"検索結果のページ\"[^>]*>.*?</nav>", Pattern.DOTALL)
                .matcher(html).results().map(match -> match.group()).findFirst();
    }

    /** ブラウザと同じく、実際に描画されたinputと選択中のoptionを集める。 */
    private MultiValueMap<String, String> formValues(String html) {
        String form = Pattern.compile("<form class=\"search-form\".*?</form>", Pattern.DOTALL)
                .matcher(html).results().findFirst().orElseThrow().group();
        var values = new LinkedMultiValueMap<String, String>();
        Pattern.compile("<input\\b[^>]*>").matcher(form).results().forEach(input ->
                values.set(attribute(input.group(), "name"), attribute(input.group(), "value")));
        Pattern.compile("<select\\b[^>]*>.*?</select>", Pattern.DOTALL).matcher(form).results().forEach(select -> {
            var options = Pattern.compile("<option\\b[^>]*>").matcher(select.group()).results().map(match -> match.group()).toList();
            String chosen = options.stream().filter(option -> option.contains("selected=\"selected\""))
                    .findFirst().orElse(options.getFirst());
            values.set(attribute(select.group().substring(0, select.group().indexOf('>')), "name"), attribute(chosen, "value"));
        });
        return values;
    }

    private String attribute(String tag, String name) {
        return Pattern.compile("\\b" + name + "=\"([^\"]*)\"").matcher(tag).results()
                .findFirst().orElseThrow().group(1);
    }
}
