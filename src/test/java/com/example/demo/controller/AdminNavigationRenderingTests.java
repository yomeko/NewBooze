package com.example.demo.controller;

import com.example.demo.entity.User;
import com.example.demo.repository.*;
import com.example.demo.service.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** DBの内容に依存せず、実際の各管理画面でメニューと操作先を検証する。 */
class AdminNavigationRenderingTests {
    private final UserRepository users = mock(UserRepository.class);
    private final DrinkPostService posts = mock(DrinkPostService.class);
    private final GuestService guests = mock(GuestService.class);
    private final AnalyticsService analytics = mock(AnalyticsService.class);
    private final PairingService pairings = mock(PairingService.class);
    private MockMvc mvc;

    @BeforeEach void setup() {
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        var engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.addDialect(new SpringSecurityDialect());
        var views = new ThymeleafViewResolver();
        views.setTemplateEngine(engine);
        views.setCharacterEncoding(StandardCharsets.UTF_8.name());
        var admin = new AdminController(users, mock(SakeRepository.class), mock(SakeTypeRepository.class),
                mock(SakeImageService.class), mock(SakePageService.class), mock(BreweryRepository.class),
                mock(TagRepository.class), mock(SakeTagRepository.class));
        mvc = MockMvcBuilders.standaloneSetup(admin, new AdminAnalyticsController(analytics),
                new AdminPairingController(pairings), new AdminPostReportController(posts),
                new GuestFunnelController(guests), new SakeCollectionController(mock(SakeCatalogService.class),
                        mock(SakeCollectionService.class), pairings)).setViewResolvers(views).build();
        when(analytics.dashboard()).thenReturn(new AnalyticsService.Dashboard(0, 0, 0, List.of(), List.of(), List.of()));
        when(users.findByNameContainingIgnoreCase(eq(""), any())).thenReturn(Page.empty());
        when(posts.reportQueue(0)).thenReturn(Page.empty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/admin", "/admin/sake/new", "/admin/pairings/new", "/admin/users", "/admin/post-reports", "/admin/guest-funnel"})
    void showsAllManagementLinksAndMarksOnlyTheCurrentPage(String path) throws Exception {
        String html = render(path);
        assertThat(html).containsOnlyOnce("class=\"admin-nav\"").containsOnlyOnce("href=\"/css/admin.css\"");
        String menu = html.substring(html.indexOf("class=\"admin-nav\"")).split("</nav>", 2)[0];
        assertThat(menu).containsSubsequence("href=\"/admin\"", "href=\"/admin/sake/new\"", "href=\"/admin/pairings/new\"", "href=\"/admin/users\"",
                "href=\"/admin/post-reports\"", "href=\"/admin/guest-funnel\"")
                .containsOnlyOnce("aria-current=\"page\"")
                .containsPattern("<a(?=[^>]*href=\"" + path + "\")(?=[^>]*aria-current=\"page\")[^>]*>");
    }

    @Test void failureKeepsPairingInputAndExistingGuides() throws Exception {
        doThrow(new DataAccessResourceFailureException("unavailable")).when(pairings).register(any());
        String html = mvc.perform(post("/admin/pairings/new").param("category", "SNACK")
                .param("name", "テスト料理").param("description", "紹介文の再表示"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("登録を確認できませんでした", "テスト料理", "紹介文の再表示");
        when(pairings.items()).thenThrow(new DataAccessResourceFailureException("unavailable"));
        assertThat(render("/pairings")).contains("追加のおつまみ・酒器を取得できませんでした", "銘柄ごとの料理例", "酒器を選ぶ");
    }

    @Test void showsEmptyListsAndInvalidDateRange() throws Exception {
        assertThat(render("/admin/users")).contains("該当するユーザーがいません。");
        assertThat(render("/admin/post-reports")).contains("対応待ちの通報はありません。");
        assertThat(render("/admin/guest-funnel")).contains("この期間に集計対象となる利用はまだありません。");
        assertThat(render("/admin/guest-funnel?from=2026-12-10&to=2026-12-01"))
                .contains("終了日は開始日以降の日付を選んでください。").doesNotContain("対象期間の本登録率");
    }

    @Test void retainsSearchAndReportActionsAndRendersGuestRate() throws Exception {
        var user = new User();
        user.setId(1L);
        user.setName("admin");
        user.setAdmin(true);
        when(users.findByNameContainingIgnoreCase(eq("ad"), any()))
                .thenReturn(new PageImpl<>(List.of(user), PageRequest.of(0, 30), 31));
        assertThat(render("/admin/users?keyword=ad")).contains("admin</td>", "管理者", "keyword=ad&amp;page=1");
        var report = new DrinkPostService.ReportView(8L, "その他", LocalDateTime.of(2026, 12, 1, 10, 30),
                "テスト銘柄", "感想", "投稿者名");
        when(posts.reportQueue(0)).thenReturn(new PageImpl<>(List.of(report)));
        assertThat(render("/admin/post-reports")).contains("action=\"/admin/post-reports/8/dismiss\"",
                "action=\"/admin/post-reports/8/delete-post\"", "2026/12/01 10:30");
        when(guests.funnel()).thenReturn(List.of(new GuestService.FunnelDay(LocalDate.of(2026, 12, 1), 4, 3, 2, 1, 1)));
        assertThat(render("/admin/guest-funnel")).contains("25.0%", "2026-12-01");
    }

    private String render(String path) throws Exception {
        return mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }
}
