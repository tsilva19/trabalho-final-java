package persistence

import (
	"context"
	"errors"
	"math/big"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type PaymentRepositoryAdapter struct {
	pool *pgxpool.Pool
}

func NewPaymentRepository(pool *pgxpool.Pool) portout.PaymentRepository {
	return &PaymentRepositoryAdapter{pool: pool}
}

func (r *PaymentRepositoryAdapter) Save(ctx context.Context, payment *model.Payment) (*model.Payment, error) {
	amount, _ := payment.Amount().Amount().Float64()
	currency := payment.Amount().Currency()

	var gwID *string
	if gw := payment.GatewayPaymentID(); gw != "" {
		gwID = &gw
	}

	_, err := r.pool.Exec(ctx, `
		INSERT INTO payments (id, order_id, amount, currency, status, gateway_payment_id, created_at, updated_at, version)
		VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9)
		ON CONFLICT (id) DO UPDATE
		SET status=$5, gateway_payment_id=$6, updated_at=$8, version=payments.version+1
		WHERE payments.version=$9`,
		payment.ID(), payment.OrderID(), amount, currency,
		string(payment.Status()), gwID,
		payment.CreatedAt(), payment.UpdatedAt(), payment.Version())
	if err != nil {
		return nil, err
	}

	return r.FindByID(ctx, payment.ID())
}

func (r *PaymentRepositoryAdapter) FindByID(ctx context.Context, id uuid.UUID) (*model.Payment, error) {
	row := r.pool.QueryRow(ctx, `
		SELECT id, order_id, amount, currency, status, gateway_payment_id, created_at, updated_at, version
		FROM payments WHERE id=$1`, id)

	var (
		paymentID, orderID  uuid.UUID
		amount              float64
		currency            string
		statusStr           string
		gwID                *string
		createdAt, updatedAt time.Time
		version             int
	)
	if err := row.Scan(&paymentID, &orderID, &amount, &currency, &statusStr, &gwID,
		&createdAt, &updatedAt, &version); err != nil {
		if errors.Is(err, pgx.ErrNoRows) {
			return nil, nil
		}
		return nil, err
	}

	rat := new(big.Rat).SetFloat64(amount)
	money, err := model.NewMoney(rat, currency)
	if err != nil {
		return nil, err
	}

	gwPaymentID := ""
	if gwID != nil {
		gwPaymentID = *gwID
	}

	return model.ReconstitutePayment(paymentID, orderID, money, model.PaymentStatus(statusStr),
		gwPaymentID, createdAt, updatedAt, version), nil
}
