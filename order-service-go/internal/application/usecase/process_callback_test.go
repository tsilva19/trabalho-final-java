package usecase_test

import (
	"context"
	"testing"

	"github.com/google/uuid"
	"github.com/marketplace/order-service-go/internal/domain/model"
	portin "github.com/marketplace/order-service-go/internal/domain/port/in"
	"github.com/marketplace/order-service-go/internal/application/usecase"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

func paymentPendingOrder() (*model.Order, *model.Payment) {
	order := model.CreateOrder(uuid.New())
	_ = order.AddItem("P1", "Product", 1)
	price, _ := model.NewMoneyFromString("30.00", "BRL")
	_ = order.ApplyItemPrice("P1", price)
	_ = order.Confirm()
	_ = order.StartPayment()

	payment := model.CreatePayment(order.ID(), order.TotalAmount())
	return order, payment
}

func TestProcessCallback_should_mark_paid_when_approved(t *testing.T) {
	order, payment := paymentPendingOrder()

	paymentRepo := &stubPaymentRepo{saved: payment}
	orderRepo := &stubOrderRepoWithOrder{order: order}

	svc := usecase.NewProcessPaymentCallbackService(paymentRepo, orderRepo, &stubNotification{}, newStubIdempotency())

	err := svc.ProcessCallback(context.Background(), portin.ProcessCallbackCommand{
		PaymentID:        payment.ID(),
		GatewayPaymentID: "gw-123",
		CallbackStatus:   model.PaymentStatusApproved,
		IdempotencyKey:   uuid.New().String(),
	})

	require.NoError(t, err)
	assert.Equal(t, model.OrderStatusPaid, orderRepo.order.Status())
	assert.Equal(t, model.PaymentStatusApproved, paymentRepo.saved.Status())
}

func TestProcessCallback_should_return_to_confirmed_when_rejected(t *testing.T) {
	order, payment := paymentPendingOrder()

	paymentRepo := &stubPaymentRepo{saved: payment}
	orderRepo := &stubOrderRepoWithOrder{order: order}

	svc := usecase.NewProcessPaymentCallbackService(paymentRepo, orderRepo, &stubNotification{}, newStubIdempotency())

	err := svc.ProcessCallback(context.Background(), portin.ProcessCallbackCommand{
		PaymentID:        payment.ID(),
		GatewayPaymentID: "gw-456",
		CallbackStatus:   model.PaymentStatusRejected,
		IdempotencyKey:   uuid.New().String(),
	})

	require.NoError(t, err)
	assert.Equal(t, model.OrderStatusConfirmed, orderRepo.order.Status())
	assert.Equal(t, model.PaymentStatusRejected, paymentRepo.saved.Status())
}

func TestProcessCallback_should_be_idempotent_on_duplicate_key(t *testing.T) {
	order, payment := paymentPendingOrder()

	paymentRepo := &stubPaymentRepo{saved: payment}
	orderRepo := &stubOrderRepoWithOrder{order: order}
	idempotency := newStubIdempotency()
	key := uuid.New().String()
	_ = idempotency.SaveResult(context.Background(), key, "processed")

	svc := usecase.NewProcessPaymentCallbackService(paymentRepo, orderRepo, &stubNotification{}, idempotency)

	err := svc.ProcessCallback(context.Background(), portin.ProcessCallbackCommand{
		PaymentID:        payment.ID(),
		GatewayPaymentID: "gw-789",
		CallbackStatus:   model.PaymentStatusApproved,
		IdempotencyKey:   key,
	})

	require.NoError(t, err)
	// Order should remain in PAYMENT_PENDING (no state change)
	assert.Equal(t, model.OrderStatusPaymentPending, orderRepo.order.Status())
}
