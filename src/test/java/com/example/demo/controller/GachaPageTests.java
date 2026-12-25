package com.example.demo.controller;

import com.example.demo.config.PublicationInformation;
import com.example.demo.config.SecurityConfig;
import com.example.demo.entity.User;
import com.example.demo.model.Sake;
import com.example.demo.security.CustomUserDetails;
import com.example.demo.repository.UserRepository;
import com.example.demo.security.AuthenticationRateLimiter;
import com.example.demo.service.AnalyticsService;
import com.example.demo.service.GuestAccess;
import jakarta.servlet.http.Cookie;
import com.example.demo.service.SakeCatalogService;
import com.example.demo.service.SakeDiscoveryService;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 実際のテンプレートと認可設定を通し、DBに依存せず新旧のガチャ画面を確認する。 */
@WebMvcTest({HomeController.class, GachaController.class})
@Import(SecurityConfig.class)
class GachaPageTests {
    @Autowired MockMvc mvc;
    @MockitoBean SakeDiscoveryService discovery;
    @MockitoBean SakeCatalogService catalog;
    @MockitoBean PublicationInformation publication;
    @MockitoBean UserRepository users;
    @MockitoBean AuthenticationRateLimiter limiter;
    @MockitoBean AnalyticsService analytics;

    @ParameterizedTest
    @ValueSource(strings = {"/", "/gacha"})
    void loggedInMemberIgnoresGuestCookieEvenWithoutSavedPreferences(String path) throws Exception {
        var member = new User();
        member.setId(7L);
        member.setName("テスト");
        member.setEmail("test@example.invalid");
        member.setPasswordHash("test");
        when(users.findById(7L)).thenReturn(Optional.of(member));
        mvc.perform(get(path).param("draw", java.util.UUID.randomUUID().toString())
                .with(user(new CustomUserDetails(member))).cookie(new Cookie(GuestAccess.COOKIE_NAME, "a".repeat(43))))
                .andExpect(status().isOk());
        verify(discovery).discoverForMember(7L);
        verify(discovery, never()).discoverForGuest(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/gacha"})
    void onlyValidGuestCookiesReachGuestDraws(String path) throws Exception {
        String token = "a".repeat(43);
        String draw = java.util.UUID.randomUUID().toString();
        mvc.perform(get(path).param("draw", draw).cookie(new Cookie(GuestAccess.COOKIE_NAME, token)))
                .andExpect(status().isOk());
        mvc.perform(get(path).param("draw", draw).cookie(new Cookie(GuestAccess.COOKIE_NAME, "bad")))
                .andExpect(status().isOk());
        verify(discovery).discoverForGuest(token);
        verify(discovery).discoverForGuest(null);
        verify(discovery, never()).discoverForMember(anyLong());
    }

    @Test void changingGuestCookieSeparatesCachedDrawsAndNewDrawsReadTheDiagnosisAgain() throws Exception {
        var session = new MockHttpSession();
        String draw = java.util.UUID.randomUUID().toString();
        String a = "a".repeat(43), b = "b".repeat(43);
        var first = new SakeDiscoveryService.Discovery(sake(30, "一本目"), null);
        var second = new SakeDiscoveryService.Discovery(sake(31, "二本目"), null);
        when(discovery.discoverForGuest(a)).thenReturn(Optional.of(first));
        when(discovery.discoverForGuest(b)).thenReturn(Optional.of(second));
        for (String token : List.of(a, b, a)) {
            mvc.perform(get("/gacha").session(session).param("draw", draw).cookie(new Cookie(GuestAccess.COOKIE_NAME, token)))
                    .andExpect(model().attribute("discovery", token.equals(a) ? first : second));
        }
        mvc.perform(get("/gacha").session(session).param("draw", java.util.UUID.randomUUID().toString())
                .cookie(new Cookie(GuestAccess.COOKIE_NAME, a))).andExpect(status().isOk());
        verify(discovery, times(2)).discoverForGuest(a);
        verify(discovery).discoverForGuest(b);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/gacha"})
    void anonymousPagesReuseThePairDetailsAndEvidence(String path) throws Exception {
        var reference = new SakeDiscoveryService.MajorReference("比較の定番", "公式情報と取扱店を確認",
                "https://example.com/product", "https://example.com/shops", "2026-10-09");
        var pair = new SakeDiscoveryService.Discovery(sake(30, "発見した一本"),
                new SakeDiscoveryService.MajorMatch(sake(1, "比較の定番"), 1, List.of("甘口"), reference));
        when(discovery.discoverForGuest(null)).thenReturn(Optional.of(pair));
        when(discovery.majorReferences()).thenReturn(List.of(reference));

        var rendered = mvc.perform(get(path).param("draw", "11111111-1111-1111-1111-111111111111")).andExpect(status().isOk())
                .andExpect(view().name(path.equals("/") ? "home" : "gacha"))
                .andExpect(model().attribute("discovery", pair))
                .andExpect(content().string(containsString("発見した一本")))
                .andExpect(content().string(containsString("比較の定番")))
                .andExpect(content().string(containsString("似ている理由：甘口")))
                .andExpect(content().string(containsString("href=\"/sake/30\"")))
                .andExpect(content().string(containsString("href=\"/sake/1\"")))
                .andExpect(content().string(containsString("https://example.com/product")))
                .andExpect(content().string(containsString("メジャー銘柄の選定基準と出典")))
                .andExpect(content().string(containsString("href=\"/gacha\"")))
                .andExpect(content().string(containsString("href=\"" + path + "?draw=")))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        if (path.equals("/gacha")) {
            assertThat(rendered).contains("/css/gacha.css", "gacha-draw-controls", "gacha-term-help");
        } else {
            assertThat(rendered).doesNotContain("/css/gacha.css", "gacha-draw-controls", "gacha-term-help");
        }
        verify(discovery).discoverForGuest(null);
        verify(discovery).majorReferences();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/gacha"})
    void descriptionLinksAreClickableAndUnsafeMarkupIsEscaped(String path) throws Exception {
        var selected = new Sake(30, "一本", "", "", "純米", "", 15, 0,
                "説明<script>alert(1)</script> 【購入先：商品購入ページ】 https://example.com/buy?a=1&b=2 "
                + "【商品詳細】 https://example.com/detail 【価格対象：300ml】 説明",
                "", Map.of(), null, 0);
        var comparison = new Sake(31, "比較", "", "", "純米", "", 15, 0,
                "【商品詳細】 javascript:alert(1)", "", Map.of(), null, 0);
        var ref = new SakeDiscoveryService.MajorReference("比較", "理由", "https://example.com", "https://example.com", "2026-12-10");
        when(discovery.discoverForGuest(null)).thenReturn(Optional.of(new SakeDiscoveryService.Discovery(selected,
                new SakeDiscoveryService.MajorMatch(comparison, 1, List.of("甘口"), ref))));
        when(discovery.majorReferences()).thenReturn(List.of());
        mvc.perform(get(path).param("draw", "11111111-1111-1111-1111-111111111111")).andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"https://example.com/buy?a=1&amp;b=2\"")))
                .andExpect(content().string(containsString("href=\"https://example.com/detail\"")))
                .andExpect(content().string(containsString(">詳細</a>")))
                .andExpect(content().string(containsString("【価格対象：300ml】")))
                .andExpect(content().string(containsString("&lt;script&gt;")))
                .andExpect(content().string(not(containsString("href=\"javascript:alert(1)\""))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/gacha"})
    void importedPurchaseLinkAndPriceNoteStayOnConsecutiveRows(String path) throws Exception {
        String url = "https://example.com/?pid=61024083";
        var selected = new Sake(30, "特別純米", "", "", "純米", "", 15, 0,
                "商品紹介。【購入先：商品購入ページ】" + url + "　在庫は購入時に確認。"
                + "【価格対象：300ml】公式通販の税込表示。【商品詳細】" + url,
                "", Map.of(), null, 0);
        when(discovery.discoverForGuest(null)).thenReturn(Optional.of(new SakeDiscoveryService.Discovery(selected, null)));
        String html = mvc.perform(get(path).param("draw", "11111111-1111-1111-1111-111111111111"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(html).containsOnlyOnce("href=\"" + url + "\"")
                .containsPattern("【購入先：商品購入ページ】</span><a[^>]*>詳細</a>\\s*</p>\\s*<p>\\s*"
                        + "<span>【価格対象：300ml】</span><span>公式通販の税込表示。</span>")
                .contains("在庫は購入時に確認。");
    }

    @Test void dedicatedPageHasItsOwnHeadingNavigationAndNoHomeTopics() throws Exception {
        mvc.perform(get("/gacha")).andExpect(status().isOk())
                .andExpect(content().string(containsString(">ガチャを引く</a>")))
                .andExpect(content().string(not(containsString("<h2 id=\"discovery-title\""))))
                .andExpect(content().string(containsString("class=\"nav-gacha\" href=\"/gacha\" aria-current=\"page\"")))
                .andExpect(content().string(containsString("href=\"/gacha\" aria-current=\"page\"><span>お酒ガチャ")))
                .andExpect(content().string(not(containsString("class=\"sake-card\""))))
                .andExpect(content().string(not(containsString("id=\"topics-title\""))))
                .andExpect(content().string(not(containsString("/js/home.js"))));
        mvc.perform(get("/")).andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"nav-home\" href=\"/\" aria-current=\"page\"")))
                .andExpect(content().string(containsString("href=\"/gacha\">お酒ガチャ専用ページへ")))
                .andExpect(content().string(containsString("id=\"topics-title\"")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/gacha"})
    void missingComparisonAndEmptyCatalogKeepTheirExistingGuidance(String path) throws Exception {
        when(discovery.discoverForGuest(null)).thenReturn(Optional.of(new SakeDiscoveryService.Discovery(sake(30, "一本だけ"), null)));
        mvc.perform(get(path).param("draw", "11111111-1111-1111-1111-111111111111")).andExpect(status().isOk())
                .andExpect(content().string(containsString("似ているメジャー銘柄は準備中です")))
                .andExpect(content().string(containsString("href=\"/search\">ほかの日本酒をさがす")));

        when(discovery.discoverForGuest(null)).thenReturn(Optional.empty());
        mvc.perform(get(path).param("draw", "11111111-1111-1111-1111-111111111111")).andExpect(status().isOk())
                .andExpect(content().string(containsString("日本酒の登録を準備しています")))
                .andExpect(content().string(not(containsString("class=\"sake-card\""))))
                .andExpect(content().string(not(containsString("もう一度ガチャを引く"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/gacha"})
    void redrawRunsTheExistingServiceAgainAndStaysOnTheSamePage(String path) throws Exception {
        when(discovery.discoverForGuest(null)).thenReturn(
                Optional.of(new SakeDiscoveryService.Discovery(sake(30, "最初の一本"), null))).thenReturn(
                Optional.of(new SakeDiscoveryService.Discovery(sake(31, "次の一本"), null)));
        var first = mvc.perform(get(path).param("draw", "11111111-1111-1111-1111-111111111111")).andExpect(status().isOk()).andReturn();
        String draw = (String) first.getModelAndView().getModel().get("nextDraw");
        var next = mvc.perform(get(URI.create(path + "?draw=" + draw + "#discovery")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("次の一本")))
                .andExpect(content().string(containsString("href=\"" + path + "?draw=")))
                .andReturn();
        assertThat(next.getModelAndView().getModel().get("nextDraw")).isNotEqualTo(draw);
        verify(discovery, times(2)).discoverForGuest(null);
    }

    private static Sake sake(long id, String name) {
        return new Sake(id, name, "", "", "純米", "", 15, 0, "", "", Map.of("甘口", 3), null, 0);
    }

    @Test void revisitingADrawKeepsBothCandidatesUntilAnExplicitNewDraw() throws Exception {
        var session = new MockHttpSession();
        var reference = new SakeDiscoveryService.MajorReference("比較の定番", "公式情報と取扱店を確認",
                "https://example.com/product", "https://example.com/shops", "2026-10-09");
        var first = new SakeDiscoveryService.Discovery(sake(30, "最初の一本"),
                new SakeDiscoveryService.MajorMatch(sake(1, "最初の比較"), 1, List.of("甘口"), reference));
        var second = new SakeDiscoveryService.Discovery(sake(31, "次の一本"),
                new SakeDiscoveryService.MajorMatch(sake(2, "次の比較"), 1, List.of("甘口"), reference));
        when(discovery.discoverForGuest(null)).thenReturn(Optional.of(first), Optional.of(second));
        String firstDraw = java.util.UUID.randomUUID().toString();
        var initial = mvc.perform(get("/gacha").param("draw", firstDraw).session(session)).andExpect(status().isOk()).andReturn();
        String draw = initial.getModelAndView().getModel().get("nextDraw").toString();
        mvc.perform(get("/gacha").session(session).param("draw", draw))
                .andExpect(model().attribute("discovery", second));
        mvc.perform(get("/gacha").param("draw", firstDraw).session(session)).andExpect(model().attribute("discovery", first));
        mvc.perform(get("/gacha").session(session).param("draw", draw.toUpperCase(java.util.Locale.ROOT)))
                .andExpect(model().attribute("discovery", second));
        mvc.perform(get("/gacha").session(session).param("draw", "not-a-draw"))
                .andExpect(model().attribute("awaitingDraw", true));
        verify(discovery, times(2)).discoverForGuest(null);
    }

    @Test void drawsArePerSessionAndHomeStillRedrawsOnEveryVisit() throws Exception {
        var first = new SakeDiscoveryService.Discovery(sake(30, "一本目"), null);
        var second = new SakeDiscoveryService.Discovery(sake(31, "二本目"), null);
        when(discovery.discoverForGuest(null)).thenReturn(Optional.of(first), Optional.of(second));
        mvc.perform(get("/gacha").param("draw", "11111111-1111-1111-1111-111111111111").session(new MockHttpSession())).andExpect(model().attribute("discovery", first));
        mvc.perform(get("/gacha").param("draw", "11111111-1111-1111-1111-111111111111").session(new MockHttpSession())).andExpect(model().attribute("discovery", second));
        var home = new MockHttpSession();
        mvc.perform(get("/").session(home));
        mvc.perform(get("/").session(home));
        verify(discovery, times(4)).discoverForGuest(null);
    }

    @Test void oldDrawsAreBoundedAndAnEmptyCatalogCanRecover() throws Exception {
        var session = new MockHttpSession();
        var result = new SakeDiscoveryService.Discovery(sake(30, "登録された一本"), null);
        when(discovery.discoverForGuest(null)).thenReturn(Optional.of(result));
        String first = java.util.UUID.randomUUID().toString();
        mvc.perform(get("/gacha").session(session).param("draw", first));
        for (int i = 0; i < 10; i++) mvc.perform(get("/gacha").session(session)
                .param("draw", java.util.UUID.randomUUID().toString())).andExpect(status().isOk());
        mvc.perform(get("/gacha").session(session).param("draw", first));
        verify(discovery, times(12)).discoverForGuest(null);

        when(discovery.discoverForGuest(null)).thenReturn(Optional.empty(), Optional.of(result));
        var empty = new MockHttpSession();
        mvc.perform(get("/gacha").param("draw", first).session(empty)).andExpect(model().attribute("discovery", nullValue()));
        mvc.perform(get("/gacha").param("draw", first).session(empty)).andExpect(model().attribute("discovery", result));
    }
}
