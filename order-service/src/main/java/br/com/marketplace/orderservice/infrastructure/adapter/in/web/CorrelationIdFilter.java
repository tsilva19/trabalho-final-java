package br.com.marketplace.orderservice.infrastructure.adapter.in.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Propagates a correlation ID across the entire request lifecycle via SLF4J MDC.
 *
 * Reads X-Correlation-ID from the incoming request. Generates a UUID when absent.
 * The ID is:
 *   - stored in MDC as "correlationId" → appears automatically in every log line
 *   - echoed back in the response header X-Correlation-ID → lets callers trace requests
 *
 * Runs at HIGHEST_PRECEDENCE so correlationId is present even in Spring Security
 * and rate-limiting log messages.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    static final String HEADER_NAME = "X-Correlation-ID";
    static final String MDC_KEY     = "correlationId";
    static final String MDC_METHOD  = "httpMethod";
    static final String MDC_PATH    = "httpPath";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String correlationId = resolveCorrelationId(request);

        MDC.put(MDC_KEY,    correlationId);
        MDC.put(MDC_METHOD, request.getMethod());
        MDC.put(MDC_PATH,   request.getRequestURI());

        // Echo back so callers can correlate response to their request
        response.setHeader(HEADER_NAME, correlationId);

        try {
            chain.doFilter(request, response);
        } finally {
            // Always clear MDC — the thread may be reused by the pool for another request
            MDC.remove(MDC_KEY);
            MDC.remove(MDC_METHOD);
            MDC.remove(MDC_PATH);
        }
    }

    private String resolveCorrelationId(HttpServletRequest request) {
        String header = request.getHeader(HEADER_NAME);
        if (header != null && !header.isBlank()) {
            // Truncate to 64 chars to prevent MDC log injection via an oversized header
            return header.length() <= 64 ? header : header.substring(0, 64);
        }
        return UUID.randomUUID().toString();
    }
}
