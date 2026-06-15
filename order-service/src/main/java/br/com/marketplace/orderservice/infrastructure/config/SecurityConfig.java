package br.com.marketplace.orderservice.infrastructure.config;

import br.com.marketplace.orderservice.infrastructure.adapter.in.web.RateLimitingFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;
import java.net.URI;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final String[] PUBLIC_PATHS = {
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/v3/api-docs/**",
            "/actuator/health",
            "/actuator/info"
    };

    private final ObjectMapper objectMapper;
    private final RateLimiterRegistry rateLimiterRegistry;

    public SecurityConfig(ObjectMapper objectMapper, RateLimiterRegistry rateLimiterRegistry) {
        this.objectMapper = objectMapper;
        this.rateLimiterRegistry = rateLimiterRegistry;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                // ── Security headers ──────────────────────────────────────────
                .headers(headers -> headers
                        // X-Content-Type-Options: nosniff — prevents MIME-type sniffing
                        .contentTypeOptions(Customizer.withDefaults())
                        // X-Frame-Options: DENY — blocks clickjacking via iframes
                        .frameOptions(frame -> frame.deny())
                        // Strict-Transport-Security — enforces HTTPS for 1 year (sent only on HTTPS)
                        .httpStrictTransportSecurity(hsts -> hsts
                                .includeSubDomains(true)
                                .maxAgeInSeconds(31_536_000)
                                .preload(false))
                        // Referrer-Policy — avoids leaking full URL in Referer header
                        .referrerPolicy(referrer -> referrer
                                .policy(org.springframework.security.web.header.writers
                                        .ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        // Permissions-Policy — disables browser APIs this API server never uses
                        .permissionsPolicy(permissions -> permissions
                                .policy("camera=(), microphone=(), geolocation=(), payment=()")))

                // ── Rate limiting (per client IP, 100 req/min) ────────────────
                .addFilterBefore(
                        new RateLimitingFilter(rateLimiterRegistry, objectMapper),
                        UsernamePasswordAuthenticationFilter.class)

                // ── 401 / 403 as RFC 7807 ─────────────────────────────────────
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, res, e) ->
                                writeProblem(res, HttpStatus.UNAUTHORIZED, "unauthorized",
                                        "Authentication required — provide a valid Bearer token"))
                        .accessDeniedHandler((req, res, e) ->
                                writeProblem(res, HttpStatus.FORBIDDEN, "forbidden",
                                        "Insufficient scope to perform this operation")))

                // ── Endpoint authorization ────────────────────────────────────
                .authorizeHttpRequests(auth -> auth
                        // public
                        .requestMatchers(PUBLIC_PATHS).permitAll()

                        // orders
                        .requestMatchers(HttpMethod.GET, "/api/v1/orders/**")
                                .hasAuthority("SCOPE_orders:read")
                        .requestMatchers(HttpMethod.POST, "/api/v1/orders/**")
                                .hasAuthority("SCOPE_orders:write")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/orders/**")
                                .hasAuthority("SCOPE_orders:write")

                        // payments
                        .requestMatchers(HttpMethod.GET, "/api/v1/payments/**")
                                .hasAuthority("SCOPE_payments:read")
                        .requestMatchers(HttpMethod.POST, "/api/v1/payments/**")
                                .hasAuthority("SCOPE_payments:write")

                        // remaining actuator endpoints require authentication
                        .requestMatchers("/actuator/**").authenticated()

                        .anyRequest().authenticated()
                )

                // ── OAuth2 Resource Server (JWT) ──────────────────────────────
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint((req, res, e) ->
                                writeProblem(res, HttpStatus.UNAUTHORIZED, "unauthorized",
                                        "Authentication required — provide a valid Bearer token")));

        return http.build();
    }

    /**
     * Extracts scopes from the JWT {@code scope} claim (space-separated, Keycloak convention)
     * and maps them to Spring Security authorities with the {@code SCOPE_} prefix.
     * Example: "orders:read orders:write" → [SCOPE_orders:read, SCOPE_orders:write]
     */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter scopeConverter = new JwtGrantedAuthoritiesConverter();
        scopeConverter.setAuthoritiesClaimName("scope");
        scopeConverter.setAuthorityPrefix("SCOPE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(scopeConverter);
        return converter;
    }

    private void writeProblem(HttpServletResponse response,
                               HttpStatus status,
                               String slug,
                               String detail) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("/errors/" + slug));
        problem.setTitle(status.getReasonPhrase());

        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), problem);
    }
}
