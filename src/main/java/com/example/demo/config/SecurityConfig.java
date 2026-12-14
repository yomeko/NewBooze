package com.example.demo.config;

import java.nio.file.Path;
import java.time.Clock;
import com.example.demo.security.AdminAudit;
import com.example.demo.security.AdminTotp;
import com.example.demo.security.SecurityEvents;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import com.example.demo.security.CustomUserDetails;
import com.example.demo.security.AuthenticationRateLimiter;
import com.example.demo.security.AuthenticationRateLimitFilter;
import com.example.demo.security.AccountSessionValidationFilter;
import com.example.demo.repository.UserRepository;
import com.example.demo.validation.Utf8InputLength;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.savedrequest.DefaultSavedRequest;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;

/**
 * どのページを誰が使えるか、ログイン・ログアウトをどう処理するかを決める。
 * Spring Securityは、この設定に従って画面処理より先にログイン状態や権限を確認する。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig implements WebMvcConfigurer {
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AdminAudit()).addPathPatterns("/admin", "/admin/**");
    }

    @Bean
    AdminTotp adminTotp(@Value("${app.admin.totp-dir:./.admin-totp}") String directory) {
        return new AdminTotp(Path.of(directory), Clock.systemUTC());
    }

    @Bean
    SecurityEvents securityEvents(ObjectProvider<JavaMailSender> mail, @Value("${app.mail.from:}") String from,
            @Value("${app.security.alert-to:}") String recipient) {
        return new SecurityEvents(Clock.systemUTC(), mail.getIfAvailable(), from, recipient);
    }

    // コードをログやログイン後のセッションに残さない。
    private static final class LoginCode implements org.springframework.security.core.CredentialsContainer {
        private String value;
        LoginCode(String value) { this.value = value; }
        @Override public void eraseCredentials() { value = null; }
    }


    private static final List<String> MEMBER_RETURN_PAGES = List.of(
            "/posts", "/ranking", "/pairings", "/goods", "/mypage", "/mypage/account", "/mypage/diagnosis-history");
    private static final Pattern SAKE_ACTION_RETURN_PATH =
            Pattern.compile("/mypage/sake/[1-9][0-9]{0,18}/(?:favorite|review)");

    /**
     * パスワードをBCryptでハッシュ化し、ログイン時に照合する道具を用意する。
     * ハッシュ化は、元の文字列をそのまま保存せず、照合用の値へ変換する処理。
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder() {
            @Override
            protected boolean matchesNonNull(String rawPassword, String encodedPassword) {
                // BCryptが末尾を無視して同じパスワードと判定しないよう、照合も設定時と同じ上限で行う。
                return Utf8InputLength.isAtMost(rawPassword, 72) && super.matchesNonNull(rawPassword, encodedPassword);
            }
        };
    }

    /**
     * URLごとのアクセス権限と、ログイン・ログアウトの動きを組み立てる。
     * 上から順にURLを照合し、最初に一致した権限ルールを使う。
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, AuthenticationRateLimiter limiter,
            UserRepository users, PasswordEncoder encoder, ObjectProvider<UserDetailsService> accounts,
            AdminTotp totp, SecurityEvents events, @Value("${app.base-url:http://localhost:8080}") String baseUrl) throws Exception {
        // HTTPS用設定では平文のまま認証処理やセッション作成に進ませない。
        if ("https".equalsIgnoreCase(java.net.URI.create(baseUrl).getScheme())) {
            http.addFilterBefore(new com.example.demo.security.HttpsOnlyFilter(),
                    org.springframework.security.web.context.SecurityContextHolderFilter.class);
        }
        var dao = new DaoAuthenticationProvider(name -> accounts.getObject().loadUserByUsername(name));
        dao.setPasswordEncoder(encoder);
        var passwords = new ProviderManager(dao);
        // ProviderManagerは認証成功時にdetailsも消去するので照合前にリクエストから取り出す。
        http.authenticationManager(input -> {
            String code = input.getDetails() instanceof LoginCode details ? details.value : null;
            try {
                var result = passwords.authenticate(input);
                if (!(result.getPrincipal() instanceof CustomUserDetails user)
                        || (user.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"))
                            && !totp.verify(user.getUserId(), code))) {
                    throw new BadCredentialsException("ログインできません。");
                }
                return result;
            } finally {
                if (input.getDetails() instanceof LoginCode details) details.eraseCredentials();
            }
        });
        var requestCache = new HttpSessionRequestCache();
        // ログイン後に開く会員画面と銘柄詳細への復帰用GETだけをセッションに保持する。
        requestCache.setRequestMatcher(request -> "GET".equals(request.getMethod())
                && isMemberPage(request.getContextPath(), request.getRequestURI()));

        http
            .addFilterAfter(new AuthenticationRateLimitFilter(limiter, events), CsrfFilter.class)
            .addFilterBefore(new AccountSessionValidationFilter(users, encoder), AuthorizationFilter.class)
            .requestCache(cache -> cache.requestCache(requestCache))
            .headers(headers -> headers
                .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'self'; script-src 'self'; "
                    + "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com; "
                    + "img-src 'self' data: blob: https:; media-src 'self' blob:; connect-src 'self'; "
                    + "object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'"))
                .referrerPolicy(policy ->
                policy.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)))
            .authorizeHttpRequests(auth -> auth
                // サーバー内部のエラー表示を、ログイン画面への再転送で隠さない。
                .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                // 管理者専用のURLを先に確認する。hasRole("ADMIN")はROLE_ADMINという権限を要求する。
                .requestMatchers("/admin", "/admin/**").hasRole("ADMIN")
                // 未ログインでも閲覧可能な画面(S01〜S05, ログイン/新規登録, 静的リソース)
                .requestMatchers(
                    "/", "/gacha", "/guide", "/search", "/sake/**",
                    "/brewery-map", "/contact", "/categories", "/tags",
                    "/about", "/privacy", "/external-transmission",
                    "/diagnosis/**", "/guest", "/guest/**",
                    // 未認証の会員も認証・再送を利用できるよう公開する。POSTのCSRF保護は維持する。
                    "/passkeys/options", "/passkeys/login", "/login", "/signup", "/forgot-password", "/reset-password", "/verify-email", "/verify-email/resend",
                    "/css/**", "/js/**", "/images/**"
                ).permitAll()
                // お気に入り(S06)・マイページ(S08)はログイン必須
                .requestMatchers("/favorites/**", "/mypage/**").authenticated()
                .anyRequest().authenticated()
            )
            .formLogin(form -> form
                .authenticationDetailsSource(request -> new LoginCode(request.getParameter("adminCode")))
                .loginPage("/login")           // 独自のログイン画面を使用
                .loginProcessingUrl("/login")  // フォームのPOST先。Spring Securityが自動で処理する
                .successHandler((request, response, authentication) -> {
                    var saved = requestCache.getRequest(request, response);
                    requestCache.removeRequest(request, response);
                    String contextPath = request.getContextPath();
                    var user = (CustomUserDetails) authentication.getPrincipal();
                    events.login(user);
                    if (user.isTemporaryPassword()) {
                        response.sendRedirect(contextPath + "/mypage?passwordChangeRequired");
                    } else if (user.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"))) {
                        response.sendRedirect(contextPath + "/admin");
                    } else if (saved instanceof DefaultSavedRequest page && isMemberPage(contextPath, page.getRequestURI())) {
                        // 保存されたホスト名を使わず、同じアプリ内のパスと検索条件だけで移動する。
                        String query = page.getQueryString();
                        response.sendRedirect(query == null ? page.getRequestURI() : page.getRequestURI() + "?" + query);
                    } else {
                        response.sendRedirect(contextPath + "/");
                    }
                })
                .failureHandler((request, response, error) -> {
                    events.failed(request.getRemoteAddr(), request.getParameter("username"));
                    response.sendRedirect(request.getContextPath() + "/login?error");
                })
                .permitAll()
            )
            .logout(logout -> logout
                .logoutUrl("/logout")
                .logoutSuccessUrl("/")
                .permitAll()
            );
            // CSRF保護は、別のサイトから本人の意図しない保存操作をされるのを防ぐ仕組み。
            // th:actionを使うPOSTフォームには、送信元を確認するためのトークンが自動で入る。

        return http.build();
    }

    private static boolean isMemberPage(String contextPath, String requestUri) {
        if (!requestUri.startsWith(contextPath)) return false;
        String path = requestUri.substring(contextPath.length());
        return MEMBER_RETURN_PAGES.contains(path) || SAKE_ACTION_RETURN_PATH.matcher(path).matches();
    }
}
