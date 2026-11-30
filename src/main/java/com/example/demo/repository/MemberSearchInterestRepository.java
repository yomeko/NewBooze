package com.example.demo.repository;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MemberSearchInterestRepository {
    private final JdbcTemplate jdbc;

    public MemberSearchInterestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(long userId, long tagId, LocalDate seenOn) {
        jdbc.update("""
                INSERT INTO member_search_interests (user_id, tag_id, seen_on)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE seen_on = GREATEST(seen_on, ?)
                """, userId, tagId, seenOn, seenOn);
    }

    public Map<Long, LocalDate> recent(long userId, LocalDate earliest) {
        return jdbc.query("""
                SELECT tag_id, seen_on FROM member_search_interests
                WHERE user_id = ? AND seen_on >= ?
                """, result -> {
            var dates = new LinkedHashMap<Long, LocalDate>();
            while (result.next()) {
                dates.put(result.getLong("tag_id"), result.getObject("seen_on", LocalDate.class));
            }
            return dates;
        }, userId, earliest);
    }

    public void deleteBefore(LocalDate earliest) {
        jdbc.update("DELETE FROM member_search_interests WHERE seen_on < ?", earliest);
    }
}
