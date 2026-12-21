package com.example.demo.controller;

import com.example.demo.security.CustomUserDetails;
import com.example.demo.service.AnalyticsRequestPolicy;
import com.example.demo.service.GuestAccess;
import com.example.demo.service.GuestAutoSave;
import com.example.demo.service.GuestService;
import com.example.demo.service.SakeCatalogService;
import com.example.demo.service.SakeInteractionService;
import com.example.demo.service.SakePageService;
import com.example.demo.service.SearchRecommendationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.view.RedirectView;

/**
 * 日本酒の検索画面と詳細画面を担当する。
 * 検索条件から銘柄を探し、HTMLが表示に使うデータをModelに入れる。
 * 詳細画面ではデータベースの基本情報に、JSONの紹介文や公開レビューを組み合わせる。
 */
@Controller
public class SakeSearchController {

    private final SakeCatalogService catalogService;
    private final SakePageService pages;
    private final SakeInteractionService interactions;
    private final GuestService guests;
    private final SearchRecommendationService recommendations;
    private final GuestAutoSave autoSave;

    public SakeSearchController(SakeCatalogService catalogService, SakePageService pages,
            SakeInteractionService interactions, GuestService guests, SearchRecommendationService recommendations,
            GuestAutoSave autoSave) {
        this.catalogService = catalogService;
        this.pages = pages;
        this.interactions = interactions;
        this.guests = guests;
        this.recommendations = recommendations;
        this.autoSave = autoSave;
    }

    /**
     * 検索ボタンで送信されたタグを記録し、検索条件が入った閲覧用URLへ戻す。
     * 同じURLの再読み込みやページ送りはGETなので、検索の関心には加算しない。
     */
    @PostMapping("/search")
    public RedirectView submitSearch(@RequestParam Map<String, String> request,
                            @AuthenticationPrincipal CustomUserDetails principal, HttpServletRequest servletRequest,
                            HttpServletResponse response, RedirectAttributes attributes) {
        Long userId = principal == null ? null : principal.getUserId();
        if (AnalyticsRequestPolicy.isHumanAction(servletRequest)) {
            String selected = request.getOrDefault("taste", "").trim();
            String taste = selected.isBlank() ? keywordTag(request.getOrDefault("keyword", "")) : selected;
            if (!taste.isBlank() && catalogService.tastes().contains(taste)) {
                if (userId != null) {
                    recommendations.recordSearch(userId, null, taste);
                } else if (autoSave.save(servletRequest, response,
                        token -> recommendations.recordSearch(null, token, taste)) == null) {
                    attributes.addFlashAttribute("guestSearchError", "検索結果を表示しました。今回は検索したタグを保存できませんでした。");
                } else {
                    attributes.addFlashAttribute("guestTagSaved", true);
                }
            }
        }
        var filters = SakeSearchQuery.parameters(request);
        filters.remove("page");
        var redirect = new RedirectView("/search" + SakeSearchQuery.suffix(filters), true);
        redirect.setExposeModelAttributes(false);
        redirect.setStatusCode(HttpStatus.SEE_OTHER);
        return redirect;
    }

    /**
     * URLの検索条件を受け取り、条件に合う銘柄を1ページ分取得する。
     * {@code @RequestParam}はURLの?以降の値を受け取る指定。未指定の条件はdefaultValueを使う。
     * 価格帯の文字列を最低・最高価格へ変換し、入力済みの条件も画面へ返す。
     */
    @GetMapping("/search")
    public String search(@RequestParam(defaultValue = "") String keyword,
                          @RequestParam(defaultValue = "") String name,
                          @RequestParam(defaultValue = "") String type,
                          @RequestParam(defaultValue = "") String taste,
                          @RequestParam(defaultValue = "") String priceRange,
                          @RequestParam(defaultValue = "recommended") String sort,
                          @RequestParam(defaultValue = "0") int page,
                          @AuthenticationPrincipal CustomUserDetails principal,
                          HttpServletRequest servletRequest, Model model) {
        var tastes = catalogService.tastes();
        // 以前のタグ検索リンクも、統合したプルダウンの選択状態へ引き継ぐ。
        String tag = keywordTag(keyword);
        if (taste.isBlank() && tastes.contains(tag)) {
            taste = tag;
            keyword = "";
        }
        Integer minPrice = switch (priceRange) {
            case "1500-2999" -> 1500;
            case "3000-4999" -> 3000;
            case "5000-up" -> 5000;
            default -> null;
        };
        Integer maxPrice = switch (priceRange) {
            case "under-1500" -> 1499;
            case "1500-2999" -> 2999;
            case "3000-4999" -> 4999;
            default -> null;
        };
        // 検索結果本体（ページネーション情報込みのSakePageDto）
        Long userId = principal == null ? null : principal.getUserId();
        String guestToken = principal == null ? GuestAccess.token(servletRequest) : null;
        boolean guestActive = guestToken != null && guests.isActive(guestToken);
        if (!guestActive && model.containsAttribute("guestTagSaved")) {
            model.addAttribute("guestSearchError", "Cookieを確認できないため、検索したタグを次回のおすすめに使えません。");
        }
        var profile = (userId != null || guestActive) && "recommended".equals(sort)
                ? recommendations.profile(userId, guestToken) : null;
        var result = profile == null ? catalogService.search(keyword, name, type, minPrice, maxPrice, taste, sort, page)
                : catalogService.search(keyword, name, type, minPrice, maxPrice, taste, sort, page, profile);
        boolean personalized = profile != null && profile.hasSignals();
        // 保存後に好みの手がかりが増えても、閲覧中の標準順とページを変えない。
        String navigationSort = "recommended".equals(sort) && !personalized ? "standard" : sort;
        model.addAttribute("result", result);
        model.addAttribute("guestEntry", principal == null && !guestActive);
        model.addAttribute("personalized", personalized);
        model.addAttribute("cardPrices", pages.cardPrices(result.content()));
        model.addAttribute("searchQuery", SakeSearchQuery.encoded(SakeSearchQuery.parameters(Map.of(
                "keyword", keyword, "name", name, "type", type, "taste", taste,
                "priceRange", priceRange, "sort", navigationSort, "page", Integer.toString(result.pageNumber())))));
        model.addAttribute("types", catalogService.types());
        model.addAttribute("tastes", tastes);
        // 画面再表示時に検索条件を保持するため、入力値をそのまま画面へ戻す
        model.addAttribute("keyword", keyword);
        model.addAttribute("name", name);
        model.addAttribute("selectedType", type);
        model.addAttribute("selectedTaste", taste);
        model.addAttribute("selectedPriceRange", priceRange);
        model.addAttribute("selectedSort", navigationSort);
        return "search"; // templates/search.html を返す
    }

