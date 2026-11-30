package com.example.demo.controller;

import com.example.demo.entity.User;
import com.example.demo.repository.MemberSearchInterestRepository;
import com.example.demo.repository.TagRepository;
import com.example.demo.repository.UserRepository;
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
