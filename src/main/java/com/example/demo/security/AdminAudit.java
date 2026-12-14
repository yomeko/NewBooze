package com.example.demo.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.ModelAndView;

/** サーバーが決めたルートと数値IDだけを記録。検索語、投稿本文、URLクエリは記録しない。 */
public final class AdminAudit implements HandlerInterceptor {
    private static final String SAVED = AdminAudit.class.getName() + ".saved";

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler, ModelAndView view) {
        if (view != null && view.getViewName() != null && view.getViewName().startsWith("redirect:")) {
            request.setAttribute(SAVED, true);
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception error) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof CustomUserDetails actor)) return;
        Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (route == null || !route.toString().matches("/admin(?:/.*)?")) return;
        var variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        Object id = variables instanceof Map<?, ?> map ? map.get("id") : null;
        var flash = org.springframework.web.servlet.support.RequestContextUtils.getOutputFlashMap(request);
        if (id == null && flash != null && flash.get("registeredId") instanceof Number savedId) id = savedId;
        String outcome = error != null || response.getStatus() >= 400 ? "ERROR"
                : !"POST".equals(request.getMethod()) ? "READ"
                : Boolean.TRUE.equals(request.getAttribute(SAVED)) ? "SAVED" : "REJECTED";
        SecurityEvents.LOG.info("event=ADMIN actor={} method={} route={} target={} status={} outcome={}",
                actor.getUserId(), request.getMethod(), route,
                id != null && id.toString().matches("[0-9]{1,20}") ? id : "-", response.getStatus(), outcome);
    }
}
