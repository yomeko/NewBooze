package com.example.demo.security;

import com.yubico.webauthn.*;
import com.yubico.webauthn.data.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.security.SecureRandom;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.web.bind.annotation.*;

/** 登録と照合を別の単発チャレンジに分ける。署名・RP ID・オリジンの検証はYubicoに委ねる。 */
@RestController
public class PasskeyController {
    private final RelyingParty rp;
    private final MemberCredentials credentials;
    private final PasswordEncoder encoder;
    private final SecurityEvents events;
    private final SecureRandom random = new SecureRandom();
    private static final String REGISTER = "passkey.register", LOGIN = "passkey.login";

    public PasskeyController(MemberCredentials credentials, PasswordEncoder encoder, SecurityEvents events,
                             @Value("${app.base-url}") String baseUrl) {
        this.credentials = credentials;
        this.encoder = encoder;
        this.events = events;
        URI base = URI.create(baseUrl);
        if (base.getHost() == null || base.getUserInfo() != null || !("https".equals(base.getScheme())
                || ("http".equals(base.getScheme()) && "localhost".equals(base.getHost())))) {
            throw new IllegalArgumentException("パスキーの利用にはHTTPSまたはhttp://localhostが必要です");
        }
        rp = RelyingParty.builder().identity(RelyingPartyIdentity.builder().id(base.getHost()).name("一升の出会い").build())
                .credentialRepository(credentials).origins(Set.of(base.getScheme() + "://" + base.getRawAuthority())).build();
    }

    private record Challenge(Object options, Long owner, long expiresAt, AtomicBoolean used) {
        Challenge(Object options, Long owner) { this(options, owner, System.currentTimeMillis() + 120000, new AtomicBoolean()); }
    }

    private Object take(HttpSession session, String name, Long user) {
        var item = session.getAttribute(name);
        session.removeAttribute(name);
        if (!(item instanceof Challenge challenge) || !java.util.Objects.equals(challenge.owner(), user)
                || System.currentTimeMillis() >= challenge.expiresAt() || !challenge.used().compareAndSet(false, true)) {
            throw new IllegalArgumentException();
        }
        return challenge.options();
    }

    private void requireMember(CustomUserDetails user, String password) {
        if (user == null || !user.isEnabled() || user.isTemporaryPassword()
                || user.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"))
                || !encoder.matches(password, user.getPassword())) throw new IllegalArgumentException();
    }

    @PostMapping(value="/mypage/passkeys/options", produces="application/json")
    public String start(@AuthenticationPrincipal CustomUserDetails user, @RequestParam String password,
                        HttpSession session) throws Exception {
        requireMember(user, password);
        byte[] handle = new byte[32];
        random.nextBytes(handle);
        String id = user.getUserId().toString();
        var identity = UserIdentity.builder().name(id).displayName(user.getName())
                .id(credentials.getUserHandleForUsername(id).orElse(new ByteArray(handle))).build();
        var options = rp.startRegistration(StartRegistrationOptions.builder().user(identity)
                .authenticatorSelection(AuthenticatorSelectionCriteria.builder()
                        .residentKey(ResidentKeyRequirement.REQUIRED).userVerification(UserVerificationRequirement.REQUIRED)
                        .build()).timeout(120000).build());
        session.setAttribute(REGISTER, new Challenge(options, user.getUserId()));
        return options.toCredentialsCreateJson();
    }

    @PostMapping("/mypage/passkeys/register")
    public ResponseEntity<Void> register(@AuthenticationPrincipal CustomUserDetails user, @RequestParam String credential,
                                          @RequestParam String password, HttpSession session) throws Exception {
        requireMember(user, password);
        var options = (PublicKeyCredentialCreationOptions) take(session, REGISTER, user.getUserId());
        if (credential.length() > 65536) throw new IllegalArgumentException();
        var result = rp.finishRegistration(FinishRegistrationOptions.builder().request(options)
                .response(PublicKeyCredential.parseRegistrationResponseJson(credential)).build());
        if (!result.isUserVerified()) throw new IllegalArgumentException();
        credentials.replace(user, options.getUser().getId(), result);
        SecurityEvents.LOG.info("event=PASSKEY_REGISTER actor={}", user.getUserId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/mypage/passkeys/remove")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal CustomUserDetails user,
                                        @RequestParam String password, HttpSession session) {
        requireMember(user, password);
        session.removeAttribute(REGISTER);
        credentials.remove(user);
        SecurityEvents.LOG.info("event=PASSKEY_REMOVE actor={}", user.getUserId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value="/passkeys/options", produces="application/json")
    public String options(HttpSession session, @AuthenticationPrincipal CustomUserDetails current) throws Exception {
        if (current != null) throw new IllegalArgumentException();
        var options = rp.startAssertion(StartAssertionOptions.builder().userVerification(UserVerificationRequirement.REQUIRED)
                .timeout(120000).build());
        session.setAttribute(LOGIN, new Challenge(options, null));
        return options.toCredentialsGetJson();
    }

    @PostMapping("/passkeys/login")
    public ResponseEntity<Void> login(@RequestParam String credential, @AuthenticationPrincipal CustomUserDetails current,
                                       HttpServletRequest request, HttpServletResponse response) throws Exception {
        if (current != null || credential.length() > 65536) throw new IllegalArgumentException();
        var options = (AssertionRequest) take(request.getSession(), LOGIN, null);
        var result = rp.finishAssertion(FinishAssertionOptions.builder().request(options)
                .response(PublicKeyCredential.parseAssertionResponseJson(credential)).build());
        if (!result.isSuccess() || !result.isUserVerified() || !result.isSignatureCounterValid()) throw new IllegalArgumentException();
        var user = credentials.confirm(result);
        request.getSession().invalidate();
        request.getSession(true);
        new HttpSessionCsrfTokenRepository().saveToken(null, request, response);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
        SecurityContextHolder.setContext(context);
        new HttpSessionSecurityContextRepository().saveContext(context, request, response);
        events.login(user);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Void> failure(HttpServletRequest request) {
        events.failed(request.getRemoteAddr(), null);
        return ResponseEntity.badRequest().build();
    }
}
