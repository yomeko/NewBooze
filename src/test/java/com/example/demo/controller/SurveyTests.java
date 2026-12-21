package com.example.demo.controller;

import com.example.demo.service.SurveyService;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SurveyTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SurveyService surveys;

    private MockHttpServletRequestBuilder answer() {
        return post("/survey").param("foundSake", "5").param("reasonAgreement", "7")
                .param("easeOfChoice", "6").param("experience", "1");
    }

    @Test void homeOffersSurveyWithMainActionsBeforeTopicsForGuestsAndMembers() throws Exception {
        for (var request : java.util.List.of(get("/"), get("/").with(user("member").roles("USER")))) {
            var html = mvc.perform(request).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(html).containsSubsequence("class=\"site-menu-links\"", "href=\"/survey\"", "</dialog>",
                    "class=\"hero\"", "class=\"actions\"", "href=\"/survey\"", "利用後アンケート", "匿名・全5問", "</section>", "TOPICS");
        }
    }

    @Test void guestCanAnswerOncePerSessionAndOnlyAdminsSeeEscapedComments() throws Exception {
        MockHttpSession session = new MockHttpSession();
        var before = surveys.report(0);
        mvc.perform(get("/survey").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("推薦理由を見ていない")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        mvc.perform(answer().session(session)).andExpect(status().isForbidden());
        mvc.perform(answer().session(session).with(csrf()).param("feedback", "  <b>使いやすい</b>  "))
                .andExpect(redirectedUrl("/survey"));
        mvc.perform(answer().session(session).with(csrf())).andExpect(redirectedUrl("/survey"));
        mvc.perform(get("/survey").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("ご回答ありがとうございました")))
                .andExpect(content().string(not(containsString("使いやすい"))));
        var report = surveys.report(0);
        assertThat(report.total()).isEqualTo(before.total() + 1);
        assertThat(report.comments().getContent().getFirst()).isEqualTo("<b>使いやすい</b>");
        int[] expected = {5, 7, 6, 1};
        for (int i = 0; i < expected.length; i++) {
            var choices = report.results().get(i).choices();
            int index = expected[i] - 1;
            assertThat(choices.get(index).count()).isEqualTo(before.results().get(i).choices().get(index).count() + 1);
            assertThat(choices.stream().mapToLong(SurveyService.Choice::count).sum()).isEqualTo(report.total());
        }

        mvc.perform(get("/admin/survey")).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/admin/survey").with(user("member").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/survey").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;b&gt;使いやすい&lt;/b&gt;")))
                .andExpect(content().string(not(containsString("<b>使いやすい</b>"))));
    }

    @Test void missingDuplicateAndInvalidChoicesDoNotCountAndCanBeCorrected() throws Exception {
        var session = new MockHttpSession();
        long total = surveys.report(0).total();
        mvc.perform(post("/survey").session(session).with(csrf())
                        .param("foundSake", "0").param("reasonAgreement", "8").param("experience", "x")
                        .param("feedback", "入力を保持"))
                .andExpect(status().isBadRequest())
                .andExpect(model().attributeHasFieldErrors("survey", "foundSake", "reasonAgreement", "easeOfChoice", "experience"))
                .andExpect(content().string(containsString("入力を保持")));
        mvc.perform(answer().session(session).with(csrf()).param("foundSake", "1"))
                .andExpect(status().isBadRequest()).andExpect(model().attributeHasFieldErrors("survey", "foundSake"));
        mvc.perform(answer().session(session).with(csrf()).param("feedback", "あ".repeat(501)))
                .andExpect(status().isBadRequest()).andExpect(model().attributeHasFieldErrors("survey", "feedback"));
        assertThat(surveys.report(0).total()).isEqualTo(total);
        String text = "あ".repeat(498) + "\r\n終";
        mvc.perform(answer().session(session).with(csrf()).param("feedback", text))
                .andExpect(redirectedUrl("/survey"));
        assertThat(surveys.report(0).comments().getContent().getFirst()).isEqualTo("あ".repeat(498) + "\n終");
    }

    @Test void signedInUsersCanOmitFeedbackAndCommentsArePagedSeparately() throws Exception {
        var before = surveys.report(0);
        mvc.perform(answer().with(user("member")).with(csrf()).param("feedback", "　 "))
                .andExpect(redirectedUrl("/survey"));
        assertThat(surveys.report(0).comments().getTotalElements()).isEqualTo(before.comments().getTotalElements());
        for (int i = 1; i <= 21; i++) {
            jdbc.update("""
                    INSERT INTO survey_responses(found_sake, reason_agreement, ease_of_choice, experience, feedback)
                    VALUES (6, 6, 1, 3, ?)
                    """, "検証用の感想" + i);
        }
        var first = surveys.report(-1);
        assertThat(first.total()).isEqualTo(before.total() + 22);
        assertThat(first.comments().getContent()).hasSize(20).startsWith("検証用の感想21").endsWith("検証用の感想2");
        assertThat(surveys.report(1).comments().getContent()).startsWith("検証用の感想1");
        assertThat(surveys.report(Integer.MAX_VALUE).comments().isLast()).isTrue();
        String html = mvc.perform(get("/admin/survey").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("/admin/survey?page=1#comments", "検証用の感想21");
    }

    @Test void separatesAnonymousResponsesAndCommentsByReceiptPeriod() throws Exception {
        var before = surveys.report(0, SurveyService.Period.BEFORE);
        var after = surveys.report(0, SurveyService.Period.AFTER);
        jdbc.update("INSERT INTO survey_responses (found_sake,reason_agreement,ease_of_choice,experience,feedback) VALUES (1,1,1,1,'以前の感想')");
        mvc.perform(answer().param("feedback", "変更後の感想").with(csrf())).andExpect(redirectedUrl("/survey"));
        assertThat(surveys.report(0, SurveyService.Period.BEFORE).total()).isEqualTo(before.total()+1);
        assertThat(surveys.report(0, SurveyService.Period.AFTER).total()).isEqualTo(after.total()+1);
        mvc.perform(get("/admin/survey?period=AFTER").with(user("admin").roles("ADMIN")))
                .andExpect(content().string(containsString("変更後の感想")))
                .andExpect(content().string(not(containsString("以前の感想"))));
        mvc.perform(get("/admin/survey?period=BEFORE").with(user("admin").roles("ADMIN")))
                .andExpect(content().string(containsString("以前の感想")))
                .andExpect(content().string(not(containsString("変更後の感想"))));
    }
}
