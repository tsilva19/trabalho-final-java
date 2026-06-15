package model

import (
	"fmt"

	"github.com/google/uuid"
)

// OrderItem is an entity within the Order aggregate.
// Identity is (orderID, productID).
type OrderItem struct {
	orderID     uuid.UUID
	productID   string
	productName string
	quantity    int
	unitPrice   *Money // nil until Order.ApplyItemPrice() is called at confirmation
}

func newOrderItem(orderID uuid.UUID, productID, productName string, quantity int) (*OrderItem, error) {
	if quantity <= 0 {
		return nil, fmt.Errorf("quantity must be positive, got: %d", quantity)
	}
	return &OrderItem{
		orderID:     orderID,
		productID:   productID,
		productName: productName,
		quantity:    quantity,
	}, nil
}

// ReconstituteOrderItem restores an OrderItem from persistence.
func ReconstituteOrderItem(orderID uuid.UUID, productID, productName string, quantity int, unitPrice *Money) *OrderItem {
	return &OrderItem{
		orderID:     orderID,
		productID:   productID,
		productName: productName,
		quantity:    quantity,
		unitPrice:   unitPrice,
	}
}

func (i *OrderItem) incrementQuantity(delta int) error {
	if delta <= 0 {
		return fmt.Errorf("quantity delta must be positive, got: %d", delta)
	}
	i.quantity += delta
	return nil
}

func (i *OrderItem) applyPrice(price Money) {
	i.unitPrice = &price
}

func (i *OrderItem) Subtotal() *Money {
	if i.unitPrice == nil {
		return nil
	}
	result, err := i.unitPrice.Multiply(i.quantity)
	if err != nil {
		return nil
	}
	return &result
}

func (i *OrderItem) OrderID() uuid.UUID  { return i.orderID }
func (i *OrderItem) ProductID() string   { return i.productID }
func (i *OrderItem) ProductName() string { return i.productName }
func (i *OrderItem) Quantity() int       { return i.quantity }
func (i *OrderItem) UnitPrice() *Money   { return i.unitPrice }
