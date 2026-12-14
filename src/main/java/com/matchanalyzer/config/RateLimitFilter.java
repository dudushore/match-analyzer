package com.matchanalyzer.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rate limiter leve em memoria por IP para os endpoints POST /api/analysis/**,
 * protegendo a cota das APIs externas (Gemini / HenrikDev) contra abuso.
 */
@Slf4j
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MILLIS = 60_000L;
    private static final int MAX_TRACKED_IPS = 5_000;

    private final int maxRequestsPerMinute;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Deque<Long>> requestLogs = new ConcurrentHashMap<>();

    public RateLimitFilter(
            @Value("${app.rate-limit.max-requests-per-minute:10}") int maxRequestsPerMinute,
            ObjectMapper objectMapper) {
        this.maxRequestsPerMinute = maxRequestsPerMinute;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (maxRequestsPerMinute <= 0) {
            return true;
        }
        return !HttpMethod.POST.matches(request.getMethod())
                || !request.getRequestURI().startsWith("/api/analysis");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String clientIp = request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
        long now = System.currentTimeMillis();

        if (requestLogs.size() > MAX_TRACKED_IPS) {
            evictExpiredEntries(now);
        }

        Deque<Long> timestamps = requestLogs.computeIfAbsent(clientIp, k -> new ArrayDeque<>());
        long retryAfterSeconds = 0;

        synchronized (timestamps) {
            pruneOld(timestamps, now);
            if (timestamps.size() >= maxRequestsPerMinute) {
                long oldest = timestamps.peekFirst();
                long remainingMs = Math.max(1_000L, WINDOW_MILLIS - (now - oldest));
                retryAfterSeconds = (remainingMs + 999L) / 1_000L;
            } else {
                timestamps.addLast(now);
            }
        }

        if (retryAfterSeconds > 0) {
            log.warn("Rate limit atingido para IP {} ({} req/min). Retry-After={}s",
                    clientIp, maxRequestsPerMinute, retryAfterSeconds);
            writeTooManyRequests(response, retryAfterSeconds);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private void writeTooManyRequests(HttpServletResponse response, long retryAfterSeconds) throws IOException {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(
                HttpStatus.TOO_MANY_REQUESTS,
                "Limite de " + maxRequestsPerMinute + " análises por minuto atingido. "
                        + "Aguarde " + retryAfterSeconds + "s e tente novamente.");
        detail.setTitle("Too Many Requests");

        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        objectMapper.writeValue(response.getWriter(), detail);
    }

    private static void pruneOld(Deque<Long> timestamps, long now) {
        long cutoff = now - WINDOW_MILLIS;
        while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
            timestamps.pollFirst();
        }
    }

    private void evictExpiredEntries(long now) {
        requestLogs.entrySet().removeIf(entry -> {
            synchronized (entry.getValue()) {
                pruneOld(entry.getValue(), now);
                return entry.getValue().isEmpty();
            }
        });
    }
}
