package com.example.demo.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class GuestRepository {
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public GuestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    public record Session(long id, String tokenHash, boolean measurable, LocalDate startedOn, boolean offerShown,
                          boolean signupStarted, boolean registered) {}

    public record DiagnosisRow(LocalDateTime takenAt, String choices, String scores) {}

    public record FunnelDay(LocalDate startedOn, long started, long offerShown, long signupStarted, long registered,
                            long transferred) {}

    public void create(String hash, LocalDateTime expiry, boolean measurable) {
        jdbc.update("INSERT INTO guest_sessions (token_hash, expires_at, measurable) VALUES (?, ?, ?)",
                hash, expiry, measurable);
    }

    public Optional<Session> findActive(String hash, LocalDateTime now, boolean lock) {
        if (hash == null) return Optional.empty();
        return jdbc.query("""
                SELECT * FROM guest_sessions WHERE token_hash = ? AND expires_at > ?
                """ + (lock ? " FOR UPDATE" : ""), GuestRepository::session, hash, now).stream().findFirst();
    }

    public Optional<Session> findSignupGuestForUpdate(long userId, LocalDateTime now) {
        Optional<Long> guestId = jdbc.queryForList("SELECT guest_id FROM guest_signup_links WHERE user_id = ?",
                Long.class, userId).stream().findFirst();
        return guestId.flatMap(id -> jdbc.query("""
                SELECT * FROM guest_sessions WHERE id = ? AND expires_at > ? FOR UPDATE
                """, GuestRepository::session, id, now).stream().findFirst());
    }

    private static Session session(ResultSet row, int rowNumber) throws SQLException {
        return new Session(row.getLong("id"), row.getString("token_hash"), row.getBoolean("measurable"),
                row.getObject("started_on", LocalDate.class), row.getBoolean("offer_shown"),
                row.getBoolean("signup_started"), row.getBoolean("registered"));
    }

    public void markStarted(long guestId, LocalDate day) {
        jdbc.update("UPDATE guest_sessions SET started_on = ? WHERE id = ? AND started_on IS NULL", day, guestId);
    }

    public void markOffer(long guestId) {
        jdbc.update("UPDATE guest_sessions SET offer_shown = TRUE WHERE id = ?", guestId);
    }

    public void linkSignup(long guestId, long userId) {
        jdbc.update("INSERT INTO guest_signup_links (guest_id, user_id) VALUES (?, ?)", guestId, userId);
        jdbc.update("UPDATE guest_sessions SET signup_started = TRUE WHERE id = ?", guestId);
    }

    public void markRegistered(long guestId) {
        jdbc.update("UPDATE guest_sessions SET registered = TRUE WHERE id = ?", guestId);
    }

    public void unlinkSignup(long userId) {
        jdbc.update("DELETE FROM guest_signup_links WHERE user_id = ?", userId);
    }

    public List<Session> expiredForUpdate(LocalDateTime now) {
        return jdbc.query("""
                SELECT * FROM guest_sessions WHERE expires_at <= ? ORDER BY expires_at, id LIMIT 500 FOR UPDATE
                """, GuestRepository::session, now);
    }

    public void archiveAndDelete(Session guest, boolean registered, boolean transferred) {
        if (guest.startedOn() != null) {
            jdbc.update("""
                    INSERT INTO guest_funnel_daily (started_on, started, offer_shown, signup_started, registered, transferred)
                    VALUES (?, 1, ?, ?, ?, ?)
                    ON DUPLICATE KEY UPDATE started = started + 1, offer_shown = offer_shown + VALUES(offer_shown),
                        signup_started = signup_started + VALUES(signup_started), registered = registered + VALUES(registered),
                        transferred = transferred + VALUES(transferred)
                    """, guest.startedOn(), guest.offerShown() ? 1 : 0, guest.signupStarted() ? 1 : 0,
                    registered ? 1 : 0, transferred ? 1 : 0);
        }
        jdbc.update("DELETE FROM guest_sessions WHERE id = ?", guest.id());
    }

    public List<FunnelDay> funnel() {
        return jdbc.query("""
                SELECT started_on, SUM(started) AS started, SUM(offer_shown) AS offer_shown,
                    SUM(signup_started) AS signup_started, SUM(registered) AS registered, SUM(transferred) AS transferred
                FROM (
                    SELECT started_on, started, offer_shown, signup_started, registered, transferred FROM guest_funnel_daily
                    UNION ALL
                    SELECT started_on, 1, offer_shown, signup_started, registered, 0
                    FROM guest_sessions WHERE started_on IS NOT NULL
                ) cohorts
                GROUP BY started_on ORDER BY started_on DESC
                """, (row, rowNumber) -> new FunnelDay(row.getObject("started_on", LocalDate.class),
                row.getLong("started"), row.getLong("offer_shown"), row.getLong("signup_started"),
                row.getLong("registered"), row.getLong("transferred")));
    }

    public Map<Long, String> tagNames() {
        return jdbc.query("SELECT id, name FROM tags ORDER BY id", row -> {
            Map<Long, String> tags = new LinkedHashMap<>();
            while (row.next()) tags.put(row.getLong("id"), row.getString("name"));
            return tags;
        });
    }

    public List<Long> knownTags(Collection<Long> tagIds) {
        return named.queryForList("SELECT id FROM tags WHERE id IN (:ids) ORDER BY id", Map.of("ids", tagIds), Long.class);
    }

    public int diagnosisCount(long guestId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM guest_diagnoses WHERE guest_id = ?", Integer.class, guestId);
    }

    public void saveDiagnosis(long guestId, LocalDateTime takenAt, String choices, String scores) {
        jdbc.update("""
                INSERT INTO guest_diagnoses (guest_id, taken_at, choices_json, scores_json) VALUES (?, ?, ?, ?)
                """, guestId, takenAt, choices, scores);
    }

    public Optional<DiagnosisRow> latestDiagnosis(long guestId) {
        return jdbc.query("""
                SELECT taken_at, choices_json, scores_json FROM guest_diagnoses
                WHERE guest_id = ? ORDER BY taken_at DESC, id DESC LIMIT 1
                """, GuestRepository::diagnosis, guestId).stream().findFirst();
    }

    public List<DiagnosisRow> diagnoses(long guestId) {
        return jdbc.query("""
                SELECT taken_at, choices_json, scores_json FROM guest_diagnoses
                WHERE guest_id = ? ORDER BY taken_at, id
                """, GuestRepository::diagnosis, guestId);
    }

    private static DiagnosisRow diagnosis(ResultSet row, int rowNumber) throws SQLException {
        return new DiagnosisRow(row.getObject("taken_at", LocalDateTime.class), row.getString("choices_json"),
                row.getString("scores_json"));
    }

    public boolean sakeExists(long sakeId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM sake WHERE id = ?)",
                Boolean.class, sakeId));
    }

    public void setFavorite(long guestId, long sakeId, boolean selected, LocalDateTime now) {
        if (selected) {
            jdbc.update("""
                    INSERT INTO guest_favorites (guest_id, sake_id, created_at) VALUES (?, ?, ?)
                    ON DUPLICATE KEY UPDATE created_at = created_at
                    """, guestId, sakeId, now);
        } else {
            jdbc.update("DELETE FROM guest_favorites WHERE guest_id = ? AND sake_id = ?", guestId, sakeId);
        }
    }

    public boolean isFavorite(long guestId, long sakeId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM guest_favorites WHERE guest_id = ? AND sake_id = ?)
                """, Boolean.class, guestId, sakeId));
    }

    public List<Long> favorites(long guestId, Integer maximum) {
        if (maximum == null) {
            return jdbc.queryForList("""
                    SELECT sake_id FROM guest_favorites WHERE guest_id = ? ORDER BY created_at DESC, sake_id DESC
                    """, Long.class, guestId);
        }
        return jdbc.queryForList("""
                SELECT sake_id FROM guest_favorites WHERE guest_id = ? ORDER BY created_at DESC, sake_id DESC LIMIT ?
                """, Long.class, guestId, maximum);
    }

    public void recordSearch(long guestId, List<Long> tagIds, LocalDate today) {
        jdbc.batchUpdate("""
                INSERT INTO guest_search_interests (guest_id, tag_id, seen_on) VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE seen_on = GREATEST(seen_on, VALUES(seen_on))
                """, tagIds.stream().map(tagId -> new Object[]{guestId, tagId, today}).toList());
    }

    public Map<Long, LocalDate> searchInterests(long guestId, LocalDate since) {
        return jdbc.query("""
                SELECT tag_id, seen_on FROM guest_search_interests WHERE guest_id = ? AND seen_on >= ? ORDER BY tag_id
                """, row -> {
            Map<Long, LocalDate> interests = new LinkedHashMap<>();
            while (row.next()) interests.put(row.getLong("tag_id"), row.getObject("seen_on", LocalDate.class));
            return interests;
        }, guestId, since);
    }

    public void deleteOldSearchInterests(LocalDate since) {
        jdbc.update("DELETE FROM guest_search_interests WHERE seen_on < ?", since);
    }

    public void transferDiagnosis(long userId, LocalDateTime takenAt, List<Long> choices) {
        List<Map<String, Object>> currentChoices = named.queryForList("""
                SELECT id, question_id FROM diagnosis_choices WHERE id IN (:choices)
                """, Map.of("choices", choices));
        if (currentChoices.size() != choices.size()) {
            throw new DataIntegrityViolationException("A saved diagnosis choice is unavailable");
        }
        Map<Long, Long> questions = new LinkedHashMap<>();
        for (var choice : currentChoices) {
            questions.put(((Number) choice.get("id")).longValue(), ((Number) choice.get("question_id")).longValue());
        }
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var insert = connection.prepareStatement("INSERT INTO diagnosis_sessions (user_id, taken_at) VALUES (?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            insert.setLong(1, userId);
            insert.setObject(2, takenAt);
            return insert;
        }, key);
        long sessionId = key.getKey().longValue();
        jdbc.batchUpdate("INSERT INTO diagnosis_answers (session_id, question_id, choice_id) VALUES (?, ?, ?)",
                choices.stream().map(id -> new Object[]{sessionId, questions.get(id), id}).toList());
    }

    public void transferPreferences(long userId, Map<Long, Integer> preferences) {
        if (preferences.isEmpty()) return;
        jdbc.batchUpdate("""
                INSERT INTO user_preferences (user_id, tag_id, score) SELECT ?, id, ? FROM tags WHERE id = ?
                ON DUPLICATE KEY UPDATE score = VALUES(score)
                """, preferences.entrySet().stream().map(entry -> new Object[]{userId, entry.getValue(), entry.getKey()})
                .toList());
    }

    public boolean transferFavorites(long guestId, long userId) {
        return jdbc.update("""
                INSERT INTO favorites (user_id, sake_id, created_at)
                SELECT ?, sake_id, created_at FROM guest_favorites WHERE guest_id = ?
                ON DUPLICATE KEY UPDATE created_at = favorites.created_at
                """, userId, guestId) > 0;
    }
}
