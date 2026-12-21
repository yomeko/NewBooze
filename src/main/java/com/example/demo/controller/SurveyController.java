package com.example.demo.controller;

import com.example.demo.dto.SurveyForm;
import com.example.demo.service.SurveyService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.util.WebUtils;

@Controller
public class SurveyController {
    private static final Logger log = LoggerFactory.getLogger(SurveyController.class);
    private static final String SUBMITTED = SurveyController.class.getName() + ".submitted";
    private final SurveyService surveys;

    public SurveyController(SurveyService surveys) {
        this.surveys = surveys;
    }

    @InitBinder("survey")
    void fields(WebDataBinder binder) {
        binder.setAllowedFields("foundSake", "reasonAgreement", "easeOfChoice", "experience", "feedback");
    }

    @GetMapping("/survey")
    public String show(HttpSession session, Model model) {
        model.addAttribute("submitted", Boolean.TRUE.equals(session.getAttribute(SUBMITTED)));
        model.addAttribute("survey", new SurveyForm());
        return form(model);
    }

    private String form(Model model) {
        model.addAttribute("questions", SurveyForm.QUESTIONS);
        model.addAttribute("feedbackQuestion", SurveyForm.FEEDBACK_QUESTION);
        return "survey";
    }

    @PostMapping("/survey")
    public String submit(@Valid @ModelAttribute("survey") SurveyForm survey, BindingResult errors,
                         HttpServletRequest request, HttpServletResponse response, Model model) {
        HttpSession session = request.getSession();
        // 同一セッションの連打や複数タブを直列化する。DBにはセッションIDも回答者の情報も渡さない。
        synchronized (WebUtils.getSessionMutex(session)) {
            if (Boolean.TRUE.equals(session.getAttribute(SUBMITTED))) return "redirect:/survey";
            for (var question : SurveyForm.QUESTIONS) {
                String[] values = request.getParameterValues(question.field());
                if (values != null && values.length > 1) errors.rejectValue(question.field(), "duplicate");
            }
            if (errors.hasErrors()) {
                response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                return form(model);
            }
            try {
                surveys.submit(survey);
            } catch (DataAccessException | TransactionException ex) {
                log.warn("アンケートを保存できませんでした ({})", ex.getClass().getSimpleName());
                response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                model.addAttribute("saveFailed", true);
                return form(model);
            }
            session.setAttribute(SUBMITTED, true);
        }
        return "redirect:/survey";
    }

    @GetMapping("/admin/survey")
    public String report(@RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "ALL") SurveyService.Period period,
                         Model model, HttpServletResponse response) {
        model.addAttribute("period", period.name());
        try {
            model.addAttribute("report", period == SurveyService.Period.ALL ? surveys.report(page) : surveys.report(page, period));
            model.addAttribute("feedbackQuestion", SurveyForm.FEEDBACK_QUESTION);
        } catch (DataAccessException | TransactionException ex) {
            log.warn("アンケートを集計できませんでした ({})", ex.getClass().getSimpleName());
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        }
        return "admin/survey";
    }
}
