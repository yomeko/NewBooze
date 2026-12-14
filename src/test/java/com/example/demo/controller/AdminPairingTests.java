package com.example.demo.controller;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 実際の認可・DB・会員向けHTMLを通し、保存したデータはテスト終了時に取り消す。 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminPairingTests {
    private static final String PATH = "/admin/pairings/new";
    private final String name = "掲載テスト" + UUID.randomUUID();
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test void onlyAdminsWithCsrfCanRegister() throws Exception {
        mvc.perform(get(PATH)).andExpect(redirectedUrl("/login"));
        mvc.perform(get(PATH).with(user("reader"))).andExpect(status().isForbidden());
        mvc.perform(post(PATH).with(user("reader")).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(PATH).with(user("editor").roles("ADMIN"))).andExpect(status().isForbidden());
        String html = mvc.perform(get(PATH).with(user("editor").roles("ADMIN"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("name=\"_csrf\"", "登録して掲載する");
    }

    @Test void publishesInTheRightSectionsAndKeepsExistingGuides() throws Exception {
        mvc.perform(submit("SNACK", " " + name + " ", "<b>おつまみ</b>", ""))
                .andExpect(redirectedUrl(PATH)).andExpect(flash().attributeExists("registeredId"))
                .andExpect(flash().attribute("registeredCategory", "SNACK"));
        var result = mvc.perform(submit("VESSEL", name, "酒器の紹介", "https://example.org/cup"))
                .andExpect(redirectedUrl(PATH)).andReturn();
        String success = mvc.perform(get(PATH).with(user("editor").roles("ADMIN")).flashAttrs(result.getFlashMap()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(success).contains("登録しました", "href=\"/pairings#pairings-cups\"");
        String html = mvc.perform(get("/pairings").with(user("reader"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).containsSubsequence("おつまみを選ぶ", name, "&lt;b&gt;おつまみ&lt;/b&gt;", "銘柄ごとの料理例",
                "酒器を選ぶ", name, "酒器の紹介", "href=\"https://example.org/cup\"", "メーカーの酒器を見る")
                .doesNotContain("<b>おつまみ</b>");
        assertThat(jdbc.queryForObject("SELECT reference_url FROM pairing_items WHERE category='SNACK' AND name=?",
                String.class, name)).isNull();
    }

    @Test void rejectsInvalidFieldsAndDuplicateWithinSameCategory() throws Exception {
        int count = countItems();
        mvc.perform(submit("OTHER", "　", "", ""))
                .andExpect(model().attributeHasFieldErrors("pairingForm", "category", "name", "description"));
        mvc.perform(submit("SNACK", "銘".repeat(101), "味".repeat(501), "x".repeat(1001)))
                .andExpect(model().attributeHasFieldErrors("pairingForm", "name", "description", "referenceUrl"));
        for (String url : new String[]{"javascript:alert(1)", "http://example.org", "https://user@example.org"}) {
            mvc.perform(submit("SNACK", name, "紹介", url))
                    .andExpect(model().attributeHasFieldErrors("pairingForm", "referenceUrl"));
        }
        assertThat(countItems()).isEqualTo(count);
        mvc.perform(submit("SNACK", name, "紹介", "")).andExpect(redirectedUrl(PATH));
        mvc.perform(submit("SNACK", name, "別の紹介", ""))
                .andExpect(model().attributeHasFieldErrors("pairingForm", "name"));
        assertThat(countItems()).isEqualTo(count + 1);
    }

    private int countItems() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM pairing_items", Integer.class);
    }

    private MockHttpServletRequestBuilder submit(String category, String title, String description, String url) {
        return post(PATH).with(user("editor").roles("ADMIN")).with(csrf())
                .param("category", category).param("name", title).param("description", description).param("referenceUrl", url);
    }
}
