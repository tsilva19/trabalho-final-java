package web

import (
	"context"
	"encoding/json"
	"fmt"
	"log/slog"
	"net/http"
	"strings"
	"time"

	"github.com/go-chi/chi/v5/middleware"
	"github.com/lestrrat-go/jwx/v2/jwk"
	"github.com/lestrrat-go/jwx/v2/jwt"
)

type contextKey string

const CorrelationIDKey contextKey = "correlationId"

// CorrelationID injects or generates a correlation ID per request.
func CorrelationID(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		id := r.Header.Get("X-Correlation-ID")
		if id == "" {
			id = middleware.GetReqID(r.Context())
		}
		ctx := context.WithValue(r.Context(), CorrelationIDKey, id)
		w.Header().Set("X-Correlation-ID", id)
		next.ServeHTTP(w, r.WithContext(ctx))
	})
}

// Logger logs each request with method, path, status and duration.
func Logger(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		start := time.Now()
		ww := middleware.NewWrapResponseWriter(w, r.ProtoMajor)
		next.ServeHTTP(ww, r)
		slog.Info("http request",
			"method", r.Method,
			"path", r.URL.Path,
			"status", ww.Status(),
			"duration_ms", time.Since(start).Milliseconds(),
		)
	})
}

// JWTAuth validates Bearer tokens against the JWKS endpoint.
// When jwksURL is empty the middleware is skipped (useful for local dev).
func JWTAuth(jwksURL string) func(http.Handler) http.Handler {
	if jwksURL == "" {
		return func(next http.Handler) http.Handler { return next }
	}

	cache := jwk.NewCache(context.Background())
	_ = cache.Register(jwksURL, jwk.WithMinRefreshInterval(15*time.Minute))
	_, _ = cache.Refresh(context.Background(), jwksURL)

	return func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			header := r.Header.Get("Authorization")
			if !strings.HasPrefix(header, "Bearer ") {
				writeProblem(w, http.StatusUnauthorized, "unauthorized", "missing or invalid Authorization header", nil)
				return
			}
			tokenStr := strings.TrimPrefix(header, "Bearer ")

			keySet, err := cache.Get(context.Background(), jwksURL)
			if err != nil {
				slog.Error("failed to fetch JWKS", "error", err)
				writeProblem(w, http.StatusUnauthorized, "unauthorized", "could not validate token", nil)
				return
			}

			_, err = jwt.Parse([]byte(tokenStr), jwt.WithKeySet(keySet), jwt.WithValidate(true))
			if err != nil {
				writeProblem(w, http.StatusUnauthorized, "unauthorized", fmt.Sprintf("invalid token: %s", err), nil)
				return
			}

			next.ServeHTTP(w, r)
		})
	}
}

// HealthHandler returns a simple liveness probe.
func HealthHandler(w http.ResponseWriter, _ *http.Request) {
	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(map[string]string{"status": "UP"})
}
