package com.example.demo.service;

import com.example.demo.repository.GuestRepository;
import com.example.demo.repository.GuestRepository.DiagnosisRow;
import com.example.demo.repository.GuestRepository.Session;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
public class GuestService {
    public static final int SEARCH_RELEVANCE_DAYS = 14;
    public static final int MAX_DIAGNOSES = 30;
    public static final String DIAGNOSIS_SAVE_ERROR = "このブラウザには診断を最大30件保存できます。保存情報が無効か上限に達したため、今回の結果は保存していません。結果はこの画面で確認し、好みカードを画像にできます。";
    private static final int RECOMMENDATION_FAVORITES = 8;
    private static final TypeReference<List<Long>> CHOICES = new TypeReference<>() {};
    private static final TypeReference<Map<Long, Integer>> SCORES = new TypeReference<>() {};

    private final GuestRepository guests;
    private final ObjectMapper json;
    private final boolean measurementEnabled;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public GuestService(GuestRepository guests, ObjectMapper json,
                        @Value("${app.guest.measurement-enabled:true}") boolean measurementEnabled) {
        this(guests, json, measurementEnabled, Clock.system(ZoneId.of("Asia/Tokyo")));
    }

    GuestService(GuestRepository guests, ObjectMapper json, boolean measurementEnabled, Clock clock) {
        this.guests = guests;
        this.json = json;
        this.measurementEnabled = measurementEnabled;
        this.clock = clock;
    }

    public record Diagnosis(LocalDateTime takenAt, Map<String, Integer> preferences, List<Long> choices) {}

    public record SearchSignals(Map<Long, Integer> diagnosisScores, Map<Long, LocalDate> recentTags,
                                Set<Long> favoriteIds) {}

    public record FunnelDay(LocalDate startedOn, long started, long offerShown, long signupStarted, long registered,
                            long transferred) {}

    public enum SignupTransfer {
        NO_GUEST, KEPT_IN_ORIGINAL_BROWSER, TRANSFERRED, CONSUMED_EMPTY;

        public boolean consumedCookie() {
            return this == TRANSFERRED || this == CONSUMED_EMPTY;
        }
    }

    @Transactional
    public String start(String token, boolean measurable) {
        if (active(token, false).isPresent()) return token;
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String newToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        guests.create(GuestAccess.fingerprint(newToken), LocalDateTime.now(clock).plusDays(GuestAccess.RETENTION_DAYS),
                measurable && measurementEnabled);
        return newToken;
    }

    @Transactional(readOnly = true)
    public boolean isActive(String token) {
        return active(token, false).isPresent();
    }

    @Transactional
    public boolean saveDiagnosis(String token, List<Long> choices, Map<String, Integer> preferences,
                                 LocalDateTime takenAt) {
        if (choices.isEmpty()) return false;
        return active(token, true).map(guest -> {
            // 親行をロックした同じトランザクションで件数確認と追加を行う。
            if (guests.diagnosisCount(guest.id()) >= MAX_DIAGNOSES) return false;
            Map<Long, Integer> scores = new LinkedHashMap<>();
            guests.tagNames().forEach((id, name) -> {
                Integer score = preferences.get(name);
                if (score != null) scores.put(id, score);
            });
            guests.saveDiagnosis(guest.id(), takenAt, json.writeValueAsString(choices), json.writeValueAsString(scores));
            markStarted(guest);
            return true;
        }).orElse(false);
    }

    @Transactional(readOnly = true)
    public Optional<Diagnosis> latestDiagnosis(String token) {
        return active(token, false).flatMap(guest -> guests.latestDiagnosis(guest.id())).map(row -> {
            Map<Long, String> tags = guests.tagNames();
            Map<String, Integer> preferences = new LinkedHashMap<>();
            scores(row).forEach((id, score) -> {
                String name = tags.get(id);
                if (name != null) preferences.put(name, score);
            });
            return new Diagnosis(row.takenAt(), Collections.unmodifiableMap(preferences),
                    List.copyOf(choices(row)));
        });
    }

    @Transactional
    public boolean setFavorite(String token, long sakeId, boolean selected) {
        return active(token, true).filter(guest -> guests.sakeExists(sakeId)).map(guest -> {
            guests.setFavorite(guest.id(), sakeId, selected, LocalDateTime.now(clock));
            if (selected) markStarted(guest);
            return true;
        }).orElse(false);
    }

    @Transactional(readOnly = true)
    public boolean isFavorite(String token, long sakeId) {
        return active(token, false).map(guest -> guests.isFavorite(guest.id(), sakeId)).orElse(false);
    }

