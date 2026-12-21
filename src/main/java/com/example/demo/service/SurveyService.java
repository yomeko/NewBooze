package com.example.demo.service;

import com.example.demo.dto.SurveyForm;
import com.example.demo.repository.SurveyRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SurveyService {
    private static final int PAGE_SIZE = 20;
    private final SurveyRepository repository;

    public SurveyService(SurveyRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void submit(SurveyForm form) {
        repository.insert(form);
    }

    public record Choice(String label, long count, String percent) {}
    public record Result(String question, List<Choice> choices) {}
    public record Report(long total, List<Result> results, Page<String> comments) {}

    public enum Period {
        ALL(0), BEFORE(1), AFTER(2);
        private final int code;
        Period(int code) { this.code = code; }
    }

    @Transactional(readOnly = true)
    public Report report(int page) {
        return report(page, Period.ALL);
    }

    @Transactional(readOnly = true)
    public Report report(int page, Period period) {
        var groups = repository.groups(period.code);
        long total = groups.stream().mapToLong(SurveyRepository.Group::responses).sum();
        long comments = groups.stream().mapToLong(SurveyRepository.Group::comments).sum();
        List<Result> results = new ArrayList<>();
        for (int i = 0; i < SurveyForm.QUESTIONS.size(); i++) {
            var question = SurveyForm.QUESTIONS.get(i);
            long[] counts = new long[question.options().size()];
            for (var group : groups) {
                counts[group.answers().get(i) - 1] += group.responses();
            }
            List<Choice> choices = new ArrayList<>();
            for (int j = 0; j < counts.length; j++) {
                // 「判断できない」「推薦理由を見ていない」もそれぞれ独立した回答に含める。
                String percent = total == 0 ? "—" : String.format(Locale.ROOT, "%.1f%%", 100.0 * counts[j] / total);
                choices.add(new Choice(question.options().get(j), counts[j], percent));
            }
            results.add(new Result(question.text(), choices));
        }
        int current = (int) Math.min(Math.max(page, 0), Math.max(0, comments - 1) / PAGE_SIZE);
        var request = PageRequest.of(current, PAGE_SIZE);
        List<String> messages = comments == 0 ? List.of() : repository.comments(period.code, PAGE_SIZE, request.getOffset());
        return new Report(total, results, new PageImpl<>(messages, request, comments));
    }
}
