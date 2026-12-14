package com.example.demo.controller;

import com.example.demo.dto.AdminPairingForm;
import com.example.demo.service.PairingService;
import jakarta.validation.Valid;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** SecurityConfigの管理画面の権限チェックとCSRF保護を利用する。 */
@Controller
@RequestMapping("/admin/pairings/new")
public class AdminPairingController {
    private static final String VIEW = "admin/pairing-new";
    private final PairingService pairings;

    public AdminPairingController(PairingService pairings) {
        this.pairings = pairings;
    }

    @GetMapping
    public String form(@ModelAttribute("pairingForm") AdminPairingForm form) {
        return VIEW;
    }

    @PostMapping
    public String register(@Valid @ModelAttribute("pairingForm") AdminPairingForm form,
                           BindingResult errors, RedirectAttributes redirect) {
        if (errors.hasErrors()) return VIEW;
        try {
            redirect.addFlashAttribute("registeredId", pairings.register(form));
        } catch (IllegalArgumentException ex) {
            errors.rejectValue("referenceUrl", "invalid", "https://で始まる有効なURLを入力してください");
        } catch (DuplicateKeyException ex) {
            errors.rejectValue("name", "duplicate", "この種類には同じ名称がすでに登録されています");
        } catch (DataAccessException | TransactionException ex) {
            errors.reject("saveFailed", "登録を確認できませんでした。掲載内容を確認してから、再度お試しください。");
        }
        if (errors.hasErrors()) return VIEW;
        redirect.addFlashAttribute("success", "「" + form.getName().strip() + "」を登録しました。");
        redirect.addFlashAttribute("registeredCategory", form.getCategory());
        return "redirect:/admin/pairings/new";
    }
}