    @Transactional(readOnly = true)
    public Set<Long> favorites(String token) {
        return active(token, false).map(guest -> orderedSet(guests.favorites(guest.id(), null))).orElseGet(Set::of);
    }

    @Transactional
    public boolean recordSearch(String token, Collection<Long> tagIds) {
        if (tagIds.isEmpty()) return false;
        return active(token, true).map(guest -> {
            List<Long> valid = guests.knownTags(tagIds);
            if (valid.isEmpty()) return false;
            guests.recordSearch(guest.id(), valid, LocalDate.now(clock));
            markStarted(guest);
            return true;
        }).orElse(false);
    }

    @Transactional(readOnly = true)
    public SearchSignals searchSignals(String token) {
        return active(token, false).map(guest -> new SearchSignals(
                guests.latestDiagnosis(guest.id()).map(row -> Map.copyOf(scores(row))).orElseGet(Map::of),
                Map.copyOf(guests.searchInterests(guest.id(), earliestInterestDay())),
                orderedSet(guests.favorites(guest.id(), RECOMMENDATION_FAVORITES))))
                .orElseGet(() -> new SearchSignals(Map.of(), Map.of(), Set.of()));
    }

    @Transactional
    public void markOffer(String token) {
        active(token, true).filter(Session::measurable).filter(guest -> !guest.offerShown())
                .ifPresent(guest -> guests.markOffer(guest.id()));
    }

    /** 呼び出し元の登録トランザクションに参加し、認証メール失敗時は関連付けも戻る。 */
    @Transactional
    public void startSignup(String token, long userId) {
        active(token, true).ifPresent(guest -> guests.linkSignup(guest.id(), userId));
    }

    /** 検証済みの登録処理からのみ呼ぶ。同じトランザクション内でコピー・元データ失効を完了する。 */
    @Transactional
    public SignupTransfer completeSignup(String token, long userId) {
        return guests.findSignupGuestForUpdate(userId, LocalDateTime.now(clock)).map(guest -> {
            if (!guest.tokenHash().equals(GuestAccess.fingerprint(token))) {
                guests.markRegistered(guest.id());
                guests.unlinkSignup(userId);
                return SignupTransfer.KEPT_IN_ORIGINAL_BROWSER;
            }

            Map<Long, Integer> preferences = new LinkedHashMap<>();
            List<DiagnosisRow> diagnoses = guests.diagnoses(guest.id());
            for (DiagnosisRow diagnosis : diagnoses) {
                guests.transferDiagnosis(userId, diagnosis.takenAt(), choices(diagnosis));
                preferences.putAll(scores(diagnosis));
            }
            guests.transferPreferences(userId, preferences);
            boolean hadFavorites = guests.transferFavorites(guest.id(), userId);
            boolean copied = !diagnoses.isEmpty() || hadFavorites;
            guests.archiveAndDelete(guest, true, copied);
            return copied ? SignupTransfer.TRANSFERRED : SignupTransfer.CONSUMED_EMPTY;
        }).orElse(SignupTransfer.NO_GUEST);
    }

    @Transactional(readOnly = true)
    public List<FunnelDay> funnel() {
        return guests.funnel().stream().map(day -> new FunnelDay(day.startedOn(), day.started(), day.offerShown(),
                day.signupStarted(), day.registered(), day.transferred())).toList();
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 3_600_000)
    @Transactional
    public void cleanExpired() {
        for (Session guest : guests.expiredForUpdate(LocalDateTime.now(clock))) {
            guests.archiveAndDelete(guest, guest.registered(), false);
        }
        guests.deleteOldSearchInterests(earliestInterestDay());
    }

    private Optional<Session> active(String token, boolean lock) {
        return guests.findActive(GuestAccess.fingerprint(token), LocalDateTime.now(clock), lock);
    }

    private void markStarted(Session guest) {
        if (guest.measurable() && guest.startedOn() == null) guests.markStarted(guest.id(), LocalDate.now(clock));
    }

    private LocalDate earliestInterestDay() {
        return LocalDate.now(clock).minusDays(SEARCH_RELEVANCE_DAYS - 1);
    }

    private Map<Long, Integer> scores(DiagnosisRow row) {
        return json.readValue(row.scores(), SCORES);
    }

    private List<Long> choices(DiagnosisRow row) {
        return json.readValue(row.choices(), CHOICES);
    }

    private static Set<Long> orderedSet(List<Long> rows) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(rows));
    }
}
