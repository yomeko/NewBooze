package com.example.demo.controller;

import com.example.demo.dto.SignupForm;
import com.example.demo.repository.UserRepository;
import com.example.demo.service.AnalyticsRequestPolicy;
import com.example.demo.service.EmailVerificationService;
import com.example.demo.service.GuestAccess;
import com.example.demo.service.GuestService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * ログイン画面の表示と、アカウントの新規登録を担当する。
 * 登録後はメール認証を案内し、確認が済むまでログインできない。
 * 通常のログイン時のパスワード確認は、Spring Security（ログインを管理する仕組み）が行う。
 */
@Controller
public class AuthController {

    private final UserRepository userRepository;
    private final EmailVerificationService verification;
    private final GuestService guests;

    public AuthController(UserRepository userRepository, EmailVerificationService verification, GuestService guests) {
        this.userRepository = userRepository;
        this.verification = verification;
        this.guests = guests;
    }

    /**
     * ログイン画面を表示する。returnする文字列はtemplates以下のHTML名。
     * フォームから届くPOST /loginのパスワード確認はSecurityConfigの設定に従って処理される。
     */
    @GetMapping("/login")
    public String loginForm(HttpServletRequest request, Model model) {
        var session = request.getSession(false);
        if (session != null && session.getAttribute("SPRING_SECURITY_SAVED_REQUEST")
                instanceof org.springframework.security.web.savedrequest.DefaultSavedRequest saved) {
            String path = saved.getRequestURI().substring(request.getContextPath().length());
            String purpose = switch (path) {
                case "/ranking" -> "ランキング";
                case "/pairings" -> "おつまみ・酒器のガイド";
                case "/goods" -> "関連商品";
                case "/posts" -> "飲酒投稿";
                default -> path.startsWith("/mypage/") || path.equals("/mypage") ? "記録・会員機能" : null;
            };
            model.addAttribute("loginPurpose", purpose);
        }
        return "auth/login";
    }

    /**
     * 空のSignupFormを用意して新規登録画面へ渡す。
     */
    @GetMapping("/signup")
    public String signupForm(Model model, HttpServletRequest request) {
        model.addAttribute("signupForm", new SignupForm());
        String guestToken = signupGuestToken(request);
        if (guestToken != null && AnalyticsRequestPolicy.isHumanNavigation(request)) guests.markOffer(guestToken);
        model.addAttribute("guestSignup", guestToken != null);
        return "auth/signup";
    }

    /**
     * 入力とメールアドレスの重複を確認し、ユーザーを保存する。
     * {@code @Valid}が入力ルールを確認し、bindingResultに問題の内容が入る。
     * 保存後は認証メールの確認案内へ移動する。
     */
    @PostMapping("/signup")
    public String signup(@Valid @ModelAttribute("signupForm") SignupForm form,
                          BindingResult bindingResult, Model model, HttpServletRequest request) {
        String guestToken = signupGuestToken(request);
        model.addAttribute("guestSignup", guestToken != null);
        if (bindingResult.hasErrors()) {
            return "auth/signup";
        }

        // メールアドレスの重複チェック(usersテーブルのUNIQUE制約と二重にチェック)
        if (userRepository.findByEmail(form.getEmail()).isPresent()) {
            bindingResult.rejectValue("email", "duplicate", "このメールアドレスは既に登録されています。未認証の場合は認証メールを再送してください。");
            return "auth/signup";
        }

        try {
            // 未認証会員として保存してメールを送り、この時点ではログイン状態を作らない。
            verification.register(form, guestToken);
        } catch (MailException exception) {
            bindingResult.reject("mail", "認証メールを送信できませんでした。時間をおいてもう一度お試しください。登録は完了していません。");
            return "auth/signup";
        } catch (DataIntegrityViolationException exception) {
            bindingResult.rejectValue("email", "duplicate", "このメールアドレスは既に登録されています。未認証の場合は認証メールを再送してください。");
            return "auth/signup";
        }
        return "redirect:/verify-email";
    }

    private String signupGuestToken(HttpServletRequest request) {
        if (request.getUserPrincipal() != null) return null;
        String token = GuestAccess.token(request);
        return token != null && guests.isActive(token) ? token : null;
    }
}
