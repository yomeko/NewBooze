package com.example.demo.controller;

import com.example.demo.entity.User;
import com.example.demo.repository.MemberSearchInterestRepository;
import com.example.demo.repository.TagRepository;
import com.example.demo.repository.UserRepository;
import com.example.demo.security.AuthenticationRateLimiter;
import com.example.demo.security.CustomUserDetails;
import com.example.demo.service.GuestAccess;
import com.example.demo.service.GuestService;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SearchTrackingIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired TagRepository tags;
    @Autowired MemberSearchInterestRepository interests;
    @Autowired GuestService guests;
    @Autowired AuthenticationRateLimiter limiter;

    @Test void updatesOneTagDateFromSecuredSearchAndUsesItOnlyForRecommendedSort() throws Exception {
        var account = new User();
        account.setName("検索の検証");
        account.setEmail(UUID.randomUUID() + "@example.invalid");
        account.setPasswordHash("{noop}unused-test-password");
        var member = new CustomUserDetails(users.saveAndFlush(account));
        long userId = member.getUserId();
        long tagId = tags.findByName("甘口").orElseThrow().getId();
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Tokyo"));

        mvc.perform(post("/search").with(user(member)).param("taste", "甘口"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/search").with(user(member)).param("taste", "甘口"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("最近検索した「甘口」"))));
        assertThat(interests.recent(userId, today)).isEmpty();

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/search").with(user(member)).with(csrf()).param("taste", "甘口"))
                    .andExpect(cookie().doesNotExist(GuestAccess.COOKIE_NAME))
                    .andExpect(status().isSeeOther());
        }
        interests.record(userId, tagId, today.minusDays(1));
        assertThat(interests.recent(userId, today)).containsOnlyKeys(tagId);
        mvc.perform(get("/search").with(user(member)).param("taste", "甘口"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("最近検索した「甘口」")));
        mvc.perform(get("/search").with(user(member)).param("taste", "甘口").param("sort", "priceAsc"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("おすすめした理由"))));
    }

    @Test void startsWithTheFirstTagAndReusesOneCookieForLaterSaves() throws Exception {
        var first = mvc.perform(post("/search").secure(true).with(csrf()).param("keyword", "#甘口"))
                .andExpect(status().isSeeOther())
                .andExpect(cookie().maxAge(GuestAccess.COOKIE_NAME, 30 * 24 * 3600))
                .andExpect(cookie().httpOnly(GuestAccess.COOKIE_NAME, true))
                .andExpect(cookie().secure(GuestAccess.COOKIE_NAME, true))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=Lax")))
                .andReturn().getResponse().getCookie(GuestAccess.COOKIE_NAME);
        assertThat(guests.searchSignals(first.getValue()).recentTags())
                .containsOnlyKeys(tags.findByName("甘口").orElseThrow().getId());
        mvc.perform(post("/guest/sake/1/favorite").cookie(first).with(csrf()).param("selected", "true"))
                .andExpect(redirectedUrl("/sake/1#favorite"))
                .andExpect(cookie().doesNotExist(GuestAccess.COOKIE_NAME));
        assertThat(guests.isFavorite(first.getValue(), 1L)).isTrue();
        mvc.perform(post("/search").cookie(first).with(csrf()).param("taste", "辛口"))
                .andExpect(status().isSeeOther()).andExpect(cookie().doesNotExist(GuestAccess.COOKIE_NAME));
        assertThat(guests.searchSignals(first.getValue()).recentTags()).hasSize(2);
    }

    @Test void plainBrowsingUntaggedSearchAndInvalidRequestsDoNotCreateGuests() throws Exception {
        for (String path : java.util.List.of("/", "/search?taste=甘口", "/guest", "/diagnosis", "/sake/1", "/survey")) {
            mvc.perform(get(path)).andExpect(status().isOk()).andExpect(cookie().doesNotExist(GuestAccess.COOKIE_NAME));
        }
        mvc.perform(post("/search").param("taste", "甘口"))
                .andExpect(status().isForbidden()).andExpect(cookie().doesNotExist(GuestAccess.COOKIE_NAME));
        for (var request : java.util.List.of(post("/search").param("keyword", "銘柄名"),
                post("/search").param("taste", "未知"), post("/search").param("taste", "甘口").header("Purpose", "prefetch"),
                post("/search").param("taste", "甘口").header("User-Agent", "ExampleBot"))) {
            mvc.perform(request.with(csrf())).andExpect(status().isSeeOther())
                    .andExpect(cookie().doesNotExist(GuestAccess.COOKIE_NAME));
        }
    }

    @Test void automaticCreationSharesTheLimitWithManualSavesButExistingRecordsStillWork() throws Exception {
        String client = "192.0.2.72";
        for (int i = 0; i < 9; i++) {
            assertThat(limiter.check("/diagnosis/save-guest", client, null).allowed()).isTrue();
        }
        var fresh = mvc.perform(post("/search").with(csrf()).param("taste", "甘口")
                        .with(request -> { request.setRemoteAddr(client); return request; }))
                .andExpect(status().isSeeOther()).andReturn().getResponse().getCookie(GuestAccess.COOKIE_NAME);
        assertThat(fresh).isNotNull();
        mvc.perform(post("/guest/sake/1/favorite").with(csrf()).param("selected", "true")
                        .cookie(new Cookie(GuestAccess.COOKIE_NAME, "x".repeat(43)))
                        .with(request -> { request.setRemoteAddr(client); return request; }))
                .andExpect(cookie().doesNotExist(GuestAccess.COOKIE_NAME))
                .andExpect(flash().attributeExists("error"));
        mvc.perform(post("/guest/sake/1/favorite").with(csrf()).param("selected", "true").cookie(fresh)
                        .with(request -> { request.setRemoteAddr(client); return request; }))
                .andExpect(cookie().doesNotExist(GuestAccess.COOKIE_NAME));
        assertThat(guests.isFavorite(fresh.getValue(), 1L)).isTrue();
    }

    @Test void searchUsesOnlyTheGuestCookieThatRecordedTheTag() throws Exception {
        String token = guests.start(null, false);
        long tagId = tags.findByName("甘口").orElseThrow().getId();
        var guest = new Cookie(GuestAccess.COOKIE_NAME, token);
        var other = new Cookie(GuestAccess.COOKIE_NAME, guests.start(null, false));

        mvc.perform(post("/search").cookie(guest).param("taste", "甘口")).andExpect(status().isForbidden());
        assertThat(guests.searchSignals(token).recentTags()).isEmpty();
        mvc.perform(post("/search").cookie(guest).with(csrf()).param("taste", "甘口"))
                .andExpect(status().isSeeOther());
        assertThat(guests.searchSignals(token).recentTags()).containsOnlyKeys(tagId);

        mvc.perform(get("/search").cookie(guest).param("taste", "甘口"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("最近検索した「甘口」")));
        mvc.perform(get("/search").cookie(other).param("taste", "甘口"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("おすすめした理由"))));
    }
}
