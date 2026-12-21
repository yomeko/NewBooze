package com.example.demo.repository;

import com.example.demo.dto.SurveyForm;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SurveyRepository {
    private final JdbcTemplate jdbc;

    public SurveyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(SurveyForm form) {
        String feedback = form.getFeedback();
        jdbc.update("""
                INSERT INTO survey_responses (found_sake, reason_agreement, ease_of_choice, experience, feedback, survey_period)
                VALUES (?, ?, ?, ?, ?, 2)
                """, form.getFoundSake(), form.getReasonAgreement(), form.getEaseOfChoice(), form.getExperience(),
                feedback == null || feedback.isBlank() ? null : feedback.strip());
    }

    public record Group(List<Integer> answers, long responses, long comments) {}

    // 選択の組み合わせは最大756通り。自由記述の本文は集計時に取得しない。
    public List<Group> groups(int period) {
        return jdbc.query("""
                SELECT found_sake, reason_agreement, ease_of_choice, experience, COUNT(*), COUNT(feedback)
                FROM survey_responses WHERE (? = 0 OR survey_period = ?)
                GROUP BY found_sake, reason_agreement, ease_of_choice, experience
                """, (row, i) -> new Group(List.of(row.getInt(1), row.getInt(2), row.getInt(3), row.getInt(4)),
                        row.getLong(5), row.getLong(6)), period, period);
    }

    public List<String> comments(int period, int limit, long offset) {
        return jdbc.queryForList("""
                SELECT feedback FROM survey_responses WHERE feedback IS NOT NULL AND (? = 0 OR survey_period = ?)
                ORDER BY id DESC LIMIT ? OFFSET ?
                """, String.class, period, period, limit, offset);
    }
}
