package br.com.marketplace.orderservice.infrastructure.adapter.in.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;

/**
 * Enforces per-client-IP rate limiting using Resilience4j.
 *
 * One RateLimiter instance is created per IP on first request and cached inside the
 * RateLimiterRegistry. All instances share the "default" ratelimiter config defined
 * in application.yml (100 req/min by default).
 *
 * NOTE: for production deployments behind multiple instances, this in-process approach
 * should be replaced with a distributed counter (Redis + Bucket4j).
 */
public class RateLimitingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitingFilter.class);

    private final RateLimiterRegistry rateLimiterRegistry;
    private final ObjectMapper objectMapper;

    public RateLimitingFilter(RateLimiterRegistry rateLimiterRegistry, ObjectMapper objectMapper) {
        this.rateLimiterRegistry = rateLimiterRegistry;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String clientIp = extractClientIp(request);
        RateLimiter limiter = rateLimiterRegistry.rateLimiter("ip_" + sanitize(clientIp));

        if (limiter.acquirePermission()) {
            filterChain.doFilter(request, response);
        } else {
            log.warn("Rate limit exceeded — ip={} uri={}", clientIp, request.getRequestURI());
            writeTooManyRequests(response);
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/swagger-ui")
                || path.startsWith("/v3/api-docs")
                || path.startsWith("/actuator");
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            // X-Forwarded-For can be a comma-separated chain; the leftmost is the real client
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    // IPv6 colons and IPv4 dots are not valid in Resilience4j instance names
    private String sanitize(String ip) {
        return ip.replace('.', '_').replace(':', '_');
    }

    private void writeTooManyRequests(HttpServletResponse response) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.TOO_MANY_REQUESTS,
                "Rate limit exceeded. Maximum 100 requests per minute per client IP.");
        problem.setType(URI.create("/errors/rate-limit-exceeded"));
        problem.setTitle("Too Many Requests");

        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader("Retry-After", "60");
        objectMapper.writeValue(response.getWriter(), problem);
    }
}
