package in.gov.nmc.eauction.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * CERT-In / STQC rate-limiting filter for authentication, OTP, and bidding routes.
 * Uses Redis counters with an in-memory fallback when Redis is unavailable.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {
    private static final long WINDOW_SECONDS = 60L;

    private final StringRedisTemplate redis;
    private final boolean enabled;
    private final int authPerMinute;
    private final int bidsPerMinute;
    private final Map<String, WindowCounter> localCounters = new ConcurrentHashMap<>();

    public RateLimitFilter(
            StringRedisTemplate redis,
            @Value("${app.rate-limit.enabled:true}") boolean enabled,
            @Value("${app.rate-limit.auth-per-minute:15}") int authPerMinute,
            @Value("${app.rate-limit.bids-per-minute:60}") int bidsPerMinute) {
        this.redis = redis;
        this.enabled = enabled;
        this.authPerMinute = authPerMinute;
        this.bidsPerMinute = bidsPerMinute;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!enabled) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        String bucket = null;
        int limit = 0;

        if (path.startsWith("/api/v1/auth/") && !"GET".equalsIgnoreCase(request.getMethod())) {
            bucket = "auth";
            limit = authPerMinute;
        } else if (path.startsWith("/api/v1/bids") && !"GET".equalsIgnoreCase(request.getMethod())) {
            bucket = "bids";
            limit = bidsPerMinute;
        }

        if (bucket == null) {
            filterChain.doFilter(request, response);
            return;
        }

        String clientIp = extractIp(request);
        long count = incrementCounter("rl:" + bucket + ":" + clientIp);
        if (count > limit) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setHeader("Retry-After", String.valueOf(WINDOW_SECONDS));
            response.getWriter().write(
                    "{\"statusCode\":429,\"message\":\"Too many requests. Please wait 60 seconds and try again.\"}");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private long incrementCounter(String key) {
        try {
            Long val = redis.opsForValue().increment(key);
            if (val != null && val == 1L) {
                redis.expire(key, Duration.ofSeconds(WINDOW_SECONDS));
            }
            if (val != null) {
                return val;
            }
        } catch (Exception ignored) {
            // Fall back to process-local sliding window if Redis is unreachable
        }

        long now = System.currentTimeMillis();
        WindowCounter counter = localCounters.compute(key, (k, existing) -> {
            if (existing == null || now - existing.windowStartMs >= WINDOW_SECONDS * 1000L) {
                return new WindowCounter(now, new AtomicInteger(1));
            }
            existing.count.incrementAndGet();
            return existing;
        });
        return counter.count.get();
    }

    private String extractIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) {
            return fwd.split(",")[0].trim();
        }
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "127.0.0.1";
    }

    private record WindowCounter(long windowStartMs, AtomicInteger count) {}
}
