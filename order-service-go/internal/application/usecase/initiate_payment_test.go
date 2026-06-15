package usecase_test

import (
	"context"
	"testing"

	"github.com/google/uuid"
	domainerrors "github.com/marketplace/order-service-go/internal/domain/errors"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	portout "github.com/marketplace/order-service-go/internal/domain/port/out"
	"github.com/marketplace/order-service-go/internal/application/usecase"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

type stubPaymentRepo struct {
	saved *model.Payment
}

func (s *stubPaymentRepo) Save(_ context.Context, p *model.Payment) (*model.Payment, error) {
	s.saved = p
	return p, nil
}
func (s *stubPaymentRepo) FindByID(_ context.Context, _ uuid.UUID) (*model.Payment, error) {
	return s.saved, nil
}

type stubGateway struct {
	status model.PaymentStatus
	err    error
}

func (s *stubGateway) RequestPayment(_ context.Context, _ uuid.UUID, _ model.Money) (*portout.PaymentGatewayResponse, error) {
	if s.err != nil {
		return nil, s.err
	}
	return &portout.PaymentGatewayResponse{
		GatewayPaymentID: "gw-" + uuid.New().String(),
		Status:           s.status,
	}, nil
}

type stubNotification struct{}

func (s *stubNotification) NotifyOrderPaid(_ context.Context, _, _ uuid.UUID)      {}
func (s *stubNotification) NotifyOrderCancelled(_ context.Context, _, _ uuid.UUID) {}

func confirmedOrderWithItem() *model.Order {
	o := model.CreateOrder(uuid.New())
	_ = o.AddItem("P1", "Product One", 1)
	price, _ := model.NewMoneyFromString("50.00", "BRL")
	_ = o.ApplyItemPrice("P1", price)
	_ = o.Confirm()
	return o
}

func TestInitiatePayment_should_pay_when_gateway_approves(t *testing.T) {
	order := confirmedOrderWithItem()
	orderRepo := &stubOrderRepoWithOrder{order: order}
	paymentRepo := &stubPaymentRepo{}

	svc := usecase.NewInitiatePaymentService(
		orderRepo, paymentRepo,
		&stubGateway{status: model.PaymentStatusApproved},
		&stubNotification{},
		newStubIdempotency(),
	)

	payment, err := svc.InitiatePayment(context.Background(), portin.InitiatePaymentCommand{
		OrderID:        order.ID(),
		IdempotencyKey: uuid.New().String(),
	})

	require.NoError(t, err)
	assert.Equal(t, model.PaymentStatusApproved, payment.Status())
	assert.Equal(t, model.OrderStatusPaid, orderRepo.order.Status())
}

func TestInitiatePayment_should_return_to_confirmed_when_gateway_rejects(t *testing.T) {
	order := confirmedOrderWithItem()
	orderRepo := &stubOrderRepoWithOrder{order: order}
	paymentRepo := &stubPaymentRepo{}

	svc := usecase.NewInitiatePaymentService(
		orderRepo, paymentRepo,
		&stubGateway{status: model.PaymentStatusRejected},
		&stubNotification{},
		newStubIdempotency(),
	)

	payment, err := svc.InitiatePayment(context.Background(), portin.InitiatePaymentCommand{
		OrderID:        order.ID(),
		IdempotencyKey: uuid.New().String(),
	})

	require.NoError(t, err)
	assert.Equal(t, model.PaymentStatusRejected, payment.Status())
	assert.Equal(t, model.OrderStatusConfirmed, orderRepo.order.Status())
	assert.Equal(t, 1, orderRepo.order.PaymentAttempts())
}

func TestInitiatePayment_should_cancel_after_three_rejections(t *testing.T) {
	order := model.CreateOrder(uuid.New())
	_ = order.AddItem("P1", "Product", 1)
	price, _ := model.NewMoneyFromString("10.00", "BRL")

	// Manually drive to 2 rejections already
	_ = order.ApplyItemPrice("P1", price)
	_ = order.Confirm()
	_ = order.StartPayment()
	_ = order.RejectPayment()
	_ = order.ApplyItemPrice("P1", price)
	_ = order.Confirm()
	_ = order.StartPayment()
	_ = order.RejectPayment()
	// Now order is CONFIRMED with 2 payment attempts

	_ = order.ApplyItemPrice("P1", price)
	_ = order.Confirm()

	orderRepo := &stubOrderRepoWithOrder{order: order}
	paymentRepo := &stubPaymentRepo{}

	svc := usecase.NewInitiatePaymentService(
		orderRepo, paymentRepo,
		&stubGateway{status: model.PaymentStatusRejected},
		&stubNotification{},
		newStubIdempotency(),
	)

	_, err := svc.InitiatePayment(context.Background(), portin.InitiatePaymentCommand{
		OrderID:        order.ID(),
		IdempotencyKey: uuid.New().String(),
	})

	require.NoError(t, err)
	assert.Equal(t, model.OrderStatusCancelled, orderRepo.order.Status())
}

func TestInitiatePayment_should_fail_when_gateway_errors(t *testing.T) {
	order := confirmedOrderWithItem()
	svc := usecase.NewInitiatePaymentService(
		&stubOrderRepoWithOrder{order: order},
		&stubPaymentRepo{},
		&stubGateway{err: &domainerrors.PaymentGatewayError{Message: "timeout"}},
		&stubNotification{},
		newStubIdempotency(),
	)

	_, err := svc.InitiatePayment(context.Background(), portin.InitiatePaymentCommand{
		OrderID:        order.ID(),
		IdempotencyKey: uuid.New().String(),
	})

	var target *domainerrors.PaymentGatewayError
	assert.ErrorAs(t, err, &target)
}
