package persistence

import (
	"context"
	"errors"
	"math/big"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type OrderRepositoryAdapter struct {
	pool *pgxpool.Pool
}

func NewOrderRepository(pool *pgxpool.Pool) portout.OrderRepository {
	return &OrderRepositoryAdapter{pool: pool}
}

func (r *OrderRepositoryAdapter) Save(ctx context.Context, order *model.Order) (*model.Order, error) {
	tx, err := r.pool.Begin(ctx)
	if err != nil {
		return nil, err
	}
	defer func() { _ = tx.Rollback(ctx) }()

	var existing bool
	err = tx.QueryRow(ctx, `SELECT EXISTS(SELECT 1 FROM orders WHERE id=$1)`, order.ID()).Scan(&existing)
	if err != nil {
		return nil, err
	}

	if existing {
		_, err = tx.Exec(ctx, `
			UPDATE orders
			SET status=$1, payment_attempts=$2, updated_at=$3, version=version+1
			WHERE id=$4 AND version=$5`,
			string(order.Status()),
			order.PaymentAttempts(),
			order.UpdatedAt(),
			order.ID(),
			order.Version(),
		)
		if err != nil {
			return nil, err
		}

		for _, item := range order.Items() {
			var itemExists bool
			err = tx.QueryRow(ctx,
				`SELECT EXISTS(SELECT 1 FROM order_items WHERE order_id=$1 AND product_id=$2)`,
				order.ID(), item.ProductID()).Scan(&itemExists)
			if err != nil {
				return nil, err
			}

			if itemExists {
				var priceAmount *float64
				var priceCurrency *string
				if item.UnitPrice() != nil {
					f, _ := item.UnitPrice().Amount().Float64()
					priceAmount = &f
					c := item.UnitPrice().Currency()
					priceCurrency = &c
				}
				_, err = tx.Exec(ctx, `
					UPDATE order_items
					SET quantity=$1, unit_price_amount=$2, unit_price_currency=$3
					WHERE order_id=$4 AND product_id=$5`,
					item.Quantity(), priceAmount, priceCurrency, order.ID(), item.ProductID())
			} else {
				var priceAmount *float64
				var priceCurrency *string
				if item.UnitPrice() != nil {
					f, _ := item.UnitPrice().Amount().Float64()
					priceAmount = &f
					c := item.UnitPrice().Currency()
					priceCurrency = &c
				}
				_, err = tx.Exec(ctx, `
					INSERT INTO order_items (id, order_id, product_id, product_name, quantity, unit_price_amount, unit_price_currency)
					VALUES (gen_random_uuid(), $1, $2, $3, $4, $5, $6)`,
					order.ID(), item.ProductID(), item.ProductName(), item.Quantity(), priceAmount, priceCurrency)
			}
			if err != nil {
				return nil, err
			}
		}
	} else {
		_, err = tx.Exec(ctx, `
			INSERT INTO orders (id, customer_id, status, payment_attempts, created_at, updated_at, version)
			VALUES ($1, $2, $3, $4, $5, $6, $7)`,
			order.ID(), order.CustomerID(), string(order.Status()),
			order.PaymentAttempts(), order.CreatedAt(), order.UpdatedAt(), order.Version())
		if err != nil {
			return nil, err
		}
	}

	if err := tx.Commit(ctx); err != nil {
		return nil, &domainerrors.ConcurrentModificationError{OrderID: order.ID(), Cause: err}
	}

	return r.FindByID(ctx, order.ID())
}

func (r *OrderRepositoryAdapter) FindByID(ctx context.Context, id uuid.UUID) (*model.Order, error) {
	row := r.pool.QueryRow(ctx, `
		SELECT id, customer_id, status, payment_attempts, created_at, updated_at, version
		FROM orders WHERE id=$1`, id)

	var (
		orderID, customerID uuid.UUID
		statusStr           string
		paymentAttempts     int
		createdAt, updatedAt time.Time
		version             int
	)
	if err := row.Scan(&orderID, &customerID, &statusStr, &paymentAttempts, &createdAt, &updatedAt, &version); err != nil {
		if errors.Is(err, pgx.ErrNoRows) {
			return nil, nil
		}
		return nil, err
	}

	items, err := r.findItemsByOrderID(ctx, orderID)
	if err != nil {
		return nil, err
	}

	return model.ReconstituteOrder(orderID, customerID, items, model.OrderStatus(statusStr),
		paymentAttempts, createdAt, updatedAt, version), nil
}

func (r *OrderRepositoryAdapter) findItemsByOrderID(ctx context.Context, orderID uuid.UUID) ([]*model.OrderItem, error) {
	rows, err := r.pool.Query(ctx, `
		SELECT order_id, product_id, product_name, quantity, unit_price_amount, unit_price_currency
		FROM order_items WHERE order_id=$1`, orderID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var items []*model.OrderItem
	for rows.Next() {
		var (
			oid, _ = uuid.Parse(orderID.String())
			pid    string
			pname  string
			qty    int
			pa     *float64
			pc     *string
		)
		if err := rows.Scan(&oid, &pid, &pname, &qty, &pa, &pc); err != nil {
			return nil, err
		}
		var price *model.Money
		if pa != nil && pc != nil {
			r := new(big.Rat).SetFloat64(*pa)
			m, err := model.NewMoney(r, *pc)
			if err == nil {
				price = &m
			}
		}
		items = append(items, model.ReconstituteOrderItem(oid, pid, pname, qty, price))
	}
	return items, rows.Err()
}

func (r *OrderRepositoryAdapter) ExistsActiveOrderForCustomer(ctx context.Context, customerID uuid.UUID) (bool, error) {
	var exists bool
	err := r.pool.QueryRow(ctx, `
		SELECT EXISTS(
			SELECT 1 FROM orders
			WHERE customer_id=$1 AND status IN ('PENDING','CONFIRMED','PAYMENT_PENDING')
		)`, customerID).Scan(&exists)
	return exists, err
}

func (r *OrderRepositoryAdapter) FindByCustomerID(ctx context.Context, customerID uuid.UUID) ([]*model.Order, error) {
	rows, err := r.pool.Query(ctx, `
		SELECT id, customer_id, status, payment_attempts, created_at, updated_at, version
		FROM orders WHERE customer_id=$1
		ORDER BY created_at DESC`, customerID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var orders []*model.Order
	for rows.Next() {
		var (
			orderID, cid        uuid.UUID
			statusStr           string
			paymentAttempts     int
			createdAt, updatedAt time.Time
			version             int
		)
		if err := rows.Scan(&orderID, &cid, &statusStr, &paymentAttempts, &createdAt, &updatedAt, &version); err != nil {
			return nil, err
		}
		items, err := r.findItemsByOrderID(ctx, orderID)
		if err != nil {
			return nil, err
		}
		orders = append(orders, model.ReconstituteOrder(orderID, cid, items,
			model.OrderStatus(statusStr), paymentAttempts, createdAt, updatedAt, version))
	}
	return orders, rows.Err()
}
