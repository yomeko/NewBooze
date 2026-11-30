package com.example.demo.controller;

import com.example.demo.service.GuestService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** 利用開始日ごとのブラウザ数を表示する管理者専用ページ。 */
@Controller
public class GuestFunnelController {
    private static final Logger log = LoggerFactory.getLogger(GuestFunnelController.class);
    private final GuestService guests;

    public GuestFunnelController(GuestService guests) {
        this.guests = guests;
    }

    @GetMapping("/admin/guest-funnel")
    public String show(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                       Model model) {
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        if (from != null && to != null && from.isAfter(to)) {
            model.addAttribute("rangeError", "終了日は開始日以降の日付を選んでください。");
            return "admin/guest-funnel";
        }

        try {
            var days = guests.funnel().stream()
                    .filter(day -> from == null || !day.startedOn().isBefore(from))
                    .filter(day -> to == null || !day.startedOn().isAfter(to))
                    .map(Day::new).toList();
            long started = days.stream().mapToLong(day -> day.counts().started()).sum();
            long registered = days.stream().mapToLong(day -> day.counts().registered()).sum();
            model.addAttribute("days", days);
            model.addAttribute("started", started);
            model.addAttribute("registered", registered);
            model.addAttribute("registrationRate", rate(registered, started));
        } catch (DataAccessException | TransactionException ex) {
            log.warn("ゲスト移行集計を取得できませんでした ({})", ex.getClass().getSimpleName());
            model.addAttribute("funnelUnavailable", true);
        }
        return "admin/guest-funnel";
    }

    private static String rate(long registered, long started) {
        if (started == 0) return "—";
        return BigDecimal.valueOf(registered).movePointRight(2)
                .divide(BigDecimal.valueOf(started), 1, RoundingMode.HALF_UP).toPlainString() + "%";
    }

    public record Day(GuestService.FunnelDay counts, String registrationRate) {
        Day(GuestService.FunnelDay counts) {
            this(counts, rate(counts.registered(), counts.started()));
        }
    }
}
