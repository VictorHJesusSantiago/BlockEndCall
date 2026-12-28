package com.blockendcall.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long MINUTE = 60_000_000_000L;
    private static final int MAX_TRACKED_BUCKETS = 20_000;
    private static final Rule NUMBER_CHECK = new Rule("number-check", 60, MINUTE);
    private static final Rule LOGIN = new Rule("login", 10, MINUTE);
    private static final Rule REGISTER = new Rule("register", 5, MINUTE);
    private static final Rule RECOVERY = new Rule("account-recovery", 10, MINUTE);

    private final Map<String, Window> requestLog = new ConcurrentHashMap<>();
    private final Object bucketCreationLock = new Object();

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {

        Rule rule = ruleFor(req.getRequestURI());
        if (rule != null && !allow(req.getRemoteAddr(), rule, System.nanoTime())) {
            res.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            res.setHeader("Retry-After", "60");
            res.setContentType(MediaType.APPLICATION_JSON_VALUE);
            res.setCharacterEncoding("UTF-8");
            res.getWriter().write("{\"success\":false,\"message\":\"Too many requests, please wait\"}");
            return;
        }
        chain.doFilter(req, res);
    }

    private Rule ruleFor(String uri) {
        if (uri.equals("/api/v1/auth/login")) return LOGIN;
        if (uri.equals("/api/v1/auth/register")) return REGISTER;
        if (uri.equals("/api/v1/auth/forgot-password")
                || uri.equals("/api/v1/auth/reset-password")
                || uri.equals("/api/v1/auth/verify-email")) return RECOVERY;
        if (uri.equals("/api/v1/numbers/check-batch")
                || uri.startsWith("/api/v1/numbers/check/")
                || uri.startsWith("/api/v1/numbers/check-enhanced/")) return NUMBER_CHECK;
        return null;
    }

    private boolean allow(String ip, Rule rule, long now) {
        String key = ip + '\u0000' + rule.name();
        Window window = requestLog.get(key);
        if (window == null) {
            synchronized (bucketCreationLock) {
                window = requestLog.get(key);
                if (window == null) {
                    requestLog.entrySet().removeIf(entry -> entry.getValue().isExpired(now));
                    if (requestLog.size() >= MAX_TRACKED_BUCKETS) return false;
                    window = new Window();
                    requestLog.put(key, window);
                }
            }
        }
        return window.allow(now, rule.limit(), rule.windowNanos());
    }

    private record Rule(String name, int limit, long windowNanos) { }

    private static final class Window {
        private final Deque<Long> requestTimes = new ArrayDeque<>();

        synchronized boolean allow(long now, int limit, long windowNanos) {
            discardExpired(now, windowNanos);
            if (requestTimes.size() >= limit) return false;
            requestTimes.addLast(now);
            return true;
        }

        synchronized boolean isExpired(long now) {
            discardExpired(now, MINUTE);
            return requestTimes.isEmpty();
        }

        private void discardExpired(long now, long windowNanos) {
            while (!requestTimes.isEmpty() && now - requestTimes.peekFirst() >= windowNanos) {
                requestTimes.removeFirst();
            }
        }
    }
}
