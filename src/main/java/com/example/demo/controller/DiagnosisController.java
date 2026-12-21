package com.example.demo.controller;

import com.example.demo.dto.TastePresentation;
import com.example.demo.model.Sake;
import com.example.demo.security.CustomUserDetails;
import com.example.demo.service.AnalyticsRequestPolicy;
import com.example.demo.service.DiagnosisService;
import com.example.demo.service.GuestAccess;
import com.example.demo.service.GuestAutoSave;
import com.example.demo.service.GuestService;
import com.example.demo.service.SakeCatalogService;
import com.example.demo.service.SakeInteractionService;
import com.example.demo.service.SakePageService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * 好み診断の質問画面、結果画面、本人の診断履歴を担当する。
 * 質問の回答をDiagnosisServiceへ渡し、好みの特徴とおすすめ銘柄をHTMLへ渡す。
 * 会員の回答はアカウントに、ゲストの回答はブラウザ単位で自動保存する。
 */
@Controller
public class DiagnosisController {

    private static final int HISTORY_PAGE_SIZE = 10;
    private static final int MAX_RECENT_RESULTS = 8;
    private static final String RESULTS_SESSION_ATTRIBUTE = "diagnosisResults";
    private static final ZoneId SITE_ZONE = ZoneId.of("Asia/Tokyo");
    private final DiagnosisService diagnosisService;
    private final SakeInteractionService interactions;
    private final GuestService guests;
    private final GuestAccess guestAccess;
    private final GuestAutoSave autoSave;
    private final SakeCatalogService catalog;
    private final SakePageService pages;

    public DiagnosisController(DiagnosisService diagnosisService, SakeInteractionService interactions,
                               GuestService guests, GuestAccess guestAccess, GuestAutoSave autoSave, SakeCatalogService catalog,
                               SakePageService pages) {
        this.diagnosisService = diagnosisService;
        this.interactions = interactions;
        this.guests = guests;
        this.guestAccess = guestAccess;
        this.autoSave = autoSave;
        this.catalog = catalog;
        this.pages = pages;
    }

    /**
     * 質問文と選択肢の一覧を準備し、diagnosis.htmlへ渡す。
     */
    @GetMapping("/diagnosis")
    public String diagnosis(@RequestParam(required = false) String refine,
                            @AuthenticationPrincipal CustomUserDetails principal, HttpServletRequest request,
                            Model model, RedirectAttributes redirect) {
        if (refine != null && basicResult(request, refine, principal) == null) return resultUnavailable(redirect);
        return quiz(model, refine);
    }

    private String quiz(Model model, String refine) {
        var questions = refine == null ? diagnosisService.questions() : diagnosisService.additionalQuestions();
        model.addAttribute("questions", questions);
        model.addAttribute("questionCount", questions.size());
        model.addAttribute("refine", refine);
        return "diagnosis";
    }

    private DiagnosisResult basicResult(HttpServletRequest request, String id, CustomUserDetails principal) {
        var result = findResult(request, id, principal != null ? principal.getUserId() : null);
        if (result == null || result.choices().size() != DiagnosisService.STAGE_SIZE) return null;
        if (result.guestMarker() != null && !guests.isActive(GuestAccess.token(request))) return null;
        return result;
    }

    @GetMapping("/mypage/diagnosis-history")
    public String history(@RequestParam(name = "page", defaultValue = "0") String pageNumber,
                          @AuthenticationPrincipal CustomUserDetails principal, Model model) {
        // 古いページへのリンクや不正なページ番号からも、最初のページへ戻れるようにする。
        int page;
        try {
            page = Integer.parseInt(pageNumber.strip());
        } catch (NumberFormatException ex) {
            return "redirect:/mypage/diagnosis-history";
        }
        if (page < 0 || page > Integer.MAX_VALUE / HISTORY_PAGE_SIZE) return "redirect:/mypage/diagnosis-history";

        // /mypage/** はログイン必須。表示対象はリクエストの値ではなくログイン中の本人に固定する。
        var history = diagnosisService.history(principal.getUserId(), PageRequest.of(page, HISTORY_PAGE_SIZE));
        if (page > 0 && history.isEmpty()) return "redirect:/mypage/diagnosis-history";
        model.addAttribute("history", history);
        return "diagnosis-history";
    }