    private static String keywordTag(String keyword) {
        return keyword.trim().replaceFirst("^[#＃]", "").trim();
    }

    /**
     * URLのIDに対応する銘柄、紹介情報、味わいタグ、レビューを用意する。
     * 銘柄が存在しない場合は404を返す。気になる銘柄は現在の会員またはゲストを使い、レビューは会員だけ調べる。
     * 入力エラー後のレビューがすでに渡されていれば、それを上書きせず再表示する。
     */
    @GetMapping("/sake/{id}")
    public String detail(@PathVariable long id, @AuthenticationPrincipal CustomUserDetails principal,
            @RequestParam(defaultValue = "newest") String reviewSort,
            @RequestParam(defaultValue = "0") int reviewPage, @RequestParam Map<String, String> request,
            HttpServletRequest servletRequest, Model model) {
        var sake = catalogService.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var page = pages.pageFor(sake);
        var searchFilters = SakeSearchQuery.parameters(request);
        model.addAttribute("searchFilters", searchFilters);
        model.addAttribute("searchQuery", SakeSearchQuery.encoded(searchFilters));
        model.addAttribute("backUrl", SakeSearchQuery.backUrl(request, id));
        model.addAttribute("backLabel", "diagnosis".equals(searchFilters.get("from")) ? "← 診断結果に戻る"
                : searchFilters.isEmpty() ? "← 日本酒をさがす" : "← 検索結果に戻る");
        model.addAttribute("sake", sake);
        model.addAttribute("sakeTags", sake.tagScores().entrySet().stream()
                .filter(tag -> tag.getValue() > 0)
                .sorted(java.util.Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(java.util.Map.Entry.comparingByKey()))
                .map(java.util.Map.Entry::getKey).toList());
        model.addAttribute("page", page);
        model.addAttribute("alternateImage", catalogService.alternateImage(sake));
        model.addAttribute("purchaseLink", pages.purchaseLinkFor(sake, page));
        model.addAttribute("similar", page.similarIds().stream()
                .map(catalogService::findById).flatMap(java.util.Optional::stream)
                .map(pages::pageFor).toList());
        String guestToken = principal == null ? GuestAccess.token(servletRequest) : null;
        boolean guestActive = guestToken != null && guests.isActive(guestToken);
        model.addAttribute("guestActive", guestActive);
        if (!guestActive && model.containsAttribute("guestFavoriteAdded")) {
            model.asMap().remove("success");
            model.addAttribute("error", "Cookieを確認できませんでした。このブラウザでは保存した銘柄を開けません。");
        }
        model.addAttribute("favorite", principal == null ? guestActive && guests.isFavorite(guestToken, id)
                : interactions.isFavorite(principal.getUserId(), id));
        var saved = principal == null ? java.util.Optional.<SakeInteractionService.Review>empty()
                : interactions.review(principal.getUserId(), id);
        model.addAttribute("hasReview", saved.isPresent());
        model.addAttribute("publicReviews", interactions.publicReviews(id, reviewSort, reviewPage));
        if (!model.containsAttribute("review"))
            model.addAttribute("review", saved.orElse(new SakeInteractionService.Review(0, "", true)));
        return "detail"; // templates/detail.html を返す
    }
}
