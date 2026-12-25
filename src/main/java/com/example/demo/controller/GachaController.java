package com.example.demo.controller;

import com.example.demo.service.GuestAccess;
import com.example.demo.service.SakeDiscoveryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.example.demo.security.CustomUserDetails;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** ガチャ専用の一時的な抽選結果を保持し、詳細から同じ比較へ戻れるようにする。 */
@Controller
public class GachaController {
    private static final String SESSION_KEY = GachaController.class.getName() + ".draws";
    private static final int MAX_DRAWS = 10;
    private final SakeDiscoveryService discovery;

    public GachaController(SakeDiscoveryService discovery) {
        this.discovery = discovery;
    }

    @GetMapping("/gacha")
    public String gacha(@RequestParam(defaultValue = "") String draw, HttpServletRequest request, HttpSession session,
                        @AuthenticationPrincipal CustomUserDetails principal, Model model) {
        model.addAttribute("nextDraw", UUID.randomUUID().toString());
        if (!draw.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            model.addAttribute("awaitingDraw", true);
            return "gacha";
        }
        String token = principal == null ? GuestAccess.token(request) : null;
        String owner = principal != null ? "member:" + principal.getUserId()
                : token == null ? "anonymous" : "guest:" + GuestAccess.fingerprint(token);
        String key = owner + ":" + draw.toLowerCase(Locale.ROOT);
        SakeDiscoveryService.Discovery result;
        // 同一セッションで同じ抽選が重なっても、結果を上書きしない。
        synchronized (session) {
            Draws draws;
            if (session.getAttribute(SESSION_KEY) instanceof Draws existing) {
                draws = existing;
            } else {
                draws = new Draws();
                session.setAttribute(SESSION_KEY, draws);
            }
            result = draws.results.get(key);
            if (result == null) {
                result = (principal == null ? discovery.discoverForGuest(token)
                        : discovery.discoverForMember(principal.getUserId())).orElse(null);
                // 空結果は保持せず、登録後の再表示で銘柄を取得できるようにする。
                if (result != null) {
                    draws.results.put(key, result);
                    if (draws.results.size() > MAX_DRAWS) {
                        draws.results.remove(draws.results.keySet().iterator().next());
                    }
                }
            }
        }
        model.addAttribute("discovery", result);
        model.addAttribute("majorReferences", discovery.majorReferences());
        return "gacha";
    }

    private static final class Draws {
        private final LinkedHashMap<String, SakeDiscoveryService.Discovery> results = new LinkedHashMap<>();
    }
}