    /**
     * 選択肢IDを集計し、会員またはゲストの診断履歴と好みの点数を保存する。
     * 表示用の結果はセッションに置き、再読み込みでフォームを再送しないようGETへ移動する。
     * 中立回答だけの場合も完了し、好みを断定しない候補一覧を表示する。
     */
    @PostMapping("/diagnosis/result")
    public String submit(@RequestParam(name = "choice", required = false) List<Long> answers,
                         @RequestParam(required = false) String refine,
                         @AuthenticationPrincipal CustomUserDetails principal, HttpServletRequest request,
                         HttpServletResponse response, Model model, RedirectAttributes redirect) {
        var parent = refine == null ? null : basicResult(request, refine, principal);
        if (refine != null && parent == null) return resultUnavailable(redirect);
        boolean valid = parent == null ? diagnosisService.validAnswers(answers)
                : diagnosisService.validAdditionalAnswers(answers);
        if (!valid) {
            model.addAttribute("diagnosisError", "回答を確認できませんでした。この3問にもう一度お答えください。");
            return quiz(model, refine);
        }
        // 最初の3回答は本人のセッションから復元する。ブラウザから再送させない。
        List<Long> choices = parent == null ? answers
                : java.util.stream.Stream.concat(parent.choices().stream(), answers.stream()).toList();
        Long loginUserId = principal != null ? principal.getUserId() : null;
        Map<String, Integer> preferences = diagnosisService.aggregateAndPersist(choices, loginUserId);

        var now = LocalDateTime.now(SITE_ZONE);
        String token = principal == null ? autoSave.save(request, response,
                guest -> guests.saveDiagnosis(guest, choices, preferences, now)) : null;
        if (principal == null && token == null) {
            redirect.addFlashAttribute("guestError", guests.isActive(GuestAccess.token(request))
                    ? GuestService.DIAGNOSIS_SAVE_ERROR
                    : "今回は自動保存できませんでした。結果はこの画面で確認し、好みカードを画像にできます。");
        }
        var result = new DiagnosisResult(loginUserId, GuestAccess.fingerprint(token), now, List.copyOf(choices),
                Map.copyOf(preferences), List.copyOf(diagnosisService.answerSummaries(choices)));
        String resultId = recentResults(request, true).remember(result);
        if (token != null && !token.equals(GuestAccess.token(request))) {
            redirect.addFlashAttribute("newGuestResultId", resultId);
        }
        redirect.addAttribute("resultId", resultId);
        return "redirect:/diagnosis/result";
    }

