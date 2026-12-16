package com.example.demo.service;

import com.example.demo.dto.SignupForm;
import com.example.demo.entity.User;
import com.example.demo.repository.UserRepository;
import com.example.demo.security.CustomUserDetails;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class EmailVerificationTests {
    private final Clock clock = Clock.fixed(Instant.parse("2026-10-19T00:00:00Z"), ZoneOffset.UTC);
    private UserRepository users;
    private GuestService guests;
    private JavaMailSender mail;
    private EmailVerificationService service;
    private User pending;

    @BeforeEach void setup() {
        users = mock(UserRepository.class);
        guests = mock(GuestService.class);
        mail = mock(JavaMailSender.class);
        service = new EmailVerificationService(users, guests, new BCryptPasswordEncoder(), mail,
                "sender@example.com", "https://example.com", clock);
        pending = new User();
        pending.setId(1L);
        pending.setEmail("pending@example.test");
        pending.setName("テスト");
        pending.setEmailVerified(false);
    }

    @Test void signupBlocksLoginAndSendsHashedToken() throws Exception {
        SignupForm form = new SignupForm();
        form.setEmail(pending.getEmail());
        service.register(form);
        var user = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(user.capture());
        User registered = user.getValue();
        assertThat(new CustomUserDetails(registered).isEnabled()).isFalse();
        assertThat(registered.getPasswordHash()).startsWith("$2");
        assertThat(registered.getName()).isEqualTo("登録手続き中");
        var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        assertThat(message.getValue().getTo()).containsExactly(pending.getEmail());
        String token = message.getValue().getText().split("token=")[1].split("\n")[0];
        assertThat(token).matches("signup_[A-Za-z0-9_-]{43}");
        assertThat(registered.getEmailVerificationHash()).isEqualTo(signupHash(token));
        assertThat(registered.getEmailVerificationExpiresAt()).isAfter(LocalDateTime.now(clock).plusHours(23));
    }

    @Test void addressChangeHashesTheWholePrefixedTokenAndReplacesOnlyTheFirstDigit() throws Exception {
        when(users.findForProfileUpdateById(pending.getId())).thenReturn(Optional.of(pending));
        service.updateProfile(pending.getId(), pending.getName(), "new@example.test");
        var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        String token = message.getValue().getText().split("token=")[1].split("\n")[0];
        assertThat(token).matches("change_[A-Za-z0-9_-]{43}");
        assertThat(pending.getEmailVerificationHash()).isEqualTo("g" + digest(token).substring(1));
    }

    // 変更前の保存値を固定し、発行側と照合側が同時に変わっても互換性の破損を検出する。
    @ParameterizedTest
    @CsvSource({
            "'', 0f007385b6f9d4b7eeb2748605afe1a984a0a3bfa3f014d09e2a784ce9e5cd1a",
            "change_, g6ea1c6b81b896fea74b44a062d08c350ab29d5c913ef56d056ea1b7b1bc6c57"
    })
    void existingLinksRequireTheCurrentPasswordAndWorkOnlyOnce(String prefix, String storedHash) {
        String token = prefix + "A".repeat(43);
        String passwordHash = new BCryptPasswordEncoder(4).encode("current-password");
        pending.setPasswordHash(passwordHash);
        pending.setEmailVerificationHash(storedHash);
        pending.setEmailVerificationExpiresAt(LocalDateTime.now(clock).plusMinutes(1));
        when(users.findByEmailVerificationHash(storedHash)).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> service.verify(token, "", "wrong-password", ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.verify(token, "", "current-password", "")).isTrue();
        assertThat(pending.getPasswordHash()).isEqualTo(passwordHash);
        assertThat(pending.getEmailVerificationHash()).isNull();
        assertThat(service.verify(token, "", "current-password", "")).isFalse();
    }

    @Test void confirmationIsSingleUseAndEnablesLogin() throws Exception {
        String token = "signup_" + "A".repeat(43);
        pending.setEmailVerificationHash(signupHash(token));
        pending.setEmailVerificationExpiresAt(LocalDateTime.now(clock).plusHours(1));
        when(users.findByEmailVerificationHash(signupHash(token))).thenReturn(Optional.of(pending));
        assertThat(service.verify(token, "テスト", "test-password", "test-password")).isTrue();
        assertThat(new CustomUserDetails(pending).isEnabled()).isTrue();
        assertThat(pending.getEmailVerificationHash()).isNull();
        assertThat(service.verify(token, "テスト", "test-password", "test-password")).isFalse();
    }

    @Test void expiredOrMalformedTokensNeverEnableLogin() throws Exception {
        String token = "signup_" + "B".repeat(43);
        pending.setEmailVerificationHash(signupHash(token));
        pending.setEmailVerificationExpiresAt(LocalDateTime.now(clock).minusSeconds(1));
        when(users.findByEmailVerificationHash(signupHash(token))).thenReturn(Optional.of(pending));
        assertThat(service.verify(token, "テスト", "test-password", "test-password")).isFalse();
        assertThat(service.verify("bad", "テスト", "test-password", "test-password")).isFalse();
        assertThat(service.verify(null, "テスト", "test-password", "test-password")).isFalse();
        assertThat(new CustomUserDetails(pending).isEnabled()).isFalse();
    }

    @Test void resendRotatesTokenAndLimitsRepeatedSending() {
        pending.setEmailVerificationHash("previous");
        when(users.findForVerificationByEmail(pending.getEmail())).thenReturn(Optional.of(pending));
        service.resend(pending.getEmail());
        assertThat(pending.getEmailVerificationHash()).isNotEqualTo("previous");
        service.resend(pending.getEmail());
        verify(mail, times(1)).send(any(SimpleMailMessage.class));
    }

    @Test void resendIsBlockedAt59SecondsAndAllowedAtExactly60Seconds() {
        LocalDateTime now = LocalDateTime.now(clock);
        pending.setEmailVerificationHash("previous");
        pending.setEmailVerificationSentAt(now.minusSeconds(59));
        when(users.findForVerificationByEmail(pending.getEmail())).thenReturn(Optional.of(pending));

        service.resend(pending.getEmail());

        verifyNoInteractions(mail);
        verify(users, never()).saveAndFlush(any(User.class));
        assertThat(pending.getEmailVerificationHash()).isEqualTo("previous");
        assertThat(pending.getEmailVerificationSentAt()).isEqualTo(now.minusSeconds(59));

        pending.setEmailVerificationSentAt(now.minusSeconds(60));
        service.resend(pending.getEmail());

        verify(mail).send(any(SimpleMailMessage.class));
        verify(users).saveAndFlush(pending);
        assertThat(pending.getEmailVerificationHash()).isNotEqualTo("previous");
        assertThat(pending.getEmailVerificationSentAt()).isEqualTo(now);
        assertThat(pending.getEmailVerificationExpiresAt()).isEqualTo(now.plusHours(24));
    }

    @Test void resendInvalidatesThePreviousTokenAndOnlyTheNewTokenEnablesLogin() throws Exception {
        String previousToken = "signup_" + "C".repeat(43);
        pending.setEmailVerificationHash(signupHash(previousToken));
        pending.setEmailVerificationExpiresAt(LocalDateTime.now(clock).plusHours(1));
        when(users.findForVerificationByEmail(pending.getEmail())).thenReturn(Optional.of(pending));
        when(users.findByEmailVerificationHash(anyString())).thenAnswer(invocation ->
                invocation.getArgument(0).equals(pending.getEmailVerificationHash())
                        ? Optional.of(pending) : Optional.empty());

        service.resend(pending.getEmail());
        var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        String newToken = message.getValue().getText().split("token=")[1].split("\n")[0];

        assertThat(newToken).isNotEqualTo(previousToken);
        assertThat(service.verify(previousToken, "テスト", "test-password", "test-password")).isFalse();
        assertThat(new CustomUserDetails(pending).isEnabled()).isFalse();
        assertThat(service.verify(newToken, "テスト", "test-password", "test-password")).isTrue();
        assertThat(new CustomUserDetails(pending).isEnabled()).isTrue();
        assertThat(service.verify(newToken, "テスト", "test-password", "test-password")).isFalse();
    }

    @Test void aTokenExpiresAtExactly24HoursAfterSending() {
        SignupForm form = new SignupForm();
        form.setEmail(pending.getEmail());
        service.register(form);
        var user = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(user.capture());
        User registered = user.getValue();
        var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        String token = message.getValue().getText().split("token=")[1].split("\n")[0];
        when(users.findByEmailVerificationHash(registered.getEmailVerificationHash()))
                .thenReturn(Optional.of(registered));
        EmailVerificationService atExpiry = new EmailVerificationService(users, guests, new BCryptPasswordEncoder(),
                mail, "sender@example.com", "https://example.com", Clock.offset(clock, Duration.ofHours(24)));

        assertThat(registered.getEmailVerificationExpiresAt())
                .isEqualTo(LocalDateTime.now(clock).plusHours(24));
        assertThat(atExpiry.verify(token, "テスト", "test-password", "test-password")).isFalse();
        assertThat(new CustomUserDetails(registered).isEnabled()).isFalse();
        assertThat(registered.getEmailVerificationHash()).isNotNull();
        verify(users, never()).save(any(User.class));
    }

    @Test void verifiedAndUnknownAccountsReceiveNoResend() {
        pending.setEmailVerified(true);
        when(users.findForVerificationByEmail(pending.getEmail())).thenReturn(Optional.of(pending));
        service.resend(pending.getEmail());
        service.resend("unknown@example.test");
        verifyNoInteractions(mail);
        verify(users, never()).saveAndFlush(any(User.class));
    }

    private String signupHash(String token) throws Exception {
        return "h" + digest(token).substring(1);
    }

    private String digest(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8)));
    }
}
