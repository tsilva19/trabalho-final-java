package model

// PaymentStatus represents the FSM states of a single payment attempt.
//
//	PENDING ──► APPROVED
//	         ↘
//	          REJECTED
type PaymentStatus string

const (
	PaymentStatusPending  PaymentStatus = "PENDING"
	PaymentStatusApproved PaymentStatus = "APPROVED"
	PaymentStatusRejected PaymentStatus = "REJECTED"
)

var paymentTransitions = map[PaymentStatus]map[PaymentStatus]bool{
	PaymentStatusPending:  {PaymentStatusApproved: true, PaymentStatusRejected: true},
	PaymentStatusApproved: {},
	PaymentStatusRejected: {},
}

func (s PaymentStatus) CanTransitionTo(next PaymentStatus) bool {
	return paymentTransitions[s][next]
}

func (s PaymentStatus) IsTerminal() bool {
	return s == PaymentStatusApproved || s == PaymentStatusRejected
}
