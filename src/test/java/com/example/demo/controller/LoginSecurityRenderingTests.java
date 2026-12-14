package com.example.demo.controller;

import com.example.demo.repository.UserRepository;
import com.example.demo.service.EmailVerificationService;
import com.example.demo.service.GuestService;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LoginSecurityRenderingTests {
    @ParameterizedTest @ValueSource(booleans={false,true})
    void adminCodeIsPresentAndPasskeysRequireSupport(boolean enabled) throws Exception {
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        var engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.addDialect(new SpringSecurityDialect());
        var views = new ThymeleafViewResolver();
        views.setTemplateEngine(engine);
        views.setCharacterEncoding("UTF-8");
        var mvc = MockMvcBuilders.standaloneSetup(new AuthController(mock(UserRepository.class),
                mock(EmailVerificationService.class), mock(GuestService.class))).setViewResolvers(views).build();
        var request = get("/login");
        if (enabled) request.flashAttr("passkeysEnabled", true);
        String html = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("name=\"adminCode\"", "autocomplete=\"one-time-code\"");
        assertThat(html.contains("/js/passkeys.js")).isEqualTo(enabled);
        assertThat(html.contains("パスキーでログイン")).isEqualTo(enabled);
    }
}
