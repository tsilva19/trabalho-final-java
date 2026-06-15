package model

import (
	"fmt"
	"time"

	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"

	"github.com/google/uuid"
)

const MaxPaymentAttempts = 3

// Order is the aggregate root for the order lifecycle.
// All state transitions are explicit methods that enforce the FSM.
type Order struct {
	id              uuid.UUID
	customerID      uuid.UUID
	items           []*OrderItem
	status          OrderStatus
	paymentAttempts int
	createdAt       time.Time
	updatedAt       time.Time
	version         int
}

// CreateOrder creates a new PENDING order for a customer.
func CreateOrder(customerID uuid.UUID) *Order {
	now := time.Now().UTC()
	return &Order{
		id:         uuid.New(),
		customerID: customerID,
		items:      make([]*OrderItem, 0),
		status:     OrderStatusPending,
		createdAt:  now,
		updatedAt:  now,
	}
}

// ReconstituteOrder restores an Order from persistence.
func ReconstituteOrder(id, customerID uuid.UUID, items []*OrderItem, status OrderStatus,
	paymentAttempts int, createdAt, updatedAt time.Time, version int) *Order {
	return &Order{
		id:              id,
		customerID:      customerID,
		items:           items,
		status:          status,
		paymentAttempts: paymentAttempts,
		createdAt:       createdAt,
		updatedAt:       updatedAt,
		version:         version,
	}
}

// AddItem adds a product to the order, or increments quantity if already present.
// Prices are NOT set here — they are applied at confirmation via ApplyItemPrice.
func (o *Order) AddItem(productID, productName string, quantity int) error {
	if o.status != OrderStatusPending {
		return &domainerrors.InvalidOrderStateError{
			OrderID: o.id,
			Reason:  fmt.Sprintf("current status is %s but items can only be added to PENDING orders", o.status),
		}
	}
	for _, item := range o.items {
		if item.productID == productID {
			if err := item.incrementQuantity(quantity); err != nil {
				return err
			}
			o.touch()
			return nil
		}
	}
	item, err := newOrderItem(o.id, productID, productName, quantity)
	if err != nil {
		return err
	}
	o.items = append(o.items, item)
	o.touch()
	return nil
}

// ApplyItemPrice sets the current market price on a specific item.
// Called once per item during the confirmation flow after fetching from Catalog Service.
func (o *Order) ApplyItemPrice(productID string, price Money) error {
	for _, item := range o.items {
		if item.productID == productID {
			item.applyPrice(price)
			return nil
		}
	}
	return fmt.Errorf("order %s has no item for productId: %s", o.id, productID)
}

// Confirm transitions PENDING → CONFIRMED.
func (o *Order) Confirm() error {
	if err := o.requireCanTransitionTo(OrderStatusConfirmed); err != nil {
		return err
	}
	if len(o.items) == 0 {
		return &domainerrors.InvalidOrderStateError{OrderID: o.id, Reason: "cannot confirm an order with no items"}
	}
	o.status = OrderStatusConfirmed
	o.touch()
	return nil
}

// StartPayment transitions CONFIRMED → PAYMENT_PENDING.
func (o *Order) StartPayment() error {
	if err := o.requireCanTransitionTo(OrderStatusPaymentPending); err != nil {
		return err
	}
	o.status = OrderStatusPaymentPending
	o.touch()
	return nil
}

// MarkPaid transitions PAYMENT_PENDING → PAID.
func (o *Order) MarkPaid() error {
	if err := o.requireCanTransitionTo(OrderStatusPaid); err != nil {
		return err
	}
	o.status = OrderStatusPaid
	o.touch()
	return nil
}

// RejectPayment handles a gateway rejection:
// PAYMENT_PENDING → CONFIRMED (if attempts < 3) or CANCELLED (if attempts == 3).
func (o *Order) RejectPayment() error {
	if err := o.requireCanTransitionTo(OrderStatusConfirmed); err != nil {
		return err
	}
	o.paymentAttempts++
	if o.paymentAttempts >= MaxPaymentAttempts {
		o.status = OrderStatusCancelled
	} else {
		o.status = OrderStatusConfirmed
	}
	o.touch()
	return nil
}

// Cancel transitions PENDING | CONFIRMED → CANCELLED.
func (o *Order) Cancel() error {
	switch o.status {
	case OrderStatusPaid:
		return &domainerrors.InvalidOrderStateError{OrderID: o.id, Reason: "paid orders cannot be cancelled"}
	case OrderStatusCancelled:
		return &domainerrors.InvalidOrderStateError{OrderID: o.id, Reason: "order is already cancelled"}
	case OrderStatusPaymentPending:
		return &domainerrors.InvalidOrderStateError{
			OrderID: o.id,
			Reason:  "orders with pending payment cannot be directly cancelled; wait for the gateway callback",
		}
	}
	o.status = OrderStatusCancelled
	o.touch()
	return nil
}

// TotalAmount returns the sum of all item subtotals.
func (o *Order) TotalAmount() Money {
	total := ZeroBRL
	for _, item := range o.items {
		sub := item.Subtotal()
		if sub != nil {
			result, err := total.Add(*sub)
			if err == nil {
				total = result
			}
		}
	}
	return total
}

func (o *Order) HasReachedMaxPaymentAttempts() bool {
	return o.paymentAttempts >= MaxPaymentAttempts
}

func (o *Order) ID() uuid.UUID          { return o.id }
func (o *Order) CustomerID() uuid.UUID  { return o.customerID }
func (o *Order) Items() []*OrderItem    { return o.items }
func (o *Order) Status() OrderStatus    { return o.status }
func (o *Order) PaymentAttempts() int   { return o.paymentAttempts }
func (o *Order) CreatedAt() time.Time   { return o.createdAt }
func (o *Order) UpdatedAt() time.Time   { return o.updatedAt }
func (o *Order) Version() int           { return o.version }

func (o *Order) requireCanTransitionTo(next OrderStatus) error {
	if !o.status.CanTransitionTo(next) {
		return &domainerrors.InvalidOrderStateError{
			OrderID: o.id,
			Reason:  fmt.Sprintf("no allowed transition from %s to %s", o.status, next),
		}
	}
	return nil
}

func (o *Order) touch() {
	o.updatedAt = time.Now().UTC()
}
