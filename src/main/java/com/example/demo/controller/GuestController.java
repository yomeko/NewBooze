package com.example.demo.controller;

import com.example.demo.security.CustomUserDetails;
import com.example.demo.service.AnalyticsRequestPolicy;
import com.example.demo.service.GuestAccess;
import com.example.demo.service.GuestAutoSave;
import com.example.demo.service.GuestService;
import com.example.demo.service.SakeCatalogService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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

/** このブラウザに保存する記録の入口。対象ゲストは常にCookieから照合する。 */
@Controller
public class GuestController {
    private final GuestService guests;
    private final GuestAccess access;
    private final GuestAutoSave autoSave;
    private final SakeCatalogService catalog;

    public GuestController(GuestService guests, GuestAccess access, GuestAutoSave autoSave, SakeCatalogService catalog) {
        this.guests = guests;
        this.access = access;
        this.autoSave = autoSave;
        this.catalog = catalog;
    }

    @GetMapping("/guest")
    public String page(@RequestParam(defaultValue = "") String next, @RequestParam(required = false) Long sakeId,
                       @RequestParam Map<String, String> query,
                       @AuthenticationPrincipal CustomUserDetails principal, HttpServletRequest request, Model model) {
        if (principal != null) return "redirect:/mypage";
        String token = GuestAccess.token(request);
        boolean active = guests.isActive(token);
        model.addAttribute("guestActive", active);
        model.addAttribute("retentionDays", GuestAccess.RETENTION_DAYS);
        model.addAttribute("searchFilters", SakeSearchQuery.parameters(query));
        model.addAttribute("searchSuffix", SakeSearchQuery.suffix(query));
        if (active) {
            model.addAttribute("hasDiagnosis", guests.latestDiagnosis(token).isPresent());
            model.addAttribute("guestFavorites", guests.favorites(token).stream()
                    .map(catalog::findById).flatMap(Optional::stream).toList());
            if (AnalyticsRequestPolicy.isHumanNavigation(request)) guests.markOffer(token);
        } else {
            if (next.equals("sake") && sakeId != null) {
                catalog.findById(sakeId).ifPresent(sake -> model.addAttribute("selectedSake", sake));
            }
        }
        return "guest";
    }

    @PostMapping("/guest/start")
    public String start(@RequestParam(defaultValue = "") String next, @RequestParam(required = false) Long sakeId,
                        @RequestParam Map<String, String> query,
                        @AuthenticationPrincipal CustomUserDetails principal, HttpServletRequest request,
                        HttpServletResponse response, RedirectAttributes redirect) {
        if (principal != null) return "redirect:/mypage";
        boolean saveSake = next.equals("sake") && sakeId != null;
        if (saveSake && catalog.findById(sakeId).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String existing = GuestAccess.token(request);
        String token = guests.start(existing, AnalyticsRequestPolicy.isHumanAction(request));
        if (!Objects.equals(existing, token)) access.writeCookie(request, response, token);
        if (saveSake) {
            if (guests.setFavorite(token, sakeId, true)) {
                redirect.addFlashAttribute("success", "気になる銘柄に保存しました。");
            } else {
                redirect.addFlashAttribute("error", "銘柄を保存できませんでした。もう一度お試しください。");
            }
            return "redirect:/sake/" + sakeId + SakeSearchQuery.suffix(query) + "#favorite";
        }
        return switch (next) {
            case "diagnosis" -> "redirect:/diagnosis";
            case "search" -> "redirect:/search" + SakeSearchQuery.suffix(query);
            default -> "redirect:/guest";
        };
    }

    @PostMapping("/guest/sake/{id}/favorite")
    public String favorite(@PathVariable long id, @RequestParam boolean selected,
                           @RequestParam Map<String, String> query, HttpServletRequest request,
                           @AuthenticationPrincipal CustomUserDetails principal, HttpServletResponse response,
                           RedirectAttributes redirect) {
        if (principal != null) return "redirect:/sake/" + id + SakeSearchQuery.suffix(query);
        if (catalog.findById(id).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        boolean saved = selected
                ? autoSave.save(request, response, token -> guests.setFavorite(token, id, true)) != null
                : guests.setFavorite(GuestAccess.token(request), id, false);
        if (saved) {
            redirect.addFlashAttribute("success", selected ? "気になる銘柄に保存しました。" : "気になる銘柄から外しました。");
            if (selected) redirect.addFlashAttribute("guestFavoriteAdded", true);
        } else {
            redirect.addFlashAttribute("error", "このブラウザの記録を更新できませんでした。時間をおいてもう一度お試しください。");
        }
        return "redirect:/sake/" + id + SakeSearchQuery.suffix(query) + "#favorite";
    }
}
