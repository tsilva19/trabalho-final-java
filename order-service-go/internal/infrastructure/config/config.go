package config

import (
	"fmt"
	"os"
)

type Config struct {
	DatabaseURL    string
	WiremockURL    string
	JWTIssuerURI   string
	ServerPort     string
	JWKSEndpoint   string
}

func Load() (*Config, error) {
	dbURL := getEnv("DATABASE_URL", "")
	if dbURL == "" {
		host := getEnv("DB_HOST", "localhost")
		port := getEnv("DB_PORT", "5432")
		user := getEnv("DB_USERNAME", "order_user")
		pass := getEnv("DB_PASSWORD", "secret")
		dbName := getEnv("DB_NAME", "orderdb")
		dbURL = fmt.Sprintf("postgres://%s:%s@%s:%s/%s?sslmode=disable", user, pass, host, port, dbName)
	}

	issuer := getEnv("JWT_ISSUER_URI", "")
	jwksEndpoint := ""
	if issuer != "" {
		jwksEndpoint = issuer + "/protocol/openid-connect/certs"
	}

	return &Config{
		DatabaseURL:  dbURL,
		WiremockURL:  getEnv("WIREMOCK_BASE_URL", "http://localhost:9090"),
		JWTIssuerURI: issuer,
		JWKSEndpoint: jwksEndpoint,
		ServerPort:   getEnv("SERVER_PORT", "8080"),
	}, nil
}

func getEnv(key, defaultVal string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return defaultVal
}
