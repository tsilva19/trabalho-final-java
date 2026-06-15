package model

// OrderStatus represents the FSM states of an order lifecycle.
//
//	PENDING ──► CONFIRMED ──► PAYMENT_PENDING ──► PAID
//	         ↘            ↘                  ↘
//	        CANCELLED   CANCELLED          CANCELLED (3rd rejection)
type OrderStatus string

const (
	OrderStatusPending        OrderStatus = "PENDING"
	OrderStatusConfirmed      OrderStatus = "CONFIRMED"
	OrderStatusPaymentPending OrderStatus = "PAYMENT_PENDING"
	OrderStatusPaid           OrderStatus = "PAID"
	OrderStatusCancelled      OrderStatus = "CANCELLED"
)

var orderTransitions = map[OrderStatus]map[OrderStatus]bool{
	OrderStatusPending:        {OrderStatusConfirmed: true, OrderStatusCancelled: true},
	OrderStatusConfirmed:      {OrderStatusPaymentPending: true, OrderStatusCancelled: true},
	OrderStatusPaymentPending: {OrderStatusPaid: true, OrderStatusConfirmed: true, OrderStatusCancelled: true},
	OrderStatusPaid:           {},
	OrderStatusCancelled:      {},
}

func (s OrderStatus) CanTransitionTo(next OrderStatus) bool {
	return orderTransitions[s][next]
}

func (s OrderStatus) IsTerminal() bool {
	return s == OrderStatusPaid || s == OrderStatusCancelled
}

func (s OrderStatus) IsActive() bool {
	return s == OrderStatusPending || s == OrderStatusConfirmed || s == OrderStatusPaymentPending
}
