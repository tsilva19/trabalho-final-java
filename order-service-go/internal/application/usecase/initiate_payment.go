package usecase

import (
	"context"

	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
)

type InitiatePaymentService struct {
	orderRepo      portout.OrderRepository
	paymentRepo    portout.PaymentRepository
	gateway        portout.PaymentGatewayPort
	notification   portout.NotificationServicePort
	idempotency    portout.IdempotencyRepository
}

func NewInitiatePaymentService(
	orderRepo portout.OrderRepository,
	paymentRepo portout.PaymentRepository,
	gateway portout.PaymentGatewayPort,
	notification portout.NotificationServicePort,
	idempotency portout.IdempotencyRepository,
) *InitiatePaymentService {
	return &InitiatePaymentService{
		orderRepo:    orderRepo,
		paymentRepo:  paymentRepo,
		gateway:      gateway,
		notification: notification,
		idempotency:  idempotency,
	}
}

var _ portin.InitiatePaymentUseCase = (*InitiatePaymentService)(nil)

// InitiatePayment flow:
// 1. Return early on duplicate idempotency key.
// 2. Load order — must be CONFIRMED.
// 3. Build a transient Payment aggregate.
// 4. Call the gateway.
// 5. Apply gateway response: APPROVED → paid; REJECTED → attempt count++, auto-cancel at 3.
// 6. Persist Payment + Order.
// 7. Record idempotency entry.
// 8. Fire-and-forget notification for terminal states.
func (s *InitiatePaymentService) InitiatePayment(ctx context.Context, cmd portin.InitiatePaymentCommand) (*model.Payment, error) {
	// 1. Idempotency check
	if cached, found, err := s.idempotency.FindResult(ctx, cmd.IdempotencyKey); err != nil {
		return nil, err
	} else if found {
		payment, err := s.paymentRepo.FindByID(ctx, mustParseUUID(cached))
		if err != nil {
			return nil, err
		}
		if payment == nil {
			return nil, &domainerrors.PaymentNotFoundError{ID: mustParseUUID(cached)}
		}
		return payment, nil
	}

	// 2. Load order
	order, err := s.orderRepo.FindByID(ctx, cmd.OrderID)
	if err != nil {
		return nil, err
	}
	if order == nil {
		return nil, &domainerrors.OrderNotFoundError{ID: cmd.OrderID}
	}

	// 3. Build transient Payment
	payment := model.CreatePayment(order.ID(), order.TotalAmount())

	// 4. Call gateway
	gwResp, err := s.gateway.RequestPayment(ctx, order.ID(), payment.Amount())
	if err != nil {
		return nil, err
	}

	// 5. Apply gateway response
	if err := order.StartPayment(); err != nil {
		return nil, err
	}

	if gwResp.Status == model.PaymentStatusApproved {
		if err := payment.Approve(gwResp.GatewayPaymentID); err != nil {
			return nil, err
		}
		if err := order.MarkPaid(); err != nil {
			return nil, err
		}
	} else {
		if err := payment.Reject(gwResp.GatewayPaymentID); err != nil {
			return nil, err
		}
		if err := order.RejectPayment(); err != nil {
			return nil, err
		}
	}

	// 6. Persist
	saved, err := s.paymentRepo.Save(ctx, payment)
	if err != nil {
		return nil, err
	}
	savedOrder, err := s.orderRepo.Save(ctx, order)
	if err != nil {
		return nil, err
	}

	// 7. Idempotency entry
	_ = s.idempotency.SaveResult(ctx, cmd.IdempotencyKey, saved.ID().String())

	// 8. Fire-and-forget notification
	go s.notifyIfTerminal(savedOrder)

	return saved, nil
}

func (s *InitiatePaymentService) notifyIfTerminal(order *model.Order) {
	ctx := context.Background()
	switch order.Status() {
	case model.OrderStatusPaid:
		s.notification.NotifyOrderPaid(ctx, order.CustomerID(), order.ID())
	case model.OrderStatusCancelled:
		s.notification.NotifyOrderCancelled(ctx, order.CustomerID(), order.ID())
	}
}
