package persistence

import (
	"context"
	"errors"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

const idempotencyTTL = 24 * time.Hour

type IdempotencyRepositoryAdapter struct {
	pool *pgxpool.Pool
}

func NewIdempotencyRepository(pool *pgxpool.Pool) portout.IdempotencyRepository {
	return &IdempotencyRepositoryAdapter{pool: pool}
}

func (r *IdempotencyRepositoryAdapter) FindResult(ctx context.Context, key string) (string, bool, error) {
	var result string
	err := r.pool.QueryRow(ctx, `
		SELECT result FROM idempotency_keys
		WHERE idempotency_key=$1 AND expires_at > NOW()`, key).Scan(&result)
	if err != nil {
		if errors.Is(err, pgx.ErrNoRows) {
			return "", false, nil
		}
		return "", false, err
	}
	return result, true, nil
}

func (r *IdempotencyRepositoryAdapter) SaveResult(ctx context.Context, key, result string) error {
	now := time.Now().UTC()
	_, err := r.pool.Exec(ctx, `
		INSERT INTO idempotency_keys (idempotency_key, result, created_at, expires_at)
		VALUES ($1, $2, $3, $4)
		ON CONFLICT (idempotency_key) DO NOTHING`,
		key, result, now, now.Add(idempotencyTTL))
	return err
}

func (r *IdempotencyRepositoryAdapter) IsAlreadyProcessed(ctx context.Context, key string) (bool, error) {
	_, found, err := r.FindResult(ctx, key)
	return found, err
}
