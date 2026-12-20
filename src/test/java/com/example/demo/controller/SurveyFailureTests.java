package com.example.demo.controller;

import com.example.demo.service.SurveyService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class SurveyFailureTests {
    @Autowired MockMvc mvc;
    @MockitoBean SurveyService surveys;

    @Test void failedSaveKeepsFormAndAllowsRetry() throws Exception {
        var session = new MockHttpSession();
        doThrow(new DataAccessResourceFailureException("private details")).doNothing().when(surveys).submit(any());
        var request = post("/survey").session(session).with(csrf())
                .param("foundSake", "1").param("reasonAgreement", "2")
                .param("easeOfChoice", "3").param("experience", "2").param("feedback", "再試行");
        mvc.perform(request).andExpect(status().isServiceUnavailable())
                .andExpect(content().string(containsString("回答を保存できませんでした")))
                .andExpect(content().string(containsString("再試行")))
                .andExpect(content().string(not(containsString("private details"))));
        mvc.perform(request).andExpect(redirectedUrl("/survey"));
        verify(surveys, times(2)).submit(any());
    }

    @Test void unavailableReportIsNotPresentedAsZeroResponses() throws Exception {
        when(surveys.report(0)).thenThrow(new DataAccessResourceFailureException("private details"));
        mvc.perform(get("/admin/survey").with(user("admin").roles("ADMIN")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string(containsString("回答を取得できませんでした")))
                .andExpect(content().string(not(containsString("まだ回答はありません"))))
                .andExpect(content().string(not(containsString("private details"))));
    }
}
