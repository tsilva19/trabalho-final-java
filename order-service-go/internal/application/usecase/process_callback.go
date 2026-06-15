package usecase

import (
	"context"
	"log/slog"

	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

const processedSentinel = "processed"

type ProcessPaymentCallbackService struct {
	paymentRepo  portout.PaymentRepository
	orderRepo    portout.OrderRepository
	notification portout.NotificationServicePort
	idempotency  portout.IdempotencyRepository
}

func NewProcessPaymentCallbackService(
	paymentRepo portout.PaymentRepository,
	orderRepo portout.OrderRepository,
	notification portout.NotificationServicePort,
	idempotency portout.IdempotencyRepository,
) *ProcessPaymentCallbackService {
	return &ProcessPaymentCallbackService{
		paymentRepo:  paymentRepo,
		orderRepo:    orderRepo,
		notification: notification,
		idempotency:  idempotency,
	}
}

var _ portin.ProcessPaymentCallbackUseCase = (*ProcessPaymentCallbackService)(nil)

// ProcessCallback flow:
// 1. Return immediately on duplicate key (at-least-once delivery guard).
// 2. Load Payment by paymentID.
// 3. Load Order through payment.orderID.
// 4. Apply callback status.
// 5. Persist Payment + Order.
// 6. Record idempotency entry.
// 7. Fire-and-forget notification for terminal states.
func (s *ProcessPaymentCallbackService) ProcessCallback(ctx context.Context, cmd portin.ProcessCallbackCommand) error {
	// 1. Idempotency check
	processed, err := s.idempotency.IsAlreadyProcessed(ctx, cmd.IdempotencyKey)
	if err != nil {
		return err
	}
	if processed {
		slog.Debug("callback idempotency key already processed", "key", cmd.IdempotencyKey)
		return nil
	}

	// 2. Load Payment
	payment, err := s.paymentRepo.FindByID(ctx, cmd.PaymentID)
	if err != nil {
		return err
	}
	if payment == nil {
		return &domainerrors.PaymentNotFoundError{ID: cmd.PaymentID}
	}

	// 3. Load Order
	order, err := s.orderRepo.FindByID(ctx, payment.OrderID())
	if err != nil {
		return err
	}
	if order == nil {
		return &domainerrors.OrderNotFoundError{ID: payment.OrderID()}
	}

	// 4. Apply callback
	switch cmd.CallbackStatus {
	case model.PaymentStatusApproved:
		if err := payment.Approve(cmd.GatewayPaymentID); err != nil {
			return err
		}
		if err := order.MarkPaid(); err != nil {
			return err
		}
	case model.PaymentStatusRejected:
		if err := payment.Reject(cmd.GatewayPaymentID); err != nil {
			return err
		}
		if err := order.RejectPayment(); err != nil {
			return err
		}
	default:
		slog.Warn("unexpected callback status", "status", cmd.CallbackStatus, "paymentID", cmd.PaymentID)
		return nil
	}

	// 5. Persist
	if _, err := s.paymentRepo.Save(ctx, payment); err != nil {
		return err
	}
	savedOrder, err := s.orderRepo.Save(ctx, order)
	if err != nil {
		return err
	}

	// 6. Idempotency entry
	_ = s.idempotency.SaveResult(ctx, cmd.IdempotencyKey, processedSentinel)

	// 7. Fire-and-forget notification
	go s.notifyIfTerminal(savedOrder)

	return nil
}

func (s *ProcessPaymentCallbackService) notifyIfTerminal(order *model.Order) {
	ctx := context.Background()
	switch order.Status() {
	case model.OrderStatusPaid:
		s.notification.NotifyOrderPaid(ctx, order.CustomerID(), order.ID())
	case model.OrderStatusCancelled:
		s.notification.NotifyOrderCancelled(ctx, order.CustomerID(), order.ID())
	}
}
