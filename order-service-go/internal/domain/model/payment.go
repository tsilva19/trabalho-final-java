package model

import (
	"fmt"
	"time"

	"github.com/google/uuid"
)

// Payment is the aggregate root for a single payment attempt.
// One Payment is created per attempt (up to MaxPaymentAttempts).
type Payment struct {
	id               uuid.UUID
	orderID          uuid.UUID
	amount           Money
	status           PaymentStatus
	gatewayPaymentID string // empty until gateway responds
	createdAt        time.Time
	updatedAt        time.Time
	version          int
}

// CreatePayment creates a new PENDING payment for an order.
func CreatePayment(orderID uuid.UUID, amount Money) *Payment {
	now := time.Now().UTC()
	return &Payment{
		id:        uuid.New(),
		orderID:   orderID,
		amount:    amount,
		status:    PaymentStatusPending,
		createdAt: now,
		updatedAt: now,
	}
}

// ReconstitutePayment restores a Payment from persistence.
func ReconstitutePayment(id, orderID uuid.UUID, amount Money, status PaymentStatus,
	gatewayPaymentID string, createdAt, updatedAt time.Time, version int) *Payment {
	return &Payment{
		id:               id,
		orderID:          orderID,
		amount:           amount,
		status:           status,
		gatewayPaymentID: gatewayPaymentID,
		createdAt:        createdAt,
		updatedAt:        updatedAt,
		version:          version,
	}
}

// Approve records a successful gateway approval.
func (p *Payment) Approve(gatewayPaymentID string) error {
	if !p.status.CanTransitionTo(PaymentStatusApproved) {
		return fmt.Errorf("payment %s: no allowed transition from %s to APPROVED", p.id, p.status)
	}
	if gatewayPaymentID == "" {
		return fmt.Errorf("gatewayPaymentID must not be empty")
	}
	p.gatewayPaymentID = gatewayPaymentID
	p.status = PaymentStatusApproved
	p.touch()
	return nil
}

// Reject records a gateway rejection.
func (p *Payment) Reject(gatewayPaymentID string) error {
	if !p.status.CanTransitionTo(PaymentStatusRejected) {
		return fmt.Errorf("payment %s: no allowed transition from %s to REJECTED", p.id, p.status)
	}
	if gatewayPaymentID == "" {
		return fmt.Errorf("gatewayPaymentID must not be empty")
	}
	p.gatewayPaymentID = gatewayPaymentID
	p.status = PaymentStatusRejected
	p.touch()
	return nil
}

func (p *Payment) ID() uuid.UUID             { return p.id }
func (p *Payment) OrderID() uuid.UUID        { return p.orderID }
func (p *Payment) Amount() Money             { return p.amount }
func (p *Payment) Status() PaymentStatus     { return p.status }
func (p *Payment) GatewayPaymentID() string  { return p.gatewayPaymentID }
func (p *Payment) CreatedAt() time.Time      { return p.createdAt }
func (p *Payment) UpdatedAt() time.Time      { return p.updatedAt }
func (p *Payment) Version() int              { return p.version }

func (p *Payment) touch() {
	p.updatedAt = time.Now().UTC()
}
