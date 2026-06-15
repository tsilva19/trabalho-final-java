package errors

import (
	"fmt"

	"github.com/google/uuid"
)

type OrderNotFoundError struct{ ID uuid.UUID }

func (e *OrderNotFoundError) Error() string {
	return fmt.Sprintf("order %s not found", e.ID)
}

type PaymentNotFoundError struct{ ID uuid.UUID }

func (e *PaymentNotFoundError) Error() string {
	return fmt.Sprintf("payment %s not found", e.ID)
}

type CustomerNotFoundError struct{ ID uuid.UUID }

func (e *CustomerNotFoundError) Error() string {
	return fmt.Sprintf("customer %s not found", e.ID)
}

type ProductNotFoundError struct{ ID string }

func (e *ProductNotFoundError) Error() string {
	return fmt.Sprintf("product %s not found", e.ID)
}

type CustomerBlockedError struct{ ID uuid.UUID }

func (e *CustomerBlockedError) Error() string {
	return fmt.Sprintf("customer %s is blocked", e.ID)
}

type ProductUnavailableError struct{ ID string }

func (e *ProductUnavailableError) Error() string {
	return fmt.Sprintf("product %s is unavailable", e.ID)
}

type InvalidOrderStateError struct {
	OrderID uuid.UUID
	Reason  string
}

func (e *InvalidOrderStateError) Error() string {
	return fmt.Sprintf("invalid order state for order %s: %s", e.OrderID, e.Reason)
}

type DuplicateActiveOrderError struct{ CustomerID uuid.UUID }

func (e *DuplicateActiveOrderError) Error() string {
	return fmt.Sprintf("customer %s already has an active order", e.CustomerID)
}

type ConcurrentModificationError struct {
	OrderID uuid.UUID
	Cause   error
}

func (e *ConcurrentModificationError) Error() string {
	return fmt.Sprintf("concurrent modification detected for order %s", e.OrderID)
}

func (e *ConcurrentModificationError) Unwrap() error { return e.Cause }

type PaymentGatewayError struct{ Message string }

func (e *PaymentGatewayError) Error() string {
	return fmt.Sprintf("payment gateway error: %s", e.Message)
}
