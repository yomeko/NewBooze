package com.example.demo.security;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/** 入力内容やメールアドレス、IP、認証情報はログにも通知にも出さない。 */
public final class SecurityEvents implements AutoCloseable {
    static final Logger LOG = LoggerFactory.getLogger("newbooze.security");
    private final Clock clock;
    private final JavaMailSender sender;
    private final String from;
    private final String recipient;
    private final Map<String, Failures> failures = new HashMap<>();
    private long nextAlert;
    private final ThreadPoolExecutor queue = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2), Thread.ofPlatform().daemon(true).name("security-alert").factory());
    private record Failures(long expires, int count) {}

    public SecurityEvents(Clock clock, JavaMailSender sender, String from, String recipient) {
        this.clock = clock;
        this.sender = sender;
        this.from = from;
        this.recipient = recipient;
    }

    public void login(CustomUserDetails user) {
        LOG.info("event=LOGIN_SUCCESS actor={} admin={}", user.getUserId(),
                user.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")));
    }

    public synchronized void failed(String address, String account) {
        long now = clock.millis();
        LOG.info("event=LOGIN_FAILED");
        boolean repeated = increment("ip:" + address, now);
        if (account != null && !account.isBlank()) {
            repeated |= increment("login:" + AuthenticationRateLimiter.normalizeLoginId(account), now);
        }
        if (repeated) alert("LOGIN_FAILURES");
    }

    private boolean increment(String value, long now) {
        String key = AuthenticationRateLimiter.hash(value);
        Failures old = failures.get(key);
        if (old == null && failures.size() >= 20000) {
            failures.values().removeIf(item -> item.expires() <= now);
            if (failures.size() >= 20000) return true;
        }
        var current = old == null || old.expires() <= now
                ? new Failures(now + 300000, 1) : new Failures(old.expires(), old.count() + 1);
        failures.put(key, current);
        return current.count() == 5;
    }

    public synchronized void alert(String event) {
        long now = clock.millis();
        if (now < nextAlert) return;
        nextAlert = now + 300000;
        LOG.warn("event={} notification={}", event, recipient.isBlank() || sender == null ? "LOG_ONLY" : "QUEUED");
        if (recipient.isBlank() || sender == null) return;
        queue.execute(() -> {
            var mail = new SimpleMailMessage();
            mail.setTo(recipient);
            mail.setFrom(from);
            mail.setSubject("【一升の出会い】セキュリティ通知");
            mail.setText("認証の失敗が繰り返されたか、操作回数の上限に達しました。監査ログを確認してください。事象 " + event);
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    sender.send(mail);
                    LOG.info("event=ALERT_SENT");
                    return;
                } catch (RuntimeException ex) {
                    if (attempt == 2) break;
                    try { Thread.sleep(1000L << attempt); }
                    catch (InterruptedException stop) { Thread.currentThread().interrupt(); return; }
                }
            }
            LOG.warn("event=ALERT_DELIVERY_FAILED");
        });
    }

    @Override public void close() { queue.shutdown(); }
}
