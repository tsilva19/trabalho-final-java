package in

import (
	"context"

	"github.com/google/uuid"
	"github.com/marketplace/order-service-go/internal/domain/model"
)

type CreateOrderCommand struct {
	CustomerID uuid.UUID
}

type CreateOrderUseCase interface {
	CreateOrder(ctx context.Context, cmd CreateOrderCommand) (*model.Order, error)
}

type AddItemCommand struct {
	OrderID     uuid.UUID
	ProductID   string
	ProductName string
	Quantity    int
}

type AddItemUseCase interface {
	AddItem(ctx context.Context, cmd AddItemCommand) (*model.Order, error)
}

type ConfirmOrderCommand struct {
	OrderID        uuid.UUID
	IdempotencyKey string
}

type ConfirmOrderUseCase interface {
	ConfirmOrder(ctx context.Context, cmd ConfirmOrderCommand) (*model.Order, error)
}

type CancelOrderCommand struct {
	OrderID uuid.UUID
}

type CancelOrderUseCase interface {
	CancelOrder(ctx context.Context, cmd CancelOrderCommand) (*model.Order, error)
}

type GetOrderUseCase interface {
	GetOrder(ctx context.Context, id uuid.UUID) (*model.Order, error)
}

type ListOrdersByCustomerUseCase interface {
	ListByCustomer(ctx context.Context, customerID uuid.UUID) ([]*model.Order, error)
}

type InitiatePaymentCommand struct {
	OrderID        uuid.UUID
	IdempotencyKey string
}

type InitiatePaymentUseCase interface {
	InitiatePayment(ctx context.Context, cmd InitiatePaymentCommand) (*model.Payment, error)
}

type GetPaymentUseCase interface {
	GetPayment(ctx context.Context, id uuid.UUID) (*model.Payment, error)
}

type ProcessCallbackCommand struct {
	PaymentID        uuid.UUID
	GatewayPaymentID string
	CallbackStatus   model.PaymentStatus
	IdempotencyKey   string
}

type ProcessPaymentCallbackUseCase interface {
	ProcessCallback(ctx context.Context, cmd ProcessCallbackCommand) error
}
