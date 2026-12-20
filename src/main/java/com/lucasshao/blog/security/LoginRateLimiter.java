package com.lucasshao.blog.security;

import com.lucasshao.blog.config.BlogProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class LoginRateLimiter {

    private final BlogProperties properties;
    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();

    public LoginRateLimiter(BlogProperties properties) {
        this.properties = properties;
    }

    public boolean isLocked(String clientIp) {
        Attempt attempt = attempts.get(clientIp);
        if (attempt == null) {
            return false;
        }
        if (attempt.lockedUntil != null && Instant.now().isBefore(attempt.lockedUntil)) {
            return true;
        }
        if (attempt.lockedUntil != null && Instant.now().isAfter(attempt.lockedUntil)) {
            attempts.remove(clientIp);
        }
        return false;
    }

    public void onFailure(String clientIp) {
        attempts.compute(clientIp, (key, current) -> {
            Attempt attempt = current == null ? new Attempt() : current;
            if (attempt.lockedUntil != null && Instant.now().isBefore(attempt.lockedUntil)) {
                return attempt;
            }
            if (attempt.lockedUntil != null && Instant.now().isAfter(attempt.lockedUntil)) {
                attempt = new Attempt();
            }
            attempt.failures++;
            if (attempt.failures >= properties.getLogin().getMaxFailures()) {
                attempt.lockedUntil = Instant.now().plus(Duration.ofMinutes(properties.getLogin().getLockMinutes()));
            }
            return attempt;
        });
    }

    public void onSuccess(String clientIp) {
        attempts.remove(clientIp);
    }

    public void clear() {
        attempts.clear();
    }

    private static final class Attempt {
        private int failures;
        private Instant lockedUntil;
    }
}
