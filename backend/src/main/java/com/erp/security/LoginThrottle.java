package com.erp.security;

import com.erp.common.ApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slows password guessing. A username is blocked per IP, so someone guessing from elsewhere can't lock the boss out of the office;
 * an IP that fails across many usernames is blocked as a whole. Counters live in memory, which suits this single-server install.
 */
@Slf4j
@Component
public class LoginThrottle {
    /** The whole office usually shares one IP, so this has to allow for several people mistyping at once. */
    private static final int IP_ATTEMPTS_FACTOR = 6;
    private static final int MAX_USERNAME_KEY = 80;

    private record Failures(int count, Instant last) {}

    private final Map<String, Failures> failures = new ConcurrentHashMap<>();
    private final int maxAttempts;
    private final Duration window;
    private final Clock clock;

    @Autowired
    public LoginThrottle(@Value("${erp.login-max-attempts}") int maxAttempts, @Value("${erp.login-lock-minutes}") int lockMinutes) {
        this(maxAttempts, lockMinutes, Clock.systemUTC());
    }

    LoginThrottle(int maxAttempts, int lockMinutes, Clock clock) {
        this.maxAttempts = maxAttempts;
        this.window = Duration.ofMinutes(lockMinutes);
        this.clock = clock;
    }

    /** Call before checking the password, so a blocked client gets no answer about it. */
    public void check(String username, String ip) {
        if (blocked(userKey(username, ip), maxAttempts) || blocked(ipKey(ip), maxAttempts * IP_ATTEMPTS_FACTOR))
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ورود به‌خاطر تلاش‌های ناموفق زیاد موقتاً بسته شد. چند دقیقه‌ی دیگر دوباره امتحان کنید.");
    }

    public void failed(String username, String ip) {
        Instant now = clock.instant();
        failures.values().removeIf(f -> expired(f, now));
        int count = record(userKey(username, ip), now);
        record(ipKey(ip), now);
        if (count == maxAttempts) log.warn("Login blocked after {} failures for a username from {}", count, ip);
    }

    public void succeeded(String username, String ip) {
        failures.remove(userKey(username, ip));
    }

    private int record(String key, Instant now) {
        return failures.merge(key, new Failures(1, now), (old, one) -> new Failures(expired(old, now) ? 1 : old.count() + 1, now)).count();
    }

    private boolean blocked(String key, int limit) {
        Failures f = failures.get(key);
        return f != null && f.count() >= limit && !expired(f, clock.instant());
    }

    private boolean expired(Failures f, Instant now) {
        return f.last().plus(window).isBefore(now);
    }

    private static String ipKey(String ip) {
        return "ip|" + ip;
    }

    private static String userKey(String username, String ip) {
        String name = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        return "user|" + ip + "|" + (name.length() > MAX_USERNAME_KEY ? name.substring(0, MAX_USERNAME_KEY) : name);
    }
}