    @GetMapping("/diagnosis/result")
    public String result(@RequestParam(required = false) String resultId,
                         @AuthenticationPrincipal CustomUserDetails principal, HttpServletRequest request,
                         Model model, RedirectAttributes redirect) {
        Long loginUserId = principal != null ? principal.getUserId() : null;
        String token = principal == null ? GuestAccess.token(request) : null;
        boolean guestActive = guests.isActive(token);
        DiagnosisResult result;
        if (resultId == null && guestActive) {
            result = guests.latestDiagnosis(token).map(snapshot -> new DiagnosisResult(null, GuestAccess.fingerprint(token),
                    snapshot.takenAt(), snapshot.choices(), snapshot.preferences(),
                    diagnosisService.answerSummaries(snapshot.choices()))).orElse(null);
        } else if (principal == null && token == null && resultId != null
                && resultId.equals(model.getAttribute("newGuestResultId"))) {
            // 初回の転送でCookieが返らなければ、今回送信した回答だけをセッションで表示する。
            var results = recentResults(request, false);
            result = results == null ? null : results.find(resultId);
            if (result == null || result.userId() != null) return resultUnavailable(redirect);
            result = result.withGuest(null);
            model.addAttribute("cookieUnavailable", true);
            model.addAttribute("guestError", "Cookieを確認できませんでした。今回の結果はこの画面でのみ確認できます。");
        } else {
            result = findResult(request, resultId, loginUserId);
        }
        if (result == null || (result.guestMarker() != null && !guestActive)) return resultUnavailable(redirect);

        var preferences = result.preferences();
        boolean basic = result.choices().size() == DiagnosisService.STAGE_SIZE;
        boolean refined = result.choices().size() == 2 * DiagnosisService.STAGE_SIZE
                && diagnosisService.validAnswers(result.choices().subList(0, DiagnosisService.STAGE_SIZE));
        var recommendations = diagnosisService.recommend(preferences, !basic);
        model.addAttribute("basic", basic);
        model.addAttribute("refined", refined);
        if (basic && !model.containsAttribute("cookieUnavailable")) {
            model.addAttribute("refineId", resultId != null ? resultId : recentResults(request, true).remember(result));
        }
        model.addAttribute("preferences", preferences);
        model.addAttribute("quadrant", TastePresentation.quadrant(preferences));
        model.addAttribute("tendencies", TastePresentation.tendencies(preferences));
        model.addAttribute("answers", result.answers());
        model.addAttribute("recommendations", recommendations);
        model.addAttribute("hasPreferences", preferences.values().stream().anyMatch(score -> score > 0));
        model.addAttribute("cardPrices", pages.cardPrices(recommendations.stream().map(item -> item.sake()).toList()));
        model.addAttribute("saved", loginUserId != null);
        model.addAttribute("guestActive", guestActive);
        model.addAttribute("guestSaved", guestActive && result.guestMarker() != null);
        model.addAttribute("retentionDays", GuestAccess.RETENTION_DAYS);
        model.addAttribute("resultId", resultId);
        var guestFavorites = guestActive ? guests.favorites(token) : Set.<Long>of();
        model.addAttribute("favoriteSakeIds", loginUserId == null ? guestFavorites : interactions.favoriteSakeIds(loginUserId,
                recommendations.stream().map(item -> item.sake().id()).toList()));
        model.addAttribute("tasteCardDate", result.takenAt().toLocalDate());
        model.addAttribute("tasteCardFavorites", loginUserId != null ? interactions.recentFavoriteNames(loginUserId)
                : guestFavorites.stream().limit(12).map(catalog::findById).flatMap(Optional::stream)
                        .map(Sake::name).toList());
        return "diagnosis-result";
    }

    @PostMapping("/diagnosis/save-guest")
    public String saveGuest(@RequestParam String resultId, @AuthenticationPrincipal CustomUserDetails principal,
                            HttpServletRequest request, HttpServletResponse response, RedirectAttributes redirect) {
        var results = recentResults(request, false);
        if (principal != null || results == null) return resultUnavailable(redirect);
        synchronized (results) {
            DiagnosisResult result = findResult(request, resultId, null);
            if (result == null) return resultUnavailable(redirect);
            if (result.guestMarker() == null) {
                String existing = GuestAccess.token(request);
                String token = guests.start(existing, AnalyticsRequestPolicy.isHumanAction(request));
                if (!guests.saveDiagnosis(token, result.choices(), result.preferences(), result.takenAt())) {
                    redirect.addFlashAttribute("guestError", GuestService.DIAGNOSIS_SAVE_ERROR);
                } else {
                    results.replace(resultId, result.withGuest(GuestAccess.fingerprint(token)));
                    if (!Objects.equals(existing, token)) guestAccess.writeCookie(request, response, token);
                }
            }
        }
        redirect.addAttribute("resultId", resultId);
        return "redirect:/diagnosis/result";
    }

