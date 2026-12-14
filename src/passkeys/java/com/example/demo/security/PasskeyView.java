package com.example.demo.security;

import com.example.demo.controller.AuthController;
import com.example.demo.controller.MyPageController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice(assignableTypes = {AuthController.class, MyPageController.class})
public class PasskeyView {
    @ModelAttribute("passkeysEnabled")
    public boolean enabled(@AuthenticationPrincipal CustomUserDetails user) {
        return user == null || (!user.isTemporaryPassword()
                && user.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_ADMIN")));
    }
}
