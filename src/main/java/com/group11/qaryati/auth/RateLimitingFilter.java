package com.group11.qaryati.auth;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import com.group11.qaryati.common.SecurityErrors;
import com.group11.qaryati.config.QaryatiProperties;

/**
 * Bounded per-client fixed-window rate limiter protecting auth endpoints, external Wikidata calls,
 * and search/map endpoints when {@code qaryati.rate-limit.enabled=true}.
 */
@Component
public class RateLimitingFilter extends OncePerRequestFilter {

    static final int MAX_BUCKETS = 10_000;

    private enum Tier {
        AUTH, EXTERNAL, SEARCH, COMMUNITY, PHOTO
    }

    private static final class WindowCounter {
        long epochMinute;
        int count;

        synchronized boolean tryAcquire(long currentMinute, int limit) {
            if (epochMinute != currentMinute) {
                epochMinute = currentMinute;
                count = 0;
            }
            if (count >= limit) {
                return false;
            }
            count++;
            return true;
        }
    }

    private final QaryatiProperties properties;
    private final Clock clock;
    private final ConcurrentHashMap<String, WindowCounter> buckets = new ConcurrentHashMap<>();

    @Autowired
    public RateLimitingFilter(QaryatiProperties properties) {
        this(properties, Clock.systemUTC());
    }

    RateLimitingFilter(QaryatiProperties properties, Clock clock) {
        this.properties = properties != null ? properties : QaryatiProperties.defaults();
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.rateLimit().enabled()) {
            return true;
        }
        String path = request.getRequestURI();
        return path == null || !path.startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        Tier tier = classify(request.getMethod(), request.getRequestURI());
        if (tier == null) {
            chain.doFilter(request, response);
            return;
        }

        int limit = switch (tier) {
            case AUTH -> properties.rateLimit().authPerMinute();
            case EXTERNAL -> properties.rateLimit().externalPerMinute();
            case SEARCH, COMMUNITY -> properties.rateLimit().searchPerMinute();
            case PHOTO -> 12;
        };

        Instant now = clock.instant();
        long epochMinute = now.getEpochSecond() / 60L;
        String key = tier.name() + ':' + clientIp(request);
        if (buckets.size() >= MAX_BUCKETS && !buckets.containsKey(key)) {
            pruneStale(epochMinute);
        }
        WindowCounter counter = buckets.computeIfAbsent(key, ignored -> new WindowCounter());
        if (!counter.tryAcquire(epochMinute, limit)) {
            long retryAfter = Math.max(1L, 60L - (now.getEpochSecond() % 60L));
            response.setHeader("Retry-After", Long.toString(retryAfter));
            SecurityErrors.write(request, response, 429, "Rate limit exceeded; retry later");
            return;
        }
        chain.doFilter(request, response);
    }

    private Tier classify(String method, String path) {
        if ("POST".equalsIgnoreCase(method) && (path.equals("/api/v1/photo-submissions")
                || path.startsWith("/api/v1/photo-submissions/"))) return Tier.PHOTO;
        if ("POST".equalsIgnoreCase(method)
                && ("/api/v1/auth/login".equals(path) || "/api/v1/auth/register".equals(path))) {
            return Tier.AUTH;
        }
        if (path.startsWith("/api/v1/edit-requests/evidence/")) {
            return Tier.EXTERNAL;
        }
        if (path.startsWith("/api/v1/community/") || path.startsWith("/api/v1/admin/community/")) {
            return Tier.COMMUNITY;
        }
        if ("GET".equalsIgnoreCase(method)
                && (path.startsWith("/api/v1/villages") || "/api/v1/statistics/overview".equals(path))) {
            return Tier.SEARCH;
        }
        return null;
    }

    private static String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        return remote != null && !remote.isBlank() ? remote : "unknown";
    }

    private void pruneStale(long currentMinute) {
        Iterator<Map.Entry<String, WindowCounter>> it = buckets.entrySet().iterator();
        while (it.hasNext() && buckets.size() >= MAX_BUCKETS) {
            Map.Entry<String, WindowCounter> entry = it.next();
            WindowCounter counter = entry.getValue();
            synchronized (counter) {
                if (counter.epochMinute < currentMinute) {
                    it.remove();
                }
            }
        }
        if (buckets.size() >= MAX_BUCKETS) {
            buckets.clear();
        }
    }

    void resetBuckets() {
        buckets.clear();
    }
}
