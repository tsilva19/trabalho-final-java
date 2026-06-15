package out

import (
	"context"

	"github.com/google/uuid"
	"github.com/marketplace/order-service-go/internal/domain/model"
)

// OrderRepository is the output port for persisting orders.
type OrderRepository interface {
	Save(ctx context.Context, order *model.Order) (*model.Order, error)
	FindByID(ctx context.Context, id uuid.UUID) (*model.Order, error)
	ExistsActiveOrderForCustomer(ctx context.Context, customerID uuid.UUID) (bool, error)
	FindByCustomerID(ctx context.Context, customerID uuid.UUID) ([]*model.Order, error)
}

// PaymentRepository is the output port for persisting payments.
type PaymentRepository interface {
	Save(ctx context.Context, payment *model.Payment) (*model.Payment, error)
	FindByID(ctx context.Context, id uuid.UUID) (*model.Payment, error)
}

// IdempotencyRepository is the output port for idempotency key storage.
type IdempotencyRepository interface {
	FindResult(ctx context.Context, key string) (string, bool, error)
	SaveResult(ctx context.Context, key, result string) error
	IsAlreadyProcessed(ctx context.Context, key string) (bool, error)
}

// CustomerServicePort validates that a customer is active.
type CustomerServicePort interface {
	ValidateActive(ctx context.Context, customerID uuid.UUID) error
}

// ProductDetails holds the catalog response for a single product.
type ProductDetails struct {
	ID    string
	Name  string
	Price model.Money
}

// CatalogServicePort fetches product data from the catalog service.
type CatalogServicePort interface {
	GetProduct(ctx context.Context, productID string) (*ProductDetails, error)
}

// PaymentGatewayResponse holds the gateway's synchronous response.
type PaymentGatewayResponse struct {
	GatewayPaymentID string
	Status           model.PaymentStatus
}

// PaymentGatewayPort submits a payment request to the external gateway.
type PaymentGatewayPort interface {
	RequestPayment(ctx context.Context, orderID uuid.UUID, amount model.Money) (*PaymentGatewayResponse, error)
}

// NotificationServicePort sends fire-and-forget notifications.
type NotificationServicePort interface {
	NotifyOrderPaid(ctx context.Context, customerID, orderID uuid.UUID)
	NotifyOrderCancelled(ctx context.Context, customerID, orderID uuid.UUID)
}