    @PostMapping("/guest/diagnosis/favorite")
    public String guestFavorite(@RequestParam(required = false) String resultId, @RequestParam long sakeId,
                                @RequestParam boolean selected, @AuthenticationPrincipal CustomUserDetails principal,
                                HttpServletRequest request, RedirectAttributes redirect) {
        if (principal != null) return "redirect:/diagnosis";
        String token = GuestAccess.token(request);
        if (resultId != null) {
            if (findResult(request, resultId, null) == null) return resultUnavailable(redirect);
            redirect.addAttribute("resultId", resultId);
        }
        if (catalog.findById(sakeId).isEmpty() || !guests.setFavorite(token, sakeId, selected)) {
            redirect.addFlashAttribute("favoriteError", "銘柄やブラウザの保存情報を確認できませんでした。");
            return "redirect:/diagnosis/result#diagnosis-recommendations";
        }
        return "redirect:/diagnosis/result#diagnosis-favorite-" + sakeId;
    }

    @PostMapping("/mypage/diagnosis/favorite")
    public String favorite(@RequestParam String resultId, @RequestParam long sakeId, @RequestParam boolean selected,
                           @AuthenticationPrincipal CustomUserDetails principal, HttpServletRequest request,
                           RedirectAttributes redirect) {
        long userId = principal.getUserId();
        if (findResult(request, resultId, userId) == null) return resultUnavailable(redirect);

        redirect.addAttribute("resultId", resultId);
        try {
            interactions.favorite(userId, sakeId, selected);
        } catch (ResponseStatusException ex) {
            if (ex.getStatusCode() != HttpStatus.NOT_FOUND) throw ex;
            redirect.addFlashAttribute("favoriteError", "この銘柄は見つかりません。おすすめを選び直してください。");
            return "redirect:/diagnosis/result#diagnosis-recommendations";
        }
        return "redirect:/diagnosis/result#diagnosis-favorite-" + sakeId;
    }

    private DiagnosisResult findResult(HttpServletRequest request, String resultId, Long userId) {
        DiagnosisResults results = recentResults(request, false);
        DiagnosisResult result = results == null ? null : results.find(resultId);
        if (result == null || !Objects.equals(result.userId(), userId)) return null;
        if (result.guestMarker() != null && !result.guestMarker().equals(GuestAccess.fingerprint(GuestAccess.token(request)))) {
            return null;
        }
        return result;
    }

    private String resultUnavailable(RedirectAttributes redirect) {
        redirect.addFlashAttribute("diagnosisError", "診断結果を表示できませんでした。もう一度診断してください。");
        return "redirect:/diagnosis";
    }

    // 同じセッションで複数のタブから送信しても、結果の一覧を上書きしない。
    private synchronized DiagnosisResults recentResults(HttpServletRequest request, boolean create) {
        var session = request.getSession(create);
        if (session == null) return null;
        if (session.getAttribute(RESULTS_SESSION_ATTRIBUTE) instanceof DiagnosisResults results) return results;
        if (!create) return null;
        var results = new DiagnosisResults();
        session.setAttribute(RESULTS_SESSION_ATTRIBUTE, results);
        return results;
    }

    private record DiagnosisResult(Long userId, String guestMarker, LocalDateTime takenAt, List<Long> choices,
                                   Map<String, Integer> preferences,
                                   List<DiagnosisService.AnswerSummary> answers) implements Serializable {
        DiagnosisResult withGuest(String marker) {
            return new DiagnosisResult(userId, marker, takenAt, choices, preferences, answers);
        }
    }

    private static final class DiagnosisResults implements Serializable {
        @Serial private static final long serialVersionUID = 1L;
        private final LinkedHashMap<String, DiagnosisResult> results = new LinkedHashMap<>();

        synchronized String remember(DiagnosisResult result) {
            if (results.size() >= MAX_RECENT_RESULTS) results.pollFirstEntry();
            String resultId = UUID.randomUUID().toString();
            results.put(resultId, result);
            return resultId;
        }

        synchronized DiagnosisResult find(String resultId) {
            return results.get(resultId);
        }

        synchronized void replace(String resultId, DiagnosisResult result) {
            results.replace(resultId, result);
        }
    }
}
