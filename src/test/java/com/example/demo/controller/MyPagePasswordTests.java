package com.example.demo.controller;

import com.example.demo.entity.User;
import com.example.demo.repository.*;
import com.example.demo.security.AccountSessionValidationFilter;
import com.example.demo.security.CustomUserDetails;
import com.example.demo.service.EmailVerificationService;
import jakarta.servlet.FilterChain;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 設定からの変更も登録と同じUTF-8バイト境界を使い、失敗時に保存しないことを確認する。 */
class MyPagePasswordTests {
    private final UserRepository users = mock(UserRepository.class);
    private final BCryptPasswordEncoder encoder = spy(new BCryptPasswordEncoder());
    private final EmailVerificationService verification = mock(EmailVerificationService.class);
    private final User user = new User();
    private MyPageController controller;

    @BeforeEach void setup() {
        user.setId(42L);
        user.setName("変更テスト");
        user.setEmail("password@example.com");
        user.setEmailVerified(true);
        user.setPasswordHash(new BCryptPasswordEncoder().encode("current123"));
        user.setTemporaryPassword(true);
        user.setPasswordResetHash("pending-reset-hash");
        user.setPasswordResetExpiresAt(java.time.LocalDateTime.now().plusMinutes(30));
        when(users.findById(42L)).thenReturn(Optional.of(user));
        when(users.findForProfileUpdateById(42L)).thenReturn(Optional.of(user));
        controller = new MyPageController(users, mock(UserPreferenceRepository.class), encoder,
                mock(UserProfileImageRepository.class), mock(FavoriteRepository.class), mock(SakeRepository.class), verification);
    }

    @Test void passwordChangeCannotInheritANewAdminRole() {
        var principal = new CustomUserDetails(user);
        user.setAdmin(true);
        var redirect = new RedirectAttributesModelMap();
        controller.updatePassword("current123", "newPassword123", principal, redirect);
        assertThat(redirect.getFlashAttributes()).containsKey("error");
        verify(users, never()).save(any());
    }

    @AfterEach void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("overLimitPasswords")
    void refusesOversizePasswordWithoutEncodingOrSaving(String label, String password) {
        String previousHash = user.getPasswordHash();
        var redirect = new RedirectAttributesModelMap();
        assertThat(controller.updatePassword("current123", password, new CustomUserDetails(user), redirect))
                .isEqualTo("redirect:/mypage/account#settings");
        assertThat(redirect.getFlashAttributes().get("error").toString()).contains("UTF-8で72バイト以内");
        assertThat(user.getPasswordHash()).isEqualTo(previousHash);
        assertThat(user.isTemporaryPassword()).isTrue();
        assertThat(user.getPasswordResetHash()).isEqualTo("pending-reset-hash");
        verify(encoder, never()).encode(any());
        verify(users, never()).save(any());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("allowedPasswords")
    void acceptsBoundaryPasswordAndClearsTemporaryPassword(String label, String password) {
        var redirect = new RedirectAttributesModelMap();
        assertThat(controller.updatePassword("current123", password, new CustomUserDetails(user), redirect))
                .isEqualTo("redirect:/mypage/account#settings");
        assertThat(redirect.getFlashAttributes()).containsKey("success").doesNotContainKey("error");
        assertThat(encoder.matches(password, user.getPasswordHash())).isTrue();
        assertThat(user.isTemporaryPassword()).isFalse();
        assertThat(user.getPasswordResetHash()).isNull();
        assertThat(user.getPasswordResetExpiresAt()).isNull();
        verify(users).save(user);
        assertThat(((CustomUserDetails) SecurityContextHolder.getContext().getAuthentication().getPrincipal())
                .isTemporaryPassword()).isFalse();
    }

    @Test void wrongCurrentPasswordCannotChangeStoredPassword() {
        var redirect = new RedirectAttributesModelMap();
        controller.updatePassword("wrong123", "newvalid123", new CustomUserDetails(user), redirect);
        assertThat(redirect.getFlashAttributes().get("error")).isEqualTo("現在のパスワードが違います");
        verify(encoder, never()).encode(any());
        verify(users, never()).save(any());
    }

    @Test void nameChangeDoesNotRefreshCredentialsAfterConcurrentPasswordReset() throws Exception {
        var principal = new CustomUserDetails(user);
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(authentication);
        when(verification.updateProfile(42L, "新しい表示名", user.getEmail())).thenAnswer(invocation -> {
            user.setPasswordHash("hash-after-reset");
            return false;
        });

        var request = new MockHttpServletRequest();
        var session = (MockHttpSession) request.getSession();
        controller.updateProfile("新しい表示名", user.getEmail(), principal, new RedirectAttributesModelMap(), request);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(authentication);

        var nextRequest = new MockHttpServletRequest("GET", "/mypage");
        nextRequest.setServletPath("/mypage");
        nextRequest.setSession(session);
        var response = new MockHttpServletResponse();
        var chain = mock(FilterChain.class);
        new AccountSessionValidationFilter(users, encoder).doFilter(nextRequest, response, chain);

        assertThat(response.getRedirectedUrl()).isEqualTo("/login?sessionExpired");
        assertThat(session.isInvalid()).isTrue();
        verifyNoInteractions(chain);
    }

    static Stream<Arguments> overLimitPasswords() { return AuthControllerTests.overLimitPasswords(); }
    static Stream<Arguments> allowedPasswords() { return AuthControllerTests.allowedPasswords(); }
}
